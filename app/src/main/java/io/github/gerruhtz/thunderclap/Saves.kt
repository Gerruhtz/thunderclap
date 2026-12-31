package io.github.gerruhtz.thunderclap

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

enum class SaveKind { Save, State }

/** One save of one game: which emulator wrote it, and how its file name ends. */
data class SaveKey(val rom: Int, val emulator: String, val suffix: String) {
    val kind: SaveKind get() = if (suffix.startsWith(".state")) SaveKind.State else SaveKind.Save
    override fun toString() = "$rom|$emulator|$suffix"
}

class LocalSave(val uri: String, val fileName: String, val modified: Long)

/** [version] changes whenever the content does. */
class RemoteSave(val id: Int, val key: SaveKey, val version: String, val size: Long, val modified: Long)

/** What both sides had when they were last the same. */
data class Synced(val local: String, val remote: String)

enum class SyncStep { Nothing, Remember, Upload, Download, Ask }

/** What to do, given the checksums of both sides now and when they were last the same. */
fun nextStep(local: String?, remote: String?, last: Synced?): SyncStep {
    if (local == remote) return if (local == null || last == Synced(local, local)) SyncStep.Nothing else SyncStep.Remember
    val localChanged = local != last?.local
    val remoteChanged = remote != last?.remote
    return when {
        // Deleting on one side never deletes on the other, but isn't undone either.
        local == null -> if (last == null) SyncStep.Download else SyncStep.Nothing
        remote == null -> if (localChanged) SyncStep.Upload else SyncStep.Nothing
        !localChanged && !remoteChanged -> SyncStep.Nothing
        !remoteChanged -> SyncStep.Upload
        !localChanged -> SyncStep.Download
        else -> SyncStep.Ask
    }
}

private val saveName = Regex("""^(.+?)(\.(?:srm|sav|state\d*|state\.auto))$""", RegexOption.IGNORE_CASE)

/** Splits "Game (USA).state1" into the game's file name and the rest. Null if it isn't a save. */
fun splitSaveName(fileName: String): Pair<String, String>? =
    saveName.find(fileName)?.let { it.groupValues[1] to it.groupValues[2].lowercase() }

/** The user has to choose, as both sides changed. */
class SaveConflict(val game: Game, val key: SaveKey, val local: LocalSave, val remote: RemoteSave)

class SyncReport(val uploaded: Int, val downloaded: Int, val conflicts: List<SaveConflict>)

/** Where one emulator keeps one kind of save. */
private class SaveFolder(val emulator: String, val kind: SaveKind, val files: List<Node>, place: () -> Uri) {
    /** Only created when needed. */
    val place: Uri by lazy(place)
}

/**
 * Keeps saves the same here and on RomM. RomM keeps every version of a save, and
 * whatever gets replaced here is kept as a backup.
 */
class SaveSync(private val context: Context, private val store: LibraryStore) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val stateFile = File(context.filesDir, "saves.json")
    private val backups = File(context.filesDir, "save-backups")
    private val lock = Mutex()
    private var synced: MutableMap<String, Synced>? = null

    /** Syncs the saves of [games], which are on RomM under the given numbers. */
    suspend fun sync(romm: Romm, games: Map<Int, Game>): SyncReport = lock.withLock {
        withContext(Dispatchers.IO) {
            val known = known()
            val folders = folders()
            val local = localSaves(folders, games)
            val remote = games.keys.chunked(ROMS_AT_ONCE).flatMap { romm.saves(it) }
                .groupBy { it.key }.mapValues { (_, versions) -> versions.maxBy { it.modified } }
            var uploaded = 0
            var downloaded = 0
            val conflicts = mutableListOf<SaveConflict>()
            for (key in local.keys + remote.keys) {
                ensureActive()
                val game = games[key.rom] ?: continue
                val here = local[key]
                val there = remote[key]
                val bytes = here?.let { read(Uri.parse(it.uri)) }
                // An emulator that was just opened can leave an empty file for a moment.
                if (bytes != null && bytes.isEmpty()) continue
                val sum = bytes?.let(::md5)
                when (nextStep(sum, there?.version, known["$key"])) {
                    SyncStep.Nothing -> Unit
                    SyncStep.Remember -> remember(key, Synced(sum!!, there!!.version))
                    SyncStep.Upload -> {
                        remember(key, Synced(sum!!, romm.uploadSave(key, here.fileName, bytes).version))
                        uploaded++
                    }
                    SyncStep.Download -> if (download(romm, game, there!!, here, folders)) downloaded++
                    SyncStep.Ask -> conflicts += SaveConflict(game, key, here!!, there!!)
                }
            }
            SyncReport(uploaded, downloaded, conflicts)
        }
    }

    suspend fun resolve(romm: Romm, conflict: SaveConflict, keepLocal: Boolean) = lock.withLock {
        withContext(Dispatchers.IO) {
            val key = conflict.key
            if (!keepLocal) {
                download(romm, conflict.game, conflict.remote, conflict.local, folders())
                return@withContext
            }
            // RomM only keeps one version of a state, so keep it here before replacing it.
            if (key.kind == SaveKind.State) backUp(key, romm.readSave(conflict.remote))
            val bytes = read(Uri.parse(conflict.local.uri))
            remember(key, Synced(md5(bytes), romm.uploadSave(key, conflict.local.fileName, bytes).version))
        }
    }

    /** Forgets what was the same, for when the user connects another server. */
    suspend fun forget() = lock.withLock {
        synced = null
        withContext(Dispatchers.IO) { stateFile.delete() }
    }

    /** The replaced saves of game [rom]. */
    fun backups(rom: Int): List<SaveKey> = backups.listFiles().orEmpty().mapNotNull { file ->
        val (id, emulator, suffix) = Uri.decode(file.name).split('|').takeIf { it.size == 3 } ?: return@mapNotNull null
        SaveKey(id.toIntOrNull() ?: return@mapNotNull null, emulator, suffix).takeIf { it.rom == rom }
    }

    /** Puts a replaced save back. The current one becomes the backup. */
    suspend fun restore(key: SaveKey, game: Game) = lock.withLock {
        withContext(Dispatchers.IO) {
            val bytes = backupFile(key).readBytes()
            val folders = folders()
            write(key, game, bytes, localSaves(folders, mapOf(key.rom to game))[key], folders)
        }
    }

    private suspend fun CoroutineScope.download(
        romm: Romm, game: Game, remote: RemoteSave, local: LocalSave?, folders: List<SaveFolder>,
    ): Boolean {
        val bytes = romm.readSave(remote)
        if (bytes.size.toLong() != remote.size) throw IOException("Got ${bytes.size} of ${remote.size} bytes of a save")
        // Not once the game has started, which is why the user stopped waiting.
        ensureActive()
        if (!write(remote.key, game, bytes, local, folders)) return false
        remember(remote.key, Synced(md5(bytes), remote.version))
        return true
    }

    /** False when this device has no place for it, for example because the emulator is missing. */
    private fun write(key: SaveKey, game: Game, bytes: ByteArray, local: LocalSave?, folders: List<SaveFolder>): Boolean {
        val target = if (local != null) {
            val uri = Uri.parse(local.uri)
            backUp(key, read(uri))
            uri
        } else {
            val folder = folders.find { it.emulator == key.emulator && it.kind == key.kind } ?: return false
            val name = game.fileName.substringBeforeLast('.') + key.suffix
            DocumentsContract.createDocument(resolver, folder.place, "application/octet-stream", name)
                ?: throw IOException("Can't create a save")
        }
        (resolver.openOutputStream(target, "wt") ?: throw IOException("Can't write a save")).use { it.write(bytes) }
        if (!read(target).contentEquals(bytes)) throw IOException("A save wasn't written well")
        return true
    }

    private fun backUp(key: SaveKey, bytes: ByteArray) {
        backups.mkdirs()
        val file = backupFile(key)
        val temporary = File(context.filesDir, "save.tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(file)) throw IOException("Can't back up a save")
    }

    private fun backupFile(key: SaveKey) = File(backups, Uri.encode("$key"))

    private fun read(uri: Uri): ByteArray =
        (resolver.openInputStream(uri) ?: throw IOException("Can't open a save")).use { it.readBytes() }

    private fun md5(bytes: ByteArray) = MessageDigest.getInstance("MD5").digest(bytes).toHex()

    private fun localSaves(folders: List<SaveFolder>, games: Map<Int, Game>): Map<SaveKey, LocalSave> {
        val byName = games.entries.groupBy { it.value.fileName.substringBeforeLast('.').lowercase() }
        val found = mutableMapOf<SaveKey, LocalSave>()
        for (folder in folders) {
            val consoles = consolesOf(folder.emulator)
            for (file in folder.files) {
                val (name, suffix) = splitSaveName(file.name) ?: continue
                val candidates = byName[name.lowercase()].orEmpty()
                    .filter { consoles == null || it.value.consoleId in consoles }
                // The same name on two consoles: we can't tell whose save it is.
                val rom = candidates.singleOrNull()?.key ?: continue
                val key = SaveKey(rom, folder.emulator, suffix)
                if (key.kind == folder.kind) found[key] = LocalSave(file.uri, file.name, file.modified)
            }
        }
        return found
    }

    /** RetroArch sorts saves by core. In any other folder we look for saves directly. */
    private fun folders(): List<SaveFolder> = store.saveFolders().flatMap { root ->
        val folders = root.children.filter { it.isFolder }
        val kinds = listOf("saves" to SaveKind.Save, "states" to SaveKind.State)
            .mapNotNull { (name, kind) -> folders.find { it.name.equals(name, ignoreCase = true) }?.let { it to kind } }
        if (kinds.isEmpty()) {
            return@flatMap listOf(SaveFolder(root.name.lowercase(), SaveKind.Save, root.children, { Uri.parse(root.uri) }))
        }
        kinds.flatMap { (parent, kind) ->
            val byCore = parent.children.filter { it.isFolder }
            val missing = retroArchCores.keys - byCore.map { it.name }.toSet()
            byCore.map { SaveFolder(retroArchLabel(it.name), kind, it.children, { Uri.parse(it.uri) }) } +
                missing.map { core ->
                    SaveFolder(retroArchLabel(core), kind, emptyList(), {
                        DocumentsContract.createDocument(resolver, Uri.parse(parent.uri), Document.MIME_TYPE_DIR, core)
                            ?: throw IOException("Can't create a folder for saves")
                    })
                }
        }
    }

    private fun known(): MutableMap<String, Synced> = synced ?: try {
        val json = JSONObject(stateFile.readText())
        json.keys().asSequence().associateWithTo(mutableMapOf()) {
            json.getJSONArray(it).let { pair -> Synced(pair.getString(0), pair.getString(1)) }
        }
    } catch (e: IOException) {
        mutableMapOf()
    } catch (e: JSONException) {
        // Without it, saves that differ are asked about, and nothing is lost.
        mutableMapOf()
    }.also { synced = it }

    private fun remember(key: SaveKey, state: Synced) {
        val known = known()
        known["$key"] = state
        val json = JSONObject()
        for ((name, value) in known) json.put(name, JSONArray(listOf(value.local, value.remote)))
        val temporary = File(context.filesDir, "saves.json.tmp")
        temporary.writeText(json.toString())
        temporary.renameTo(stateFile)
    }

    private companion object {
        const val ROMS_AT_ONCE = 50
    }
}

private fun retroArchLabel(core: String) = "retroarch-${core.lowercase()}"

private fun consolesOf(emulator: String): Set<String>? =
    retroArchCores.entries.find { retroArchLabel(it.key) == emulator }?.value
