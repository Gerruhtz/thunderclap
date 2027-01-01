package io.github.gerruhtz.thunderclap

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** What Thunderclap remembers: the scanned games and what the user chose. */
private const val FOLDER_KEY = "folder:"
private const val NO_GAMES = "none"

class LibraryStore(private val context: Context) {
    private val file = File(context.filesDir, "library.json")
    private val choices = context.getSharedPreferences("emulators", Context.MODE_PRIVATE)
    private val accounts = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)

    /** ROM folders we still have access to. Android keeps this list for us. */
    fun roots(): List<Uri> = context.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
        .map { it.uri } - saveUris()

    fun addRoot(uri: Uri) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(uri, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: SecurityException) {
            ProbeLog.add("ROM folder is read-only: ${e.message}")
            context.contentResolver.takePersistableUriPermission(uri, read)
        }
    }

    private fun saveUris(): Set<Uri> =
        choices.getStringSet("saveFolders", null).orEmpty().map(Uri::parse).toSet()

    /** Folders with saves that we still have access to. */
    fun saveFolders(): List<Node> {
        val held = context.contentResolver.persistedUriPermissions.filter { it.isWritePermission }.map { it.uri }.toSet()
        return saveUris().filter { it in held }.map(::rootNode)
    }

    /** False when we may not write there, or when it is a ROM folder already. */
    fun addSaveFolder(uri: Uri): Boolean {
        if (uri in roots()) return false
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (e: SecurityException) {
            ProbeLog.add("Save folder is read-only: ${e.message}")
            return false
        }
        choices.edit().putStringSet("saveFolders", (saveUris() + uri).map { it.toString() }.toSet()).apply()
        return true
    }

    fun removeSaveFolder(folder: Node) {
        val uri = saveUris().find { rootNode(it).uri == folder.uri } ?: return
        choices.edit().putStringSet("saveFolders", (saveUris() - uri).map { it.toString() }.toSet()).apply()
        context.contentResolver.releasePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }

    fun savesOn(): Boolean = choices.getBoolean("syncSaves", false)

    fun setSavesOn(on: Boolean) = choices.edit().putBoolean("syncSaves", on).apply()

    private fun writableUris(): List<Uri> = context.contentResolver.persistedUriPermissions
        .filter { it.isReadPermission && it.isWritePermission && DocumentsContract.isTreeUri(it.uri) }
        .map { it.uri } - saveUris()

    /** Early versions only asked to read ROM folders, so there may be none. */
    fun canSave(): Boolean = writableUris().isNotEmpty()

    fun writableRoots(): List<Node> = writableUris().map(::rootNode)

    /** What is in [folder] now. It must come from a ROM folder. */
    fun children(folder: Uri): List<Node> = list(folder, DocumentsContract.getDocumentId(folder))

    /** The server's version of the file we have a part of. */
    fun partVersion(uri: String): String? = choices.getString("part:$uri", null)

    fun setPartVersion(uri: String, version: String?) = choices.edit().putString("part:$uri", version).apply()

    fun load(): List<Game> {
        if (!file.exists()) return emptyList()
        return try {
            JSONArray(file.readText()).objects().map { json ->
                Game(
                    uri = json.getString("uri"),
                    fileName = json.getString("file"),
                    title = json.getString("title"),
                    consoleId = json.getString("console"),
                    related = json.getJSONArray("related").let { a -> List(a.length()) { a.getString(it) } },
                    size = json.optLong("size"),
                    relatedSize = json.optLong("relatedSize"),
                )
            }
        } catch (e: JSONException) {
            ProbeLog.add("Library unreadable, needs a rescan: ${e.message}")
            emptyList()
        }
    }

    /** Scans every ROM folder and saves the result. Slow, so keep it off the main thread. */
    fun rescan(known: List<Game>): Scan {
        val scan = scan(roots().map { rootNode(it, ::listOrFail) }, known, folderChoices())
        val games = scan.games
        if (games == known) return scan
        val json = JSONArray(
            games.map {
                JSONObject()
                    .put("uri", it.uri)
                    .put("file", it.fileName)
                    .put("title", it.title)
                    .put("console", it.consoleId)
                    .put("related", JSONArray(it.related))
                    .put("size", it.size)
                    .put("relatedSize", it.relatedSize)
            },
        )
        val temporary = File(context.filesDir, "library.json.tmp")
        temporary.writeText(json.toString())
        temporary.renameTo(file)
        return scan
    }

    /** What the user said about folders with unknown names, by address. */
    fun folderChoices(): Map<String, FolderChoice> = choices.all.mapNotNull { (key, value) ->
        if (!key.startsWith(FOLDER_KEY)) return@mapNotNull null
        val choice = if (value == NO_GAMES) FolderChoice.NoGames else consoleById(value.toString())?.let { FolderChoice.For(it) }
        choice?.let { key.removePrefix(FOLDER_KEY) to it }
    }.toMap()

    fun chooseForFolder(uri: String, choice: FolderChoice?) {
        val value = when (choice) {
            is FolderChoice.For -> choice.console.id
            FolderChoice.NoGames -> NO_GAMES
            null -> null
        }
        choices.edit().putString(FOLDER_KEY + uri, value).apply()
    }

    fun emulatorFor(game: Game): Emulator? {
        val installed = installedEmulators(context, game.consoleId)
        fun chosen(key: String) = choices.getString(key, null)?.let { id -> installed.find { it.id == id } }
        return chosen("game:${game.uri}") ?: chosen("console:${game.consoleId}") ?: installed.firstOrNull()
    }

    fun chooseForGame(game: Game, emulator: Emulator) =
        choices.edit().putString("game:${game.uri}", emulator.id).apply()

    /** Also clears this game's own choice, so the new one visibly applies to it. */
    fun chooseForConsole(game: Game, emulator: Emulator) =
        choices.edit()
            .putString("console:${game.consoleId}", emulator.id)
            .remove("game:${game.uri}")
            .apply()

    /** The addresses of the games that were played, latest first. */
    fun recent(): List<String> = lines("recent") ?: listOfNotNull(choices.getString("lastPlayed", null))

    fun setRecent(games: List<String>) = choices.edit().putString("recent", games.joinToString("\n")).apply()

    fun favorites(): Set<String> = lines("favorites").orEmpty().toSet()

    fun setFavorites(games: Set<String>) = choices.edit().putString("favorites", games.joinToString("\n")).apply()

    private fun lines(key: String): List<String>? = choices.getString(key, null)?.split('\n')?.filter { it.isNotEmpty() }

    fun layout(): Layout =
        Layout.entries.find { it.name == choices.getString("layout", null) } ?: Layout.BrowseOnTop

    fun setLayout(layout: Layout) = choices.edit().putString("layout", layout.name).apply()

    fun theme(): Theme = Theme.entries.find { it.name == choices.getString("theme", null) } ?: Theme.Dark

    fun setTheme(theme: Theme) = choices.edit().putString("theme", theme.name).apply()

    fun hadBottomScreen(): Boolean = choices.getBoolean("bottomScreen", false)

    fun setHadBottomScreen(had: Boolean) = choices.edit().putBoolean("bottomScreen", had).apply()

    fun jinglesOn(): Boolean = choices.getBoolean("jingles", false)

    fun setJinglesOn(on: Boolean) = choices.edit().putBoolean("jingles", on).apply()

    fun jingle(game: Game): String? = choices.getString("jingle:${game.uri}", null)

    fun setJingle(game: Game, file: String) = choices.edit().putString("jingle:${game.uri}", file).apply()

    /** The two parts of a login: server and token, or just a key. */
    fun login(account: Account): Pair<String, String>? {
        val first = accounts.getString("${account.name}.1", null) ?: return null
        return first to accounts.getString("${account.name}.2", null).orEmpty()
    }

    fun setLogin(account: Account, login: Pair<String, String>?) = accounts.edit()
        .putString("${account.name}.1", login?.first)
        .putString("${account.name}.2", login?.second)
        .apply()

    /** What RomM's owner lets us do, besides looking and downloading. */
    fun rommAccess(): Set<RommAccess> = RommAccess.entries.filter { accounts.getBoolean(it.key, false) }.toSet()

    fun setRommAccess(access: Set<RommAccess>) = accounts.edit().run {
        RommAccess.entries.forEach { putBoolean(it.key, it in access) }
        apply()
    }

    /** Lets a RomM server recognize this installation. */
    fun deviceId(): String = accounts.getString("device", null)
        ?: UUID.randomUUID().toString().also { accounts.edit().putString("device", it).apply() }

    /** Apps in the bottom screen's dock, in the order they were added. */
    fun dock(): List<String> = lines("dock").orEmpty()

    fun setDock(components: List<String>) = choices.edit().putString("dock", components.joinToString("\n")).apply()

    private fun rootNode(tree: Uri): Node = rootNode(tree, ::list)

    private fun rootNode(tree: Uri, list: (Uri, String) -> List<Node>): Node {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
        return Node(id.substringAfterLast('/').substringAfterLast(':'), uri, true) { list(tree, id) }
    }

    private fun list(tree: Uri, folderId: String): List<Node> = query(tree, folderId, ::list).orEmpty()

    /** Like [list], but a folder that is gone, or whose memory card is, doesn't count as empty. */
    private fun listOrFail(tree: Uri, folderId: String): List<Node> = try {
        query(tree, folderId, ::listOrFail) ?: throw UnreadableFolder()
    } catch (e: SecurityException) {
        throw UnreadableFolder(e)
    } catch (e: IllegalArgumentException) {
        throw UnreadableFolder(e)
    }

    /** Null when the folder can't be read. [list] is for the folders in it. */
    private fun query(tree: Uri, folderId: String, list: (Uri, String) -> List<Node>): List<Node>? {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
        return context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            val nodes = mutableListOf<Node>()
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                nodes += Node(
                    name = cursor.getString(1),
                    uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                    isFolder = cursor.getString(2) == Document.MIME_TYPE_DIR,
                    size = cursor.getLong(3),
                    modified = cursor.getLong(4),
                ) { list(tree, id) }
            }
            nodes
        }
    }
}
