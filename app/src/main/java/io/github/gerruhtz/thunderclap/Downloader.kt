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
fun downloadFolder(roots: List<Node>, console: Console, choices: Map<String, FolderChoice> = emptyMap()): DownloadFolder? {
    fun consoleOf(folder: Node) = consoleForFolder(folder.name) ?: (choices[folder.uri] as? FolderChoice.For)?.console
    val folders = roots.flatMap { foldersIn(it, 0) }
    (folders.find { consoleForFolder(it.name) == console } ?: folders.find { consoleOf(it) == console })?.let { return DownloadFolder(it, null) }
    val parent = folders.filter { consoleOf(it) == null }
        .maxByOrNull { folder -> folder.children.count { it.isFolder && consoleOf(it) != null } }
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

    /** Files of unfinished games made of several files, by the game's number. Those would look like games. */
    private val unfinished = mutableMapOf<Int, MutableList<Uri>>()

    /**
     * Downloads to a ".part" file, which scans ignore, and carries on with one that
     * is already there. [onProgress] is called often and may throw to stop.
     */
    fun save(romm: Romm, remote: RemoteGame, onProgress: (Long, Long) -> Unit) {
        val folder = folder(remote, create = true) ?: throw DownloadRefused("No ROM folder to save it in")
        if (remote.singleFile) {
            save(folder, remote.game.fileName, remote.size, { have, version -> romm.content(remote, have, version) }, onProgress)
            return
        }
        val extensions = consoleById(remote.game.consoleId)?.extensions.orEmpty()
        val files = romm.files(remote.id)
        if (files.none { it.name.substringAfterLast('.', "").lowercase() in extensions }) {
            throw DownloadRefused("There is no game we know in this folder")
        }
        val name = remote.game.fileName
        val own = store.children(folder).find { it.isFolder && it.name.equals(name, ignoreCase = true) }?.let { Uri.parse(it.uri) }
            ?: create(folder, Document.MIME_TYPE_DIR, name)
        val total = files.sumOf { it.size }
        var before = 0L
        // The sheet goes last, as it makes the others look like a complete game.
        for (file in files.sortedBy { it.name.substringAfterLast('.', "").lowercase() in sheets }) {
            val saved = save(own, safeFileName(file.name), file.size, { have, version -> romm.fileContent(remote.id, file, have, version) }) { done, _ ->
                onProgress(before + done, total)
            }
            if (saved != null) unfinished.getOrPut(remote.id) { mutableListOf() } += saved
            before += file.size
        }
        unfinished.remove(remote.id)
    }

    /** Returns the new file, or null if it was there already. */
    private fun save(folder: Uri, name: String, size: Long, open: (Long, String?) -> Resumed, onProgress: (Long, Long) -> Unit): Uri? {
        val files = store.children(folder)
        if (files.any { it.name.equals(name, ignoreCase = true) }) return null
        val part = files.find { it.name == name + PART }?.let { Uri.parse(it.uri) }
            ?: create(folder, "application/octet-stream", name + PART)
        write(part, size, open, onProgress)
        val saved = DocumentsContract.renameDocument(resolver, part, name) ?: part
        store.setPartVersion(part.toString(), null)
        return saved
    }

    /** Removes what we have of an unfinished download. */
    fun discard(remote: RemoteGame) {
        try {
            val folder = folder(remote, create = false) ?: return
            val name = remote.game.fileName
            if (remote.singleFile) {
                store.children(folder).filter { it.name == name + PART }.forEach(::deletePart)
                return
            }
            unfinished.remove(remote.id).orEmpty().forEach { DocumentsContract.deleteDocument(resolver, it) }
            val own = store.children(folder).find { it.isFolder && it.name.equals(name, ignoreCase = true) } ?: return
            val uri = Uri.parse(own.uri)
            store.children(uri).filter { it.name.endsWith(PART) }.forEach(::deletePart)
            if (store.children(uri).isEmpty()) DocumentsContract.deleteDocument(resolver, uri)
        } catch (e: IOException) {
            ProbeLog.add("Couldn't remove an unfinished download: ${e.message}")
        } catch (e: SecurityException) {
            ProbeLog.add("Couldn't remove an unfinished download: ${e.message}")
        }
    }

    private fun deletePart(part: Node) {
        DocumentsContract.deleteDocument(resolver, Uri.parse(part.uri))
        store.setPartVersion(part.uri, null)
    }

    private fun write(part: Uri, size: Long, open: (Long, String?) -> Resumed, onProgress: (Long, Long) -> Unit) {
        val descriptor = resolver.openFileDescriptor(part, "rw") ?: throw IOException("Can't open the file")
        descriptor.use {
            val file = FileOutputStream(it.fileDescriptor).channel
            // Without knowing which version we have a part of, we can't add to it.
            val version = store.partVersion(part.toString())
            val have = if (version == null) 0 else file.size()
            if (have > 0 && have == size) return
            val space = try {
                Os.fstatvfs(it.fileDescriptor).run { f_bavail * f_frsize }
            } catch (e: ErrnoException) {
                throw IOException(e)
            }
            if (size - have > space - SPARE_BYTES) throw DownloadRefused("Not enough free space")
            open(if (have < size) have else 0, version).use { answer ->
                file.truncate(answer.start)
                file.position(answer.start)
                store.setPartVersion(part.toString(), answer.version)
                val total = answer.total ?: size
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
        val target = downloadFolder(store.writableRoots(), console, store.folderChoices()) ?: return null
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
