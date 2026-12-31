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
)

sealed interface DownloadState {
    data object Waiting : DownloadState
    data class Running(val done: Long, val total: Long) : DownloadState {
        val percent: Int get() = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
    }
    data class Failed(val reason: String) : DownloadState
}

/** What is on the user's RomM server, and the downloads from it. Main thread only. */
class RemoteLibrary(
    private val scope: CoroutineScope,
    private val context: Context,
    private val downloader: Downloader,
    private val onDownloaded: suspend (RemoteGame) -> Unit,
) {
    var romm by mutableStateOf<Romm?>(null)
        private set
    var platforms by mutableStateOf(emptyList<Platform>())
        private set

    /** Why there is nothing to see, if there is a reason. */
    var status by mutableStateOf<String?>(null)
        private set

    private val games = mutableStateMapOf<Int, List<RemoteGame>>()
    private val byUri = mutableMapOf<String, RemoteGame>()
    private val downloads = mutableStateMapOf<Int, DownloadState>()
    private val names = mutableMapOf<Int, String>()
    private val queue = ArrayDeque<RemoteGame>()
    private var loading: Job? = null
    private var worker: Job? = null
    private var running: Pair<Int, Job>? = null

    private val covers = File(context.cacheDir, "covers")
    private val coverRequests = Semaphore(COVERS_AT_ONCE)

    fun connect(server: Romm?) {
        romm = server
        loading?.cancel()
        platforms = emptyList()
        games.clear()
        byUri.clear()
        status = null
    }

    fun games(platform: Platform): List<RemoteGame> = games[platform.id].orEmpty()

    fun state(remote: RemoteGame): DownloadState? = downloads[remote.id]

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

    fun download(remote: RemoteGame) {
        val state = downloads[remote.id]
        if (state != null && state !is DownloadState.Failed) return
        downloads[remote.id] = DownloadState.Waiting
        names[remote.id] = remote.game.title
        queue += remote
        if (worker?.isActive != true) worker = scope.launch { work() }
        DownloadService.start(context)
    }

    fun cancel(remote: RemoteGame) {
        queue.removeAll { it.id == remote.id }
        running?.let { (id, job) -> if (id == remote.id) job.cancel() }
        downloads.remove(remote.id)
    }

    /** What is being downloaded, or null when nothing is. */
    val summary: String?
        get() {
            val waiting = downloads.values.count { it is DownloadState.Waiting }
            val (id, state) = downloads.entries.find { it.value is DownloadState.Running }
                ?: return if (waiting > 0) "Starting download" else null
            val more = if (waiting > 0) "  ·  $waiting more" else ""
            return "${names[id]}  ·  ${(state as DownloadState.Running).percent}%$more"
        }

    private suspend fun work() {
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            // A job of its own, so cancelling one leaves the rest of the queue alone.
            val job = scope.launch { run(next) }
            running = next.id to job
            job.join()
            running = null
        }
    }

    private suspend fun run(remote: RemoteGame) {
        val server = romm
        if (server == null) {
            downloads[remote.id] = DownloadState.Failed("RomM is not connected")
            return
        }
        downloads[remote.id] = DownloadState.Running(0, remote.size)
        val started = SystemClock.elapsedRealtime()
        try {
            save(server, remote)
            onDownloaded(remote)
            downloads.remove(remote.id)
            ProbeLog.add("Downloaded ${remote.size} bytes in ${(SystemClock.elapsedRealtime() - started) / 1000} s")
        } catch (e: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { downloader.discard(remote) }
            throw e
        } catch (e: IOException) {
            ProbeLog.add("Download failed: ${e.message}")
            downloads[remote.id] = DownloadState.Failed(explain(e))
        } catch (e: SecurityException) {
            ProbeLog.add("Download refused: ${e.message}")
            downloads[remote.id] = DownloadState.Failed("Can't write to the ROM folder")
        }
    }

    /** Carries on where it was after a lost connection, such as when the device slept. */
    private suspend fun save(server: Romm, remote: RemoteGame) {
        var reached = 0L
        var failures = 0
        while (true) {
            try {
                return withContext(Dispatchers.IO) {
                    var shown = 0L
                    downloader.save(server, remote) progress@{ done, total ->
                        ensureActive()
                        val now = SystemClock.elapsedRealtime()
                        if (now - shown < PROGRESS_MS) return@progress
                        shown = now
                        scope.launch {
                            if (downloads[remote.id] is DownloadState.Running) {
                                downloads[remote.id] = DownloadState.Running(done, total)
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                if (e is HttpException || e is DownloadRefused) throw e
                val now = (downloads[remote.id] as? DownloadState.Running)?.done ?: 0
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
        const val PROGRESS_MS = 500L
        const val RETRIES = 5
        const val RETRY_MS = 3000L
    }
}
