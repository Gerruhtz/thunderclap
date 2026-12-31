package io.github.gerruhtz.thunderclap

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** A download that trying again won't help. */
class DownloadRefused(message: String) : IOException(message)

/** Where to put a game: in [parent], or in a new folder in there. */
class DownloadFolder(val parent: Node, val create: String?)

private const val PART = ".part"
private const val BUFFER = 256 * 1024
private const val SPARE_BYTES = 200L * 1024 * 1024
private const val FOLDER_DEPTH = 2

/** The console's own folder, or else the place that has most of the other consoles' folders. */
fun downloadFolder(roots: List<Node>, console: Console): DownloadFolder? {
    val folders = roots.flatMap { foldersIn(it, 0) }
    folders.find { consoleForFolder(it.name) == console }?.let { return DownloadFolder(it, null) }
    val parent = folders.filter { consoleForFolder(it.name) == null }
        .maxByOrNull { folder -> folder.children.count { it.isFolder && consoleForFolder(it.name) != null } }
    return parent?.let { DownloadFolder(it, console.id) }
}

/** Nearest first. What is inside a console's folder is not interesting. */
private fun foldersIn(folder: Node, depth: Int): List<Node> {
    if (depth == FOLDER_DEPTH || consoleForFolder(folder.name) != null) return listOf(folder)
    return listOf(folder) + folder.children
        .filter { it.isFolder && !it.name.startsWith(".") && it.name != "Android" }
        .flatMap { foldersIn(it, depth + 1) }
}

/** Memory cards don't accept every character. */
fun safeFileName(name: String): String =
    name.map { if (it in "\"*/:<>?\\|" || it.code < 32) '_' else it }.joinToString("")

/** Saves games in the ROM folder. Slow, so keep it off the main thread. */
class Downloader(private val context: Context, private val store: LibraryStore) {
    private val resolver = context.contentResolver

    /**
     * Downloads to a ".part" file, which scans ignore, and carries on with one that
     * is already there. [onProgress] is called often and may throw to stop.
     */
    fun save(romm: Romm, remote: RemoteGame, onProgress: (Long, Long) -> Unit) {
        val folder = folder(remote, create = true) ?: throw DownloadRefused("No ROM folder to save it in")
        val fileName = remote.game.fileName
        val files = store.children(folder)
        if (files.any { it.name.equals(fileName, ignoreCase = true) }) return
        val part = files.find { it.name == fileName + PART }?.let { Uri.parse(it.uri) }
            ?: create(folder, "application/octet-stream", fileName + PART)
        write(romm, remote, part, onProgress)
        DocumentsContract.renameDocument(resolver, part, fileName)
        store.setPartVersion(part.toString(), null)
    }

    /** Removes what we have of an unfinished download. */
    fun discard(remote: RemoteGame) {
        try {
            val folder = folder(remote, create = false) ?: return
            val part = store.children(folder).find { it.name == remote.game.fileName + PART } ?: return
            DocumentsContract.deleteDocument(resolver, Uri.parse(part.uri))
            store.setPartVersion(part.uri, null)
        } catch (e: IOException) {
            ProbeLog.add("Couldn't remove an unfinished download: ${e.message}")
        } catch (e: SecurityException) {
            ProbeLog.add("Couldn't remove an unfinished download: ${e.message}")
        }
    }

    private fun write(romm: Romm, remote: RemoteGame, part: Uri, onProgress: (Long, Long) -> Unit) {
        val descriptor = resolver.openFileDescriptor(part, "rw") ?: throw IOException("Can't open the file")
        descriptor.use {
            val file = FileOutputStream(it.fileDescriptor).channel
            // Without knowing which version we have a part of, we can't add to it.
            val version = store.partVersion(part.toString())
            val have = if (version == null) 0 else file.size()
            if (have > 0 && have == remote.size) return
            val space = try {
                Os.fstatvfs(it.fileDescriptor).run { f_bavail * f_frsize }
            } catch (e: ErrnoException) {
                throw IOException(e)
            }
            if (remote.size - have > space - SPARE_BYTES) throw DownloadRefused("Not enough free space")
            romm.content(remote, have.takeIf { size -> size < remote.size } ?: 0, version).use { answer ->
                file.truncate(answer.start)
                file.position(answer.start)
                store.setPartVersion(part.toString(), answer.version)
                val total = answer.total ?: remote.size
                val buffer = ByteArray(BUFFER)
                var done = answer.start
                while (true) {
                    onProgress(done, total)
                    val count = answer.stream.read(buffer)
                    if (count < 0) break
                    val bytes = ByteBuffer.wrap(buffer, 0, count)
                    while (bytes.hasRemaining()) file.write(bytes)
                    done += count
                }
                if (done != total) throw IOException("Got $done of $total bytes")
                file.force(true)
            }
        }
    }

    private fun folder(remote: RemoteGame, create: Boolean): Uri? {
        val console = consoleById(remote.game.consoleId) ?: return null
        val target = downloadFolder(store.writableRoots(), console) ?: return null
        val parent = Uri.parse(target.parent.uri)
        return when {
            target.create == null -> parent
            create -> create(parent, Document.MIME_TYPE_DIR, target.create)
            else -> null
        }
    }

    private fun create(folder: Uri, type: String, name: String): Uri =
        DocumentsContract.createDocument(resolver, folder, type, name) ?: throw IOException("Can't create $type")
}
