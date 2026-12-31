package io.github.gerruhtz.thunderclap

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

private const val API = "https://www.steamgriddb.com/api/v2"
private const val NOT_FOUND = -1

/** SteamGridDB: wide hero images and covers made by its community. Needs the user's own free key. */
class SteamGridDb(private val key: String) : ArtSource {
    private val ids = ConcurrentHashMap<String, Int>()

    override val name = "SteamGridDB"

    override fun covers(consoleId: String) = true

    override fun open(game: Game, art: Art): InputStream? {
        val path = when (art) {
            Art.Box -> "grids/game/%d?dimensions=600x900"
            Art.Hero -> "heroes/game/%d?dimensions=1920x620,1600x650"
            Art.Screen -> return null
        }
        val id = ids.getOrPut(game.uri) { find(game.title) }
        if (id == NOT_FOUND) return null
        // The best rated comes first.
        val image = get(path.format(id) + "&types=static&nsfw=false&humor=false").optJSONObject(0)?.text("url")
        return image?.let { httpGet(it) }
    }

    /** Throws when the key doesn't work. */
    fun check() {
        get("search/autocomplete/tetris")
    }

    private fun find(title: String): Int {
        val bare = title.substringBefore(" (").substringBefore(" [")
        return get("search/autocomplete/${Uri.encode(bare)}").objects()
            .find { sameTitle(it.optString("name"), bare) }
            ?.optInt("id", NOT_FOUND) ?: NOT_FOUND
    }

    private fun get(path: String): JSONArray {
        val text = try {
            httpGet("$API/$path", key)?.use { it.readBytes().decodeToString() } ?: return JSONArray()
        } catch (e: HttpException) {
            throw IOException(
                when (e.status) {
                    401, 403 -> "the key is not accepted"
                    429 -> "too many requests, try again later"
                    else -> "it answered ${e.status}"
                },
                e,
            )
        }
        return parse { JSONObject(text).getJSONArray("data") }
    }
}

/** Whether two titles mean the same game. Strict, as a wrong image is worse than none. */
fun sameTitle(a: String, b: String): Boolean {
    fun key(title: String) = titleKey(title).removeSuffix("version")
    return key(a).isNotEmpty() && key(a) == key(b)
}
