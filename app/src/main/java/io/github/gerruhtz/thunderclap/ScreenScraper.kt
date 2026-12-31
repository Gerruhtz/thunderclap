package io.github.gerruhtz.thunderclap

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipInputStream

private const val API = "https://api.screenscraper.fr/api2"

/** Larger files take too long to read, so those are looked up by name only. */
private const val MAX_HASHED_BYTES = 64L * 1024 * 1024

private val systems = mapOf(
    "nes" to 3, "snes" to 4, "n64" to 14, "gc" to 13, "wii" to 16, "switch" to 225,
    "gb" to 9, "gbc" to 10, "gba" to 12, "nds" to 15, "n3ds" to 17,
    "megadrive" to 1, "mastersystem" to 2, "gamegear" to 21,
    "psx" to 57, "ps2" to 58, "psp" to 61,
)

private val types = mapOf(Art.Box to "box-2D", Art.Screen to "ss", Art.Hero to "fanart")

/** ScreenScraper, with the user's own account. It also wants to know which app is asking. */
class ScreenScraper(private val context: Context, private val user: String, private val password: String) : ArtSource {
    class Media(val type: String, val region: String, val url: String)

    private val found = mutableMapOf<String, List<Media>>()

    override val name = "ScreenScraper"

    override fun covers(consoleId: String) = consoleId in systems

    // One request at a time, because that is all a free account may do.
    @Synchronized
    override fun open(game: Game, art: Art): InputStream? {
        val media = found.getOrPut(game.uri) { lookUp(game) }
        return bestMedia(media.filter { it.type == types[art] }, game.fileName)?.let { httpGet(it.url) }
    }

    private fun lookUp(game: Game): List<Media> {
        val query = Uri.parse("$API/jeuInfos.php").buildUpon()
            .appendQueryParameter("devid", BuildConfig.SCREENSCRAPER_DEV_ID)
            .appendQueryParameter("devpassword", BuildConfig.SCREENSCRAPER_DEV_PASSWORD)
            .appendQueryParameter("softname", "thunderclap")
            .appendQueryParameter("output", "json")
            .appendQueryParameter("ssid", user)
            .appendQueryParameter("sspassword", password)
            .appendQueryParameter("systemeid", systems.getValue(game.consoleId).toString())
            .appendQueryParameter("romtype", "rom")
            .appendQueryParameter("romnom", game.fileName)
        val uri = Uri.parse(game.uri)
        val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
        if (size > 0) query.appendQueryParameter("romtaille", size.toString())
        if (size in 1..MAX_HASHED_BYTES) query.appendQueryParameter("crc", checksum(uri, game.fileName))
        val text = try {
            httpGet(query.build().toString())?.use { it.readBytes().decodeToString() } ?: return emptyList()
        } catch (e: HttpException) {
            throw IOException(explain(e), e)
        }
        return parse {
            JSONObject(text).getJSONObject("response").getJSONObject("jeu").getJSONArray("medias").objects()
                .map { Media(it.optString("type"), it.optString("region"), it.optString("url")) }
        }
    }

    /** Of the game itself, also when it is in a zip. */
    private fun checksum(uri: Uri, fileName: String): String {
        val crc = CRC32()
        context.contentResolver.openInputStream(uri)?.use { file ->
            val input = if (fileName.endsWith(".zip", ignoreCase = true)) {
                ZipInputStream(file).also { it.nextEntry }
            } else {
                file
            }
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                crc.update(buffer, 0, count)
            }
        }
        return "%08X".format(crc.value)
    }

    private fun explain(e: HttpException) = when {
        e.status == 403 && "veloppeur" in e.body -> "it doesn't accept Thunderclap yet (developer ID)"
        e.status == 403 -> "wrong username or password"
        e.status == 430 || e.status == 431 -> "today's limit is reached"
        else -> "it answered ${e.status}"
    }
}

/** The image for the game's own region if there is one, else the most widely used. */
fun bestMedia(media: List<ScreenScraper.Media>, fileName: String): ScreenScraper.Media? {
    val tags = titleTags(fileName)
    val own = listOfNotNull(
        "us".takeIf { "USA" in tags || "U" in tags },
        "eu".takeIf { "Europe" in tags || "E" in tags },
        "jp".takeIf { "Japan" in tags || "J" in tags },
    )
    val order = own + listOf("wor", "us", "eu", "ss", "jp", "")
    return media.minByOrNull { item -> order.indexOf(item.region).let { if (it < 0) order.size else it } }
}
