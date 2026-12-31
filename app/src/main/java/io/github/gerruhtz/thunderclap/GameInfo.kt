package io.github.gerruhtz.thunderclap

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

/** What a game is about. [source] is who wrote it. */
data class GameInfo(
    val summary: String?,
    val year: Int?,
    val genres: List<String>,
    val players: String?,
    val developer: String?,
    val source: String,
) {
    val isEmpty: Boolean get() = summary == null && year == null && genres.isEmpty() && players == null && developer == null

    /** Such as "2005  ·  Role Playing Game  ·  1-5 players  ·  Game Freak". */
    val facts: String
        get() = listOfNotNull(
            year?.toString(),
            genres.take(2).joinToString(", ").ifEmpty { null },
            players?.let { if (it == "1") "1 player" else "$it players" },
            developer,
        ).joinToString("  ·  ")
}

/** Somewhere to get game info. Slow, so keep it off the main thread. */
interface InfoSource {
    val name: String

    /** Leaves out games it doesn't know. Throws [IOException] when it can't be reached. */
    suspend fun info(games: List<Game>): Map<Game, GameInfo>
}

/** The info we have. An empty file means we looked and there is none. */
class InfoLibrary(context: Context) {
    private class Known(val info: GameInfo?)

    private val directory = File(context.filesDir, "info").apply { mkdirs() }
    private val cache = ConcurrentHashMap<String, Known>()

    fun find(game: Game): GameInfo? = cache.getOrPut(game.uri) { Known(read(file(game))) }.info

    /** Games we have not looked up yet. */
    fun incomplete(games: List<Game>): List<Game> = games.filter { !file(it).exists() }

    /** Looks again for these games next time, if we found nothing. */
    fun forgetMissing(games: List<Game>) = games.map(::file).forEach { if (it.exists() && it.length() == 0L) it.delete() }

    /** Takes the first answer of [sources] for each game. Returns those that failed. [all] is false if there are more sources to ask. */
    suspend fun fetch(games: List<Game>, sources: List<InfoSource>, all: Boolean = true): Map<InfoSource, IOException> {
        val failed = mutableMapOf<InfoSource, IOException>()
        var todo = games
        for (source in sources) {
            if (todo.isEmpty()) break
            try {
                val found = source.info(todo).filterValues { !it.isEmpty }
                found.forEach { (game, info) -> save(game, info) }
                todo = todo - found.keys
            } catch (e: IOException) {
                failed[source] = e
            }
        }
        // Only remember that there is none if everyone had the chance to answer.
        if (all && failed.isEmpty()) todo.map(::file).forEach { if (!it.exists()) it.createNewFile() }
        return failed
    }

    private fun save(game: Game, info: GameInfo) {
        val json = JSONObject()
            .put("summary", info.summary)
            .put("year", info.year)
            .put("genres", info.genres.joinToString("\n"))
            .put("players", info.players)
            .put("developer", info.developer)
            .put("source", info.source)
        val target = file(game)
        val temporary = File(target.path + ".tmp")
        temporary.writeText(json.toString())
        if (!temporary.renameTo(target)) throw IOException("Can't save game info")
        cache[game.uri] = Known(info)
    }

    private fun read(file: File): GameInfo? {
        if (file.length() == 0L) return null
        return try {
            val json = JSONObject(file.readText())
            GameInfo(
                summary = json.text("summary"),
                year = json.optInt("year").takeIf { it > 0 },
                genres = json.text("genres")?.split('\n').orEmpty(),
                players = json.text("players"),
                developer = json.text("developer"),
                source = json.optString("source"),
            )
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        }
    }

    private fun file(game: Game) = File(directory, sha1(game.uri) + ".json")
}

/** What RomM knows about a game, from all the places it looks. */
fun rommInfo(rom: JSONObject): GameInfo {
    val facts = rom.optJSONObject("metadatum") ?: JSONObject()
    fun list(key: String) = facts.optJSONArray(key)?.let { array -> List(array.length()) { array.optString(it) } }
        .orEmpty().filter { it.isNotBlank() }
    return GameInfo(
        summary = rom.text("summary")?.trim(),
        year = facts.optLong("first_release_date").takeIf { it != 0L }
            ?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).year },
        genres = list("genres"),
        players = facts.text("player_count"),
        developer = list("developers").firstOrNull() ?: list("companies").firstOrNull(),
        source = "RomM",
    )
}
