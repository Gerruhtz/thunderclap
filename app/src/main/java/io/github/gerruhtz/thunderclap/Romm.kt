package io.github.gerruhtz.thunderclap

import android.net.Uri
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** A code the user enters on their RomM server to let us in, so we never see their password. */
class RommPairing(val server: String, val userCode: String, val deviceCode: String, val page: String, val interval: Int)

class RommLogin(val token: String, val access: Set<RommAccess>)

/** What we only ask for when the user wants it. [key] is how we store it. */
enum class RommAccess(val key: String, val scopes: List<String>) {
    /** A new file is only a game after a scan, which is a task. */
    Upload("upload", listOf("roms.write", "tasks.run")),
    Saves("saves", listOf("assets.read", "assets.write")),
}

/** Uploading to a slot adds a version, where RomM otherwise replaces the save. */
private const val SAVE_SLOT = "autosave"

private const val PAGE_SIZE = 500
private const val SEARCH_LIMIT = 200
private const val RESOURCES = "/assets/romm/resources/"

/** The user's own RomM server. */
class Romm(private val server: String, private val token: String) : ArtSource, InfoSource {
    private class Entry(val fileName: String, val images: Map<Art, String>, val info: GameInfo)

    private val library: Map<String, TitleIndex<Entry>> by lazy { load() }

    override val name = "RomM"

    override fun covers(consoleId: String) = true

    override fun open(game: Game, art: Art): InputStream? =
        library[game.consoleId]?.best(game.fileName)?.images?.get(art)?.let(::image)

    override suspend fun info(games: List<Game>): Map<Game, GameInfo> = games.mapNotNull { game ->
        library[game.consoleId]?.best(game.fileName)?.info?.let { game to it }
    }.toMap()

    /** Info about one game, without getting the whole library. */
    fun info(id: Int): GameInfo? = httpGet("$server/api/roms/$id", token)?.let { rommInfo(json(it)) }

    /** Artwork for one game we know the number of, without getting the whole library. */
    fun artFor(remote: RemoteGame): ArtSource = object : ArtSource {
        private val paths: Map<Art, String> by lazy {
            httpGet("$server/api/roms/${remote.id}", token)?.let { images(json(it)) }.orEmpty()
        }

        override val name = this@Romm.name

        override fun covers(consoleId: String) = true

        override fun open(game: Game, art: Art): InputStream? = paths[art]?.let(::image)
    }

    /** The consoles that have games. */
    fun platforms(): List<Platform> = allPlatforms().filter { it.count > 0 }

    /** The consoles we know, in our own order. */
    fun allPlatforms(): List<Platform> {
        val text = httpGet("$server/api/platforms", token)?.use { it.readBytes().decodeToString() }
            ?: throw IOException("No console list")
        return parse {
            JSONArray(text).objects().mapNotNull { json ->
                val console = console(json, "fs_slug", "slug") ?: return@mapNotNull null
                Platform(json.getInt("id"), console, json.optInt("rom_count"))
            }
        }.sortedBy { consoles.indexOf(it.console) }
    }

    fun games(platform: Platform): List<RemoteGame> {
        val found = roms("platform_ids=${platform.id}&with_provider_metadata=false")
            .filter(::isThere)
            .map { remoteGame(it, platform.console) }
            .associateBy { it.game.uri }
        return inOrder(found.values.map { it.game }).map { found.getValue(it.uri).copy(game = it) }
    }

    fun search(query: String): List<RemoteGame> {
        val url = "$server/api/roms?search_term=${Uri.encode(query)}&limit=$SEARCH_LIMIT&with_provider_metadata=false" +
            "&with_char_index=false&with_rom_id_index=false"
        val found = parse {
            json(httpGet(url, token) ?: throw IOException("No answer")).getJSONArray("items").objects()
                .filter(::isThere)
                .mapNotNull { json -> console(json, "platform_fs_slug", "platform_slug")?.let { remoteGame(json, it) } }
        }.associateBy { it.game.uri }
        return inOrder(found.values.map { it.game }).map { found.getValue(it.uri).copy(game = it) }
    }

    /** The number of every game RomM has, by [Game.fileKey]. */
    fun catalog(): Map<String, Int> = roms("with_provider_metadata=false").filter(::isThere).mapNotNull { json ->
        console(json, "platform_fs_slug", "platform_slug")?.let { remoteGame(json, it) }
    }.associate { it.key to it.id }

    fun find(platform: Platform, game: Game): Int? =
        games(platform).find { it.singleFile && it.game.fileKey == game.fileKey }?.id

    /** Whether game number [id] still is [game]. */
    fun has(id: Int, game: Game): Boolean {
        val json = httpGet("$server/api/roms/$id", token)?.let(::json) ?: return false
        val console = consoleById(game.consoleId) ?: return false
        return isThere(json) && remoteGame(json, console).key == game.fileKey
    }

    /** The number of the folder a game made of several files is in. */
    fun findSet(platform: Platform, name: String): Int? =
        games(platform).find { !it.singleFile && it.game.fileName.equals(name, ignoreCase = true) }?.id

    /** The files of a game itself, without manuals and other extras. */
    fun files(id: Int): List<RemoteFile> {
        val json = json(httpGet("$server/api/roms/$id", token) ?: throw IOException("RomM lost the game"))
        return parse {
            json.getJSONArray("files").objects()
                .filter { !it.optBoolean("missing_from_fs") && (it.text("category") ?: "game") == "game" }
                .map { RemoteFile(it.getInt("id"), it.getString("file_name"), it.getLong("file_size_bytes"), it.text("md5_hash")) }
        }
    }

    fun readFile(id: Int, file: RemoteFile): InputStream =
        httpGet(fileUrl(id, file), token) ?: throw IOException("RomM lost a file of the game")

    fun fileContent(id: Int, file: RemoteFile, have: Long, version: String?): Resumed =
        httpResume(fileUrl(id, file), token, have, version)

    private fun fileUrl(id: Int, file: RemoteFile) =
        "$server/api/roms/$id/content/${Uri.encode(file.name)}?file_ids=${file.id}"

    fun checksum(id: Int): String? = httpGet("$server/api/roms/$id", token)?.let(::json)?.text("md5_hash")

    fun read(id: Int, game: Game): InputStream =
        httpGet("$server/api/roms/$id/content/${Uri.encode(game.fileName)}", token) ?: throw IOException("RomM lost the game")

    /** Null when there is a file with this name already. With [into], it becomes one of that game's files. */
    fun startUpload(platform: Platform, name: String, size: Long, chunks: Int, into: Int? = null): String? {
        val headers = mapOf(
            "x-upload-platform" to "${platform.id}",
            // The real name goes in the body, as headers can't hold every letter.
            "x-upload-filename" to "game",
            "x-upload-total-size" to "$size",
            "x-upload-total-chunks" to "$chunks",
        )
        val answer = try {
            httpPost("$server/api/roms/upload/start", JSONObject().put("filename", name).put("rom_id", into).toString(), token, headers)
        } catch (e: HttpException) {
            if (e.status in listOf(400, 409) && ("already exists" in e.body || into != null && e.status == 409)) return null
            if (e.status == 400) ProbeLog.add("RomM refused the upload: ${e.body}")
            throw e
        }
        return parse { JSONObject(answer).getString("upload_id") }
    }

    fun sendChunk(upload: String, index: Int, bytes: ByteArray) =
        httpSend("PUT", "$server/api/roms/upload/$upload", token, bytes, mapOf("x-chunk-index" to "$index"))

    fun completeUpload(upload: String) =
        httpSend("POST", "$server/api/roms/upload/$upload/complete", token, ByteArray(0), emptyMap(), patient = true)

    fun cancelUpload(upload: String) =
        httpSend("POST", "$server/api/roms/upload/$upload/cancel", token, ByteArray(0), emptyMap())

    /** Looks for new files, unless RomM is already scanning. Null when it won't say which scan that is. */
    fun startScan(platform: Platform): String? {
        val body = JSONObject().put("type", "quick").put("platforms", JSONArray(listOf(platform.id)))
        return try {
            parse { JSONObject(httpPost("$server/api/tasks/scan", body.toString(), token)).getString("task_id") }
        } catch (e: HttpException) {
            if (e.status == 409) runningScan() else throw e
        }
    }

    private fun runningScan(): String? = array("$server/api/tasks/status")
        .find { it.text("task_type") == "scan" && it.text("status") !in over }?.text("task_id")

    /** How far a scan is, in percent, or null when it is over. */
    fun scanProgress(task: String): Int? {
        val json = httpGet("$server/api/tasks/$task", token)?.let(::json) ?: return null
        if (json.text("status") in over) return null
        val counts = json.optJSONObject("meta")?.optJSONObject("scan_stats") ?: return 0
        val total = counts.optInt("total_roms")
        return if (total > 0) (counts.optInt("scanned_roms") * 100 / total).coerceIn(0, 100) else 0
    }

    /** Every version of every save of these games that Thunderclap uploaded, and all states. */
    fun saves(roms: List<Int>): List<RemoteSave> {
        val query = roms.joinToString("&") { "rom_ids=$it" }
        val saves = array("$server/api/saves?slot=$SAVE_SLOT&$query").mapNotNull { json ->
            save(json) { "." + json.getString("file_extension").trimStart('.').lowercase() }
        }
        val states = array("$server/api/states?$query").mapNotNull { json ->
            save(json) { splitSaveName(json.getString("file_name"))?.second }
        }
        return saves + states
    }

    private fun save(json: JSONObject, suffix: () -> String?): RemoteSave? = parse {
        if (json.optBoolean("missing_from_fs")) return@parse null
        val key = SaveKey(json.getInt("rom_id"), json.text("emulator") ?: return@parse null, suffix() ?: return@parse null)
        val modified = json.getString("updated_at")
        RemoteSave(
            id = json.getInt("id"),
            key = key,
            version = json.text("content_hash") ?: "${json.getInt("id")}@$modified",
            size = json.getLong("file_size_bytes"),
            modified = time(modified),
        )
    }

    /** RomM's times are in UTC, whether they say so or not. */
    private fun time(text: String): Long = try {
        DateTimeFormatter.ISO_DATE_TIME.withZone(ZoneOffset.UTC).parse(text, Instant::from).toEpochMilli()
    } catch (e: DateTimeParseException) {
        throw IOException("Unexpected date from the server", e)
    }

    fun uploadSave(key: SaveKey, fileName: String, bytes: ByteArray): RemoteSave {
        val isSave = key.kind == SaveKind.Save
        val query = "rom_id=${key.rom}&emulator=${Uri.encode(key.emulator)}" + if (isSave) "&slot=$SAVE_SLOT" else ""
        val path = if (isSave) "saves" else "states"
        val name = if (isSave) fileName else remoteStateName(fileName, key)
        val answer = httpUpload("$server/api/$path?$query", token, if (isSave) "saveFile" else "stateFile", name, bytes)
        return parse { save(JSONObject(answer)) { key.suffix } } ?: throw IOException("RomM lost the save")
    }

    fun readSave(save: RemoteSave): ByteArray {
        val path = if (save.key.kind == SaveKind.Save) "saves" else "states"
        return httpGet("$server/api/$path/${save.id}/content", token)?.use { it.readBytes() }
            ?: throw IOException("RomM lost the save")
    }

    private fun array(url: String): List<JSONObject> = parse {
        JSONArray(httpGet(url, token)?.use { it.readBytes().decodeToString() } ?: throw IOException("No answer")).objects()
    }

    private fun isThere(json: JSONObject) = !json.optBoolean("missing_from_fs") && json.optBoolean("has_file_on_disk", true)

    private fun remoteGame(json: JSONObject, console: Console): RemoteGame {
        val id = json.getInt("id")
        val name = json.optString("fs_name")
        val size = json.optLong("fs_size_bytes")
        val singleFile = json.optBoolean("has_simple_single_file", !json.optBoolean("multi"))
        // A folder has no extension, but can have a dot in its name.
        val title = cleanTitle(if (singleFile) name else "$name.set")
        return RemoteGame(
            id = id,
            game = Game("$REMOTE$id", safeFileName(name), title, console.id, size = size),
            serverName = name,
            size = size,
            cover = ownPath(json.text("path_cover_large")),
            smallCover = ownPath(json.text("path_cover_small")),
            singleFile = singleFile,
        )
    }

    /** The game itself, from byte [have] on if possible. */
    fun content(remote: RemoteGame, have: Long, version: String?): Resumed =
        httpResume("$server/api/roms/${remote.id}/content/${Uri.encode(remote.serverName)}", token, have, version)

    fun image(path: String): InputStream? {
        val url = server + if (path.startsWith("/")) path else RESOURCES + path
        return httpGet(url.replace(" ", "%20"), token)
    }

    private fun load(): Map<String, TitleIndex<Entry>> {
        val entries = mutableMapOf<String, MutableList<Entry>>()
        for (rom in roms("with_provider_metadata=true")) {
            val console = console(rom, "platform_fs_slug", "platform_slug") ?: continue
            entries.getOrPut(console.id) { mutableListOf() } += Entry(rom.optString("fs_name_no_ext"), images(rom), rommInfo(rom))
        }
        ProbeLog.add("RomM has ${entries.values.sumOf { it.size }} games")
        return entries.mapValues { (_, list) -> TitleIndex(list) { it.fileName } }
    }

    /** Page by page, as a whole library with metadata can be tens of megabytes. */
    private fun roms(query: String): Sequence<JSONObject> = sequence {
        var offset = 0
        do {
            val url = "$server/api/roms?$query&limit=$PAGE_SIZE&offset=$offset&with_char_index=false&with_rom_id_index=false"
            val items = parse { json(httpGet(url, token) ?: throw IOException("No game list")).getJSONArray("items") }
            yieldAll(items.objects())
            offset += items.length()
        } while (items.length() == PAGE_SIZE)
    }

    private fun json(input: InputStream): JSONObject = parse { JSONObject(input.use { it.readBytes().decodeToString() }) }

    private fun console(json: JSONObject, vararg keys: String): Console? =
        keys.firstNotNullOfOrNull { consoleForFolder(json.optString(it)) }

    /** Some paths are links to other sites, which our token must never go to. */
    private fun ownPath(path: String?): String? = path?.takeUnless { "://" in it }

    private fun images(rom: JSONObject): Map<Art, String> {
        val scraped = rom.optJSONObject("ss_metadata")
        val screens = rom.optJSONArray("merged_screenshots") ?: JSONArray()
        return mapOf(
            Art.Box to (rom.text("path_cover_large") ?: scraped?.text("box2d_path")),
            Art.Screen to (0 until screens.length()).map { screens.optString(it) }.find { it.startsWith("/") },
            Art.Hero to scraped?.text("fanart_path"),
        ).mapNotNull { (art, path) -> ownPath(path)?.let { art to it } }.toMap()
    }

    companion object {
        /** What RomM says about a task that is no longer running. */
        private val over = listOf(null, "finished", "failed", "stopped", "canceled")
        private val READ = listOf("roms.read", "platforms.read")

        /** Starts pairing. The user approves it in their browser. Asks for [access] on top of reading. */
        fun pair(address: String, deviceId: String, access: Set<RommAccess>): RommPairing {
            val server = serverUrl(address)
            val answer = httpPost(
                "$server/api/auth/device/init",
                JSONObject()
                    .put("client_device_identifier", deviceId)
                    .put("name", "Thunderclap")
                    .put("client", "thunderclap")
                    .put("platform", "android")
                    .put("requested_scopes", JSONArray(READ + access.flatMap { it.scopes }))
                    .toString(),
            )
            return parse {
                val json = JSONObject(answer)
                RommPairing(
                    server = server,
                    userCode = json.getString("user_code"),
                    deviceCode = json.getString("device_code"),
                    // The page has no field for the code, so it must be in the address.
                    page = server + json.getString("verification_path_complete"),
                    interval = json.getInt("interval"),
                )
            }
        }

        /** The login once the user approved, or null while they have not answered. */
        fun login(pairing: RommPairing): RommLogin? = try {
            val body = JSONObject().put("device_code", pairing.deviceCode).toString()
            val answer = httpPost("${pairing.server}/api/auth/device/token", body)
            parse {
                val json = JSONObject(answer)
                val scopes = json.optJSONArray("scopes") ?: JSONArray()
                val allowed = List(scopes.length()) { scopes.getString(it) }
                RommLogin(json.getString("access_token"), RommAccess.entries.filter { allowed.containsAll(it.scopes) }.toSet())
            }
        } catch (e: HttpException) {
            val waiting = "authorization_pending" in e.body || "slow_down" in e.body || e.status == 429
            if (waiting) null else throw e
        }
    }
}

/** RomM keeps one state per file name, whichever emulator it is from, so the name has to tell them apart. */
fun remoteStateName(fileName: String, key: SaveKey): String = fileName.dropLast(key.suffix.length) + " [${key.emulator}]" + key.suffix

/** Accepts what people type, such as "romm.local:8080/". */
fun serverUrl(address: String): String {
    val trimmed = address.trim().trimEnd('/')
    return if ("://" in trimmed) trimmed else "http://$trimmed"
}

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }

/** Servers can answer anything, so treat nonsense like any other failed connection. */
fun <T> parse(block: () -> T): T = try {
    block()
} catch (e: JSONException) {
    throw IOException("Unexpected answer from the server", e)
}
