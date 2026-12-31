package io.github.gerruhtz.thunderclap

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

/** A code the user enters on their RomM server to let us in, so we never see their password. */
class RommPairing(val server: String, val userCode: String, val deviceCode: String, val page: String, val interval: Int)

private const val PAGE_SIZE = 500
private const val RESOURCES = "/assets/romm/resources/"

/** The user's own RomM server. */
class Romm(private val server: String, private val token: String) : ArtSource {
    private class Entry(val fileName: String, val images: Map<Art, String>)

    private val library: Map<String, TitleIndex<Entry>> by lazy { load() }

    override val name = "RomM"

    override fun covers(consoleId: String) = true

    override fun open(game: Game, art: Art): InputStream? {
        val path = library[game.consoleId]?.best(game.fileName)?.images?.get(art) ?: return null
        val url = server + if (path.startsWith("/")) path else RESOURCES + path
        return httpGet(url.replace(" ", "%20"), token)
    }

    private fun load(): Map<String, TitleIndex<Entry>> {
        val entries = mutableMapOf<String, MutableList<Entry>>()
        var offset = 0
        do {
            val url = "$server/api/roms?limit=$PAGE_SIZE&offset=$offset&with_provider_metadata=true"
            val text = httpGet(url, token)?.use { it.readBytes().decodeToString() } ?: throw IOException("No game list")
            val items = parse { JSONObject(text).getJSONArray("items") }
            for (rom in items.objects()) {
                val console = consoleForFolder(rom.optString("platform_fs_slug"))
                    ?: consoleForFolder(rom.optString("platform_slug")) ?: continue
                entries.getOrPut(console.id) { mutableListOf() } += Entry(rom.optString("fs_name_no_ext"), images(rom))
            }
            offset += items.length()
        } while (items.length() == PAGE_SIZE)
        ProbeLog.add("RomM has $offset games")
        return entries.mapValues { (_, list) -> TitleIndex(list) { it.fileName } }
    }

    private fun images(rom: JSONObject): Map<Art, String> {
        val scraped = rom.optJSONObject("ss_metadata")
        val screens = rom.optJSONArray("merged_screenshots") ?: JSONArray()
        return mapOf(
            Art.Box to (rom.text("path_cover_large") ?: scraped?.text("box2d_path")),
            // Some are links to other sites, which our token must never go to.
            Art.Screen to (0 until screens.length()).map { screens.optString(it) }.find { it.startsWith("/") },
            Art.Hero to scraped?.text("fanart_path"),
        ).mapNotNull { (art, path) -> path?.takeUnless { "://" in it }?.let { art to it } }.toMap()
    }

    companion object {
        /** Starts pairing. The user approves it in their browser. */
        fun pair(address: String, deviceId: String): RommPairing {
            val server = serverUrl(address)
            val answer = httpPost(
                "$server/api/auth/device/init",
                JSONObject()
                    .put("client_device_identifier", deviceId)
                    .put("name", "Thunderclap")
                    .put("client", "thunderclap")
                    .put("platform", "android")
                    .put("requested_scopes", JSONArray(listOf("roms.read", "platforms.read")))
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

        /** The token once the user approved, or null while they have not answered. */
        fun token(pairing: RommPairing): String? = try {
            val body = JSONObject().put("device_code", pairing.deviceCode).toString()
            val answer = httpPost("${pairing.server}/api/auth/device/token", body)
            parse { JSONObject(answer).getString("access_token") }
        } catch (e: HttpException) {
            val waiting = "authorization_pending" in e.body || "slow_down" in e.body || e.status == 429
            if (waiting) null else throw e
        }
    }
}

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
