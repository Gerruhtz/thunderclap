package io.github.gerruhtz.thunderclap

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

private const val API = "https://retroachievements.org/API"
private const val MEDIA = "https://media.retroachievements.org"

/** A game the user has played with achievements. */
data class PlayedGame(val id: Int, val title: String, val console: String, val icon: String, val earned: Int, val total: Int)

data class Achievement(
    val id: Int,
    val title: String,
    val description: String,
    val points: Int,
    val badge: String,
    /** When it was earned, or null. */
    val earned: String?,
    val order: Int,
)

/** Reads the user's own progress on RetroAchievements. Every answer is raw JSON, so it can be kept. */
class RetroAchievements(private val user: String, private val key: String) {
    /** Fails if the name or key is wrong. */
    fun check() {
        try {
            val profile = parse { JSONObject(get("GetUserProfile", "")) }
            if (profile.text("User") == null) throw IOException("RetroAchievements doesn't know this name")
        } catch (e: HttpException) {
            throw if (e.status in listOf(401, 403, 419)) IOException("RetroAchievements refused the key") else e
        }
    }

    fun played(): String = get("GetUserCompletionProgress", "&c=100")

    fun game(id: Int): String = get("GetGameInfoAndUserProgress", "&g=$id")

    fun gamesOf(system: Int): String = get("GetGameList", "&i=$system&f=1")

    private fun get(call: String, query: String): String =
        httpGet("$API/API_$call.php?u=${Uri.encode(user)}&y=${Uri.encode(key)}$query")
            ?.use { it.readBytes().decodeToString() }
            ?: throw IOException("RetroAchievements doesn't know this")
}

/** RetroAchievements' number for each console it supports. */
private val systems = mapOf(
    "megadrive" to 1, "n64" to 2, "snes" to 3, "gb" to 4, "gba" to 5, "gbc" to 6, "nes" to 7, "mastersystem" to 11,
    "psx" to 12, "gamegear" to 15, "gc" to 16, "nds" to 18, "wii" to 19, "ps2" to 21, "psp" to 41,
)

fun hasAchievements(consoleId: String): Boolean = consoleId in systems

fun playedGames(json: String): List<PlayedGame> = parse {
    JSONObject(json).getJSONArray("Results").objects().map {
        PlayedGame(
            id = it.getInt("GameID"),
            title = it.getString("Title"),
            console = it.optString("ConsoleName"),
            icon = MEDIA + it.optString("ImageIcon"),
            earned = it.optInt("NumAwarded"),
            total = it.optInt("MaxPossible"),
        )
    }
}

/** Earned ones first, newest on top, and then the rest in the game's own order. */
fun achievements(json: String): List<Achievement> = parse {
    // An empty list comes as an array instead of an object.
    val all = JSONObject(json).optJSONObject("Achievements") ?: JSONObject()
    all.keys().asSequence().map { all.getJSONObject(it) }.map {
        val earned = it.text("DateEarned") ?: it.text("DateEarnedHardcore")
        Achievement(
            id = it.getInt("ID"),
            title = it.getString("Title"),
            description = it.optString("Description"),
            points = it.optInt("Points"),
            badge = "$MEDIA/Badge/${it.getString("BadgeName")}${if (earned == null) "_lock" else ""}.png",
            earned = earned,
            order = it.optInt("DisplayOrder"),
        )
    }.toList().sortedWith(compareByDescending<Achievement> { it.earned.orEmpty() }.thenBy { it.order })
}

/** The user's achievements, kept on disk so they also show without a connection. Main thread only. */
class AchievementLibrary(private val scope: CoroutineScope, context: Context) {
    private val kept = File(context.filesDir, "achievements")
    private val images = File(context.cacheDir, "badges")
    private val requests = Semaphore(IMAGES_AT_ONCE)
    private var api: RetroAchievements? = null
    private var loading: Job? = null

    var connected by mutableStateOf(false)
        private set
    var played by mutableStateOf(emptyList<PlayedGame>())
        private set
    var status by mutableStateOf<String?>(null)
        private set
    private val games = mutableStateMapOf<Int, List<Achievement>>()

    fun connect(account: RetroAchievements?) {
        api = account
        connected = account != null
        loading?.cancel()
        status = null
        if (account != null) return
        played = emptyList()
        games.clear()
        kept.deleteRecursively()
    }

    fun of(game: Int): List<Achievement> = games[game].orEmpty()

    fun loadPlayed() = load("played", RetroAchievements::played, { played.isEmpty() }) { json ->
        played = withContext(Dispatchers.Default) { playedGames(json) }
        if (played.isEmpty()) "Play a game with achievements, and it shows up here" else null
    }

    fun loadGame(id: Int) = load("game-$id", { it.game(id) }, { games[id] == null }) { json ->
        val found = withContext(Dispatchers.Default) { achievements(json) }
        games[id] = found
        if (found.isEmpty()) "This game has no achievements" else null
    }

    /** RetroAchievements' number for [game], by its name. Null when it isn't there. */
    suspend fun find(game: Game): Int? {
        val api = api ?: return null
        val system = systems[game.consoleId] ?: return null
        return withContext(Dispatchers.IO) {
            val file = File(kept, "list-$system.json")
            val fresh = System.currentTimeMillis() - file.lastModified() in 0..LIST_MS
            val text = if (fresh) file.readText() else api.gamesOf(system).also { keep(file, it) }
            parse { JSONArray(text).objects().map { it.getInt("ID") to it.getString("Title") } }
                .let { list -> TitleIndex(list) { it.second }.best(game.fileName)?.first }
        }
    }

    /** First what we had, and then what is new. [show] returns why there is nothing to see. */
    private fun load(name: String, get: (RetroAchievements) -> String, isEmpty: () -> Boolean, show: suspend (String) -> String?) {
        val api = api ?: return
        loading?.cancel()
        status = "Loading…"
        loading = scope.launch {
            val file = File(kept, "$name.json")
            try {
                if (isEmpty() && file.exists()) show(withContext(Dispatchers.IO) { file.readText() })
                val answer = withContext(Dispatchers.IO) { get(api) }
                status = show(answer)
                withContext(Dispatchers.IO) { keep(file, answer) }
            } catch (e: IOException) {
                ProbeLog.add("RetroAchievements failed: ${e.message}")
                status = if (e is HttpException) "RetroAchievements answered with error ${e.status}" else "Can't reach RetroAchievements"
            }
        }
    }

    private fun keep(file: File, text: String) {
        kept.mkdirs()
        val temporary = File.createTempFile("new", null, kept)
        temporary.writeText(text)
        temporary.renameTo(file)
    }

    suspend fun image(url: String): File? = requests.withPermit {
        withContext(Dispatchers.IO) {
            val file = File(images, sha1(url))
            if (file.length() > 0) return@withContext file
            images.mkdirs()
            val temporary = File.createTempFile("badge", null, images)
            try {
                val input = httpGet(url) ?: return@withContext null
                input.use { source -> temporary.outputStream().use { source.copyTo(it) } }
                file.takeIf { temporary.renameTo(file) }
            } catch (e: IOException) {
                null
            } finally {
                temporary.delete()
            }
        }
    }

    private companion object {
        const val IMAGES_AT_ONCE = 4
        const val LIST_MS = 7 * 24 * 60 * 60 * 1000L
    }
}
