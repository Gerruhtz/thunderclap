package io.github.gerruhtz.thunderclap

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

private const val CHUNK = 16 * 1024 * 1024L
private const val READ_BUFFER = 256 * 1024
private const val TRIES = 5
private const val TRY_AGAIN_MS = 3000L
private const val SCAN_CHECK_MS = 3000L
private const val SCAN_CHECKS = 600

/** How RomM wants a file cut up: every part as long as the first, except the last. */
class Chunks(val total: Long) {
    val count: Int = ((total + CHUNK - 1) / CHUNK).toInt()
    private val size: Long = if (count == 0) 0 else (total + count - 1) / count

    fun size(index: Int): Int = (if (index < count - 1) size else total - size * (count - 1)).toInt()
}

/**
 * Moves games from this device to RomM. Only [deleteForGood] deletes one without checking
 * that RomM has an exact copy. [beforeDelete] gets a game and its number on RomM.
 */
class Mover(private val context: Context, private val beforeDelete: suspend (Int, Game) -> Unit) {
    /** One of the files of a game on this device. */
    private class Part(val uri: Uri, val name: String, val size: Long)

    /** Deletes [game], which RomM should have as number [id]. */
    suspend fun delete(romm: Romm, game: Game, id: Int, report: (DownloadState) -> Unit) {
        val there = io { romm.has(id, game) }
        if (!there) throw DownloadRefused("RomM no longer has this game, so it stays here")
        beforeDelete(id, game)
        if (game.related.isNotEmpty()) {
            deleteSetIfSame(romm, parts(game), id, report)
            return
        }
        val sum = open(game).use { checksum(it, game.size, report) }
        deleteIfSame(romm, game, id, sum, report)
    }

    /** Deletes [game], also when RomM doesn't have it. */
    suspend fun deleteForGood(game: Game) {
        if (game.related.isEmpty()) io { delete(Uri.parse(game.uri)) } else deleteSet(parts(game))
    }

    /** Uploads [game], waits until RomM has added it, and then deletes it here. */
    suspend fun move(romm: Romm, game: Game, report: (DownloadState) -> Unit) {
        val platform = io { romm.allPlatforms() }.filter { it.console.id == game.consoleId }.maxByOrNull { it.count }
            ?: throw DownloadRefused("RomM has no folder for ${consoleById(game.consoleId)?.name}")
        if (game.related.isNotEmpty()) {
            moveSet(romm, platform, game, report)
            return
        }
        // It can be there already, for example when an earlier try was interrupted.
        val present = io { romm.find(platform, game) }
        val sum = if (present != null) open(game).use { checksum(it, game.size, report) } else upload(romm, platform, game, report)
        val id = present ?: waitUntilAdded(romm, platform, game, report)
        beforeDelete(id, game)
        deleteIfSame(romm, game, id, sum, report)
    }

    /**
     * The sheet goes first, as RomM needs a game to add the other files to. RomM then
     * makes a folder of it.
     */
    private suspend fun moveSet(romm: Romm, platform: Platform, game: Game, report: (DownloadState) -> Unit) {
        val parts = parts(game)
        val sheet = game.copy(related = emptyList(), relatedSize = 0)
        val name = game.fileName.substringBeforeLast('.')
        suspend fun find() = persist { romm.findSet(platform, name) ?: romm.find(platform, sheet) }
        val id = find() ?: run {
            upload(romm, platform, sheet, report)
            waitUntilAdded(romm, platform, sheet, report)
        }
        val present = persist { romm.files(id) }.map { it.name.lowercase() }
        for (part in parts) {
            if (part.name.lowercase() !in present) upload(romm, platform, sheet.copy(uri = "${part.uri}", fileName = part.name, size = part.size), report, id)
        }
        report(DownloadState.Busy("RomM is adding it"))
        fun complete(files: List<RemoteFile>) = parts.all { part -> files.any { it.name.equals(part.name, ignoreCase = true) } }
        repeat(TRIES) { attempt ->
            // It may have another number now that it is a folder.
            val now = find()
            if (now != null && complete(persist { romm.files(now) })) {
                beforeDelete(now, game)
                deleteSetIfSame(romm, parts, now, report)
                return
            }
            scan(romm, platform, report)
            delay(TRY_AGAIN_MS * attempt)
        }
        throw DownloadRefused("RomM didn't add the whole game, so it stays here")
    }

    private suspend fun deleteSetIfSame(romm: Romm, parts: List<Part>, id: Int, report: (DownloadState) -> Unit) {
        val files = io { romm.files(id) }.associateBy { it.name.lowercase() }
        for (part in parts) {
            val file = files[part.name.lowercase()]
            val sum = io { open(part.uri) }.use { checksum(it, part.size, report) }
            val same = file != null && file.size == part.size &&
                (file.checksum == sum || io { romm.readFile(id, file) }.use { checksum(it, part.size, report) } == sum)
            if (!same) throw DownloadRefused("RomM's copy is different, so the game stays here")
        }
        deleteSet(parts)
    }

    /** The sheet goes last, so what is left is still one game if this gets interrupted. */
    private suspend fun deleteSet(parts: List<Part>) = io {
        parts.asReversed().forEach { delete(it.uri) }
        deleteFolder(parts.first())
    }

    /** Removes the folder a game had for itself, once it is empty. */
    private fun deleteFolder(sheet: Part) {
        val id = DocumentsContract.getDocumentId(sheet.uri).substringBeforeLast('/')
        if (id.substringAfterLast('/') != sheet.name.substringBeforeLast('.')) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(sheet.uri, id)
        val isEmpty = context.contentResolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.count == 0 }
        if (isEmpty == true) {
            DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(sheet.uri, id))
        }
    }

    /** The sheet first. */
    private suspend fun parts(game: Game): List<Part> = io {
        (listOf(game.uri) + game.related).map { text ->
            val uri = Uri.parse(text)
            context.contentResolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE), null, null, null)?.use {
                if (it.moveToFirst()) Part(uri, it.getString(0), it.getLong(1)) else null
            } ?: throw IOException("Can't find a file of the game")
        }
    }

    private fun delete(uri: Uri) {
        if (!DocumentsContract.deleteDocument(context.contentResolver, uri)) throw DownloadRefused("Android didn't delete the game")
    }

    private suspend fun deleteIfSame(romm: Romm, game: Game, id: Int, sum: String, report: (DownloadState) -> Unit) {
        // RomM looks inside archives, and skips the checksum for some consoles. Then read its copy back.
        val same = io { romm.checksum(id) } == sum ||
            io { romm.read(id, game) }.use { checksum(it, game.size, report) } == sum
        if (!same) throw DownloadRefused("RomM's copy is different, so the game stays here")
        io { delete(Uri.parse(game.uri)) }
    }

    /** Returns the checksum of what was sent. With [into], it becomes one of the files of that game on RomM. */
    private suspend fun upload(
        romm: Romm, platform: Platform, game: Game, report: (DownloadState) -> Unit, into: Int? = null,
    ): String {
        val chunks = Chunks(game.size)
        // Null when RomM has a file with this name, which it may not have added yet.
        val upload = io { romm.startUpload(platform, game.fileName, game.size, chunks.count, into) }
            ?: return open(game).use { checksum(it, game.size, report) }
        val digest = MessageDigest.getInstance("MD5")
        try {
            open(game).use { input ->
                var done = 0L
                for (index in 0 until chunks.count) {
                    report(DownloadState.Running(done, game.size, "Uploading"))
                    val bytes = io { input.readNBytes(chunks.size(index)) }
                    if (bytes.size != chunks.size(index)) throw DownloadRefused("The game changed during the upload")
                    digest.update(bytes)
                    persist { romm.sendChunk(upload, index, bytes) }
                    done += bytes.size
                }
            }
        } catch (e: Exception) {
            // Also when cancelled, as RomM would keep the parts for a day.
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    romm.cancelUpload(upload)
                } catch (e: IOException) {
                    ProbeLog.add("Couldn't cancel the upload: ${e.message}")
                }
            }
            throw e
        }
        report(DownloadState.Busy("RomM is saving it"))
        try {
            io { romm.completeUpload(upload) }
        } catch (e: IOException) {
            // It may be done all the same. We look for the game before deleting anything.
            ProbeLog.add("No answer after the upload: ${e.message}")
        }
        return digest.digest().toHex()
    }

    /** RomM only knows a new file once it has scanned for it. */
    private suspend fun waitUntilAdded(romm: Romm, platform: Platform, game: Game, report: (DownloadState) -> Unit): Int {
        report(DownloadState.Busy("RomM is adding it"))
        repeat(TRIES) { attempt ->
            scan(romm, platform, report)
            persist { romm.find(platform, game) }?.let { return it }
            delay(TRY_AGAIN_MS * (attempt + 1))
        }
        throw DownloadRefused("RomM didn't add the game, so it stays here")
    }

    /** When another scan is running, waits for that one, which may find the game as well. */
    private suspend fun scan(romm: Romm, platform: Platform, report: (DownloadState) -> Unit) {
        val scan = persist { romm.startScan(platform) } ?: return
        repeat(SCAN_CHECKS) {
            val percent = persist { romm.scanProgress(scan) } ?: return
            report(DownloadState.Busy("RomM is adding it, $percent%"))
            delay(SCAN_CHECK_MS)
        }
    }

    private suspend fun checksum(input: InputStream, size: Long, report: (DownloadState) -> Unit): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(READ_BUFFER)
        var done = 0L
        while (true) {
            ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
            done += count
            report(DownloadState.Running(done, size, "Checking"))
        }
        digest.digest().toHex()
    }

    private suspend fun open(game: Game): InputStream = io { open(Uri.parse(game.uri)) }

    private fun open(uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw IOException("Can't open the game")

    /** Tries a few times when the connection is lost. */
    private suspend fun <T> persist(block: () -> T): T {
        repeat(TRIES - 1) { attempt ->
            try {
                return io(block)
            } catch (e: IOException) {
                if (e is HttpException || e is DownloadRefused) throw e
                ProbeLog.add("RomM didn't answer, trying again: ${e.message}")
                delay(TRY_AGAIN_MS * (attempt + 1))
            }
        }
        return io(block)
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
}
