package io.github.gerruhtz.thunderclap

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** A console on the RomM server. */
data class Platform(val id: Int, val console: Console, val count: Int)

/** A game on the RomM server. [game] describes it like one of our own, but can't be played. */
data class RemoteGame(
    val id: Int,
    val game: Game,
    /** Its name on the server, which may hold characters a memory card can't store. */
    val serverName: String,
    val size: Long,
    val cover: String?,
    val smallCover: String?,
    val singleFile: Boolean,
) {
    /** What [Game.fileKey] is for our own copy. */
    val key: String get() = if (singleFile) game.fileKey else setKey(game.consoleId, game.fileName, size)
}

/** One of the files of a game on the RomM server. */
class RemoteFile(val id: Int, val name: String, val size: Long, val checksum: String?)

sealed interface DownloadState {
    data object Waiting : DownloadState

    /** Something RomM does, so we don't know how far it is. */
    data class Busy(val what: String) : DownloadState

    data class Running(val done: Long, val total: Long, val verb: String = "Downloading") : DownloadState {
        val percent: Int get() = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
    }

    data class Failed(val reason: String) : DownloadState

    val label: String
        get() = when (this) {
            Waiting -> "Waiting"
            is Busy -> what
            is Running -> "$verb $percent%"
            is Failed -> reason
        }
}

val DownloadState?.isActive: Boolean get() = this != null && this !is DownloadState.Failed

/** Something that takes a while, one at a time. [key] is the game's address. */
private class Transfer(
    val key: String,
    val title: String,
    val start: DownloadState,
    val undo: () -> Unit = {},
    val work: suspend (Romm) -> Unit,
)

/** What is on the user's RomM server, and what goes to and from it. Main thread only. */
class RemoteLibrary(
    private val scope: CoroutineScope,
    private val context: Context,
    private val downloader: Downloader,
    private val mover: Mover,
    private val onDownloaded: suspend (RemoteGame) -> Unit,
    /** Also gets whether RomM has the game. */
    private val onDeleted: suspend (Game, Boolean) -> Unit,
) {
    var romm by mutableStateOf<Romm?>(null)
        private set
    var platforms by mutableStateOf(emptyList<Platform>())
        private set

    var found by mutableStateOf(emptyList<RemoteGame>())
        private set

    /** Why there is nothing to see, if there is a reason. */
    var status by mutableStateOf<String?>(null)
        private set

    private val games = mutableStateMapOf<Int, List<RemoteGame>>()
    private val byUri = mutableMapOf<String, RemoteGame>()
    private val infos = mutableMapOf<String, GameInfo>()
    private val transfers = mutableStateMapOf<String, DownloadState>()
    private val titles = mutableMapOf<String, String>()
    private val queue = ArrayDeque<Transfer>()

    /** The files RomM has, by [Game.fileKey]. Kept on disk, so we also know without a connection. */
    private var catalog by mutableStateOf<Map<String, Int>?>(null)
    private val catalogFile = File(context.filesDir, "romm-catalog-2.json")
    private var cataloging: Job? = null

    @Volatile
    private var shown = 0L
    private var loading: Job? = null
    private var worker: Job? = null
    private var running: Pair<String, Job>? = null

    private val covers = File(context.cacheDir, "covers")
    private val coverRequests = Semaphore(COVERS_AT_ONCE)

    fun connect(server: Romm?) {
        romm = server
        loading?.cancel()
        platforms = emptyList()
        games.clear()
        byUri.clear()
        infos.clear()
        status = null
        cataloging?.cancel()
        catalog = null
        if (server == null) {
            catalogFile.delete()
            return
        }
        scope.launch {
            val known = withContext(Dispatchers.IO) { readCatalog() }
            if (catalog == null) catalog = known
            refreshCatalog(force = false)
        }
    }

    private fun readCatalog(): Map<String, Int>? = try {
        JSONObject(catalogFile.readText()).let { json -> json.keys().asSequence().associateWith { json.getInt(it) } }
    } catch (e: IOException) {
        null
    } catch (e: JSONException) {
        null
    }

    fun games(platform: Platform): List<RemoteGame> = games[platform.id].orEmpty()

    /** Gets the list again, while the screen shows the one we already had. */
    fun load(platform: Platform?) {
        val server = romm ?: return
        loading?.cancel()
        status = "Loading…"
        loading = scope.launch {
            status = try {
                val found = if (platform == null) {
                    platforms = withContext(Dispatchers.IO) { server.platforms() }
                    platforms.size
                } else {
                    val list = withContext(Dispatchers.IO) { server.games(platform) }
                    list.forEach { byUri[it.game.uri] = it }
                    games[platform.id] = list
                    list.size
                }
                if (found == 0) "Nothing here" else null
            } catch (e: IOException) {
                ProbeLog.add("RomM list failed: ${e.message}")
                explain(e)
            }
        }
    }

    /** Looks for games by name on the server, into [found]. */
    fun search(query: String) {
        found = emptyList()
        val server = romm ?: return
        loading?.cancel()
        status = "Searching…"
        loading = scope.launch {
            status = try {
                found = withContext(Dispatchers.IO) { server.search(query) }
                found.forEach { byUri[it.game.uri] = it }
                null
            } catch (e: IOException) {
                explain(e)
            }
        }
    }

    /** Gets a game's cover, unless we have it. Null when there is none, or no connection. */
    suspend fun cover(game: Game, large: Boolean): File? {
        val remote = byUri[game.uri] ?: return null
        val server = romm ?: return null
        val path = (if (large) remote.cover ?: remote.smallCover else remote.smallCover ?: remote.cover) ?: return null
        val file = File(covers, sha1(path))
        return coverRequests.withPermit {
            withContext(Dispatchers.IO) {
                if (file.length() > 0) return@withContext file
                covers.mkdirs()
                // Both screens can ask for the same cover at once.
                val temporary = File.createTempFile("cover", null, covers)
                try {
                    val input = server.image(path) ?: return@withContext null
                    input.use { source -> temporary.outputStream().use { source.copyTo(it) } }
                    file.takeIf { temporary.renameTo(file) }
                } catch (e: IOException) {
                    ProbeLog.add("No cover: ${e.message}")
                    null
                } finally {
                    temporary.delete()
                }
            }
        }
    }

    /** What RomM knows about one of its games, or null without an answer. */
    suspend fun info(game: Game): GameInfo? {
        infos[game.uri]?.let { return it }
        val id = byUri[game.uri]?.id ?: return null
        val server = romm ?: return null
        return try {
            withContext(Dispatchers.IO) { server.info(id) }?.also { infos[game.uri] = it }
        } catch (e: IOException) {
            null
        }
    }

    /** Whether RomM has this very file. Null when we don't know. */
    fun hasCopy(game: Game): Boolean? = if (romm == null) null else catalog?.containsKey(game.fileKey)

    /** Its number on RomM, if RomM has this very file. */
    fun idOf(game: Game): Int? = if (romm == null) null else catalog?.get(game.fileKey)

    /** Finds out which games RomM has, but not every time. */
    fun refreshCatalog(force: Boolean) {
        val server = romm ?: return
        val age = System.currentTimeMillis() - catalogFile.lastModified()
        if (cataloging?.isActive == true || (!force && catalog != null && age in 0..CATALOG_MS)) return
        cataloging = scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { server.catalog() }
                keepCatalog(found)
                ProbeLog.add("RomM has ${found.size} games to compare with")
            } catch (e: IOException) {
                ProbeLog.add("Couldn't compare with RomM: ${e.message}")
            }
        }
    }

    private suspend fun keepCatalog(found: Map<String, Int>) {
        catalog = found
        withContext(Dispatchers.IO) { catalogFile.writeText(JSONObject(found).toString()) }
    }

    fun download(remote: RemoteGame) {
        val started = SystemClock.elapsedRealtime()
        add(
            Transfer(
                key = remote.game.uri,
                title = remote.game.title,
                start = DownloadState.Running(0, remote.size),
                undo = { downloader.discard(remote) },
            ) { server ->
                save(server, remote)
                catalog?.let { keepCatalog(it + (remote.key to remote.id)) }
                onDownloaded(remote)
                ProbeLog.add("Downloaded ${remote.size} bytes in ${(SystemClock.elapsedRealtime() - started) / 1000} s")
            },
        )
    }

    /** Deletes a game here that RomM has a copy of. */
    fun deleteLocal(game: Game) = add(
        Transfer(game.uri, game.title, DownloadState.Running(0, game.totalSize, "Checking")) { server ->
            val id = catalog?.get(game.fileKey) ?: throw DownloadRefused("RomM doesn't have this game")
            mover.delete(server, game, id) { show(game.uri, it) }
            onDeleted(game, true)
        },
    )

    /** Deletes a game here that RomM doesn't have. */
    fun deleteForGood(game: Game) = add(
        Transfer(game.uri, game.title, DownloadState.Busy("Deleting")) {
            mover.deleteForGood(game)
            onDeleted(game, false)
        },
    )

    /** Uploads a game to RomM, and then deletes it here. */
    fun moveToRomm(game: Game) = add(
        Transfer(game.uri, game.title, DownloadState.Running(0, game.totalSize, "Uploading")) { server ->
            mover.move(server, game) { show(game.uri, it) }
            onDeleted(game, true)
            refreshCatalog(force = true)
        },
    )

    fun state(uri: String): DownloadState? = transfers[uri]

    fun cancel(uri: String) {
        queue.removeAll { it.key == uri }
        running?.let { (key, job) -> if (key == uri) job.cancel() }
        transfers.remove(uri)
    }

    /** What is going on, or null when nothing is. */
    val summary: String?
        get() {
            val waiting = transfers.values.count { it is DownloadState.Waiting }
            val (key, state) = transfers.entries.find { it.value is DownloadState.Running || it.value is DownloadState.Busy }
                ?: return if (waiting > 0) "Starting" else null
            val more = if (waiting > 0) "  ·  $waiting more" else ""
            return "${titles[key]}  ·  ${state.label}$more"
        }

    private fun add(transfer: Transfer) {
        val state = transfers[transfer.key]
        if (state != null && state !is DownloadState.Failed) return
        transfers[transfer.key] = DownloadState.Waiting
        titles[transfer.key] = transfer.title
        queue += transfer
        if (worker?.isActive != true) worker = scope.launch { work() }
        DownloadService.start(context)
    }

    private suspend fun work() {
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            // A job of its own, so cancelling one leaves the rest of the queue alone.
            val job = scope.launch { run(next) }
            running = next.key to job
            job.join()
            running = null
        }
    }

    private suspend fun run(transfer: Transfer) {
        val server = romm
        if (server == null) {
            transfers[transfer.key] = DownloadState.Failed("RomM is not connected")
            return
        }
        transfers[transfer.key] = transfer.start
        try {
            transfer.work(server)
            transfers.remove(transfer.key)
        } catch (e: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { transfer.undo() }
            throw e
        } catch (e: IOException) {
            ProbeLog.add("Transfer failed: ${e.message}")
            transfers[transfer.key] = DownloadState.Failed(explain(e))
        } catch (e: SecurityException) {
            ProbeLog.add("Transfer refused: ${e.message}")
            transfers[transfer.key] = DownloadState.Failed("Can't write to the ROM folder")
        }
    }

    /** From any thread, and often, so not every step gets shown. */
    private fun show(key: String, state: DownloadState) {
        val now = SystemClock.elapsedRealtime()
        if (state is DownloadState.Running && now - shown < PROGRESS_MS) return
        shown = now
        // Not when it was cancelled in the meantime.
        scope.launch { if (transfers[key].isActive) transfers[key] = state }
    }

    /** Carries on where it was after a lost connection, such as when the device slept. */
    private suspend fun save(server: Romm, remote: RemoteGame) {
        val key = remote.game.uri
        var reached = 0L
        var failures = 0
        while (true) {
            try {
                return withContext(Dispatchers.IO) {
                    downloader.save(server, remote) { done, total ->
                        ensureActive()
                        show(key, DownloadState.Running(done, total))
                    }
                }
            } catch (e: IOException) {
                if (e is HttpException || e is DownloadRefused) throw e
                val now = (transfers[key] as? DownloadState.Running)?.done ?: 0
                failures = if (now > reached) 1 else failures + 1
                reached = maxOf(reached, now)
                if (failures > RETRIES) throw e
                ProbeLog.add("Download interrupted, trying again: ${e.message}")
                delay(RETRY_MS * failures)
            }
        }
    }

    private fun explain(e: IOException): String = when {
        e is DownloadRefused -> e.message.orEmpty()
        e is HttpException && e.status in listOf(401, 403) -> "RomM no longer lets us in. Connect it again in Settings."
        e is HttpException -> "RomM answered with error ${e.status}"
        else -> "Can't reach RomM"
    }

    private companion object {
        const val COVERS_AT_ONCE = 4
        const val CATALOG_MS = 60 * 60 * 1000L
        const val PROGRESS_MS = 500L
        const val RETRIES = 5
        const val RETRY_MS = 3000L
    }
}
