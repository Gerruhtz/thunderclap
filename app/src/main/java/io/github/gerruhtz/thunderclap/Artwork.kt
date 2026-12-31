package io.github.gerruhtz.thunderclap

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class Art(val folder: String) {
    Box("Named_Boxarts"),
    Screen("Named_Snaps"),
}

/**
 * Artwork from libretro's public thumbnail library, which needs no account.
 * An empty file means we looked and there is none.
 */
class Artwork(context: Context) {
    private val directory = File(context.filesDir, "art").apply { mkdirs() }
    private val indexes = mutableMapOf<String, List<String>>()

    fun find(game: Game, art: Art): File? = file(game, art).takeIf { it.length() > 0 }

    /** Games we have not looked up yet, or with [retry] all that lack something. */
    fun incomplete(games: List<Game>, retry: Boolean): List<Game> = games.filter { game ->
        consoleById(game.consoleId)?.libretro != null &&
            Art.entries.any { art -> file(game, art).let { !it.exists() || (retry && it.length() == 0L) } }
    }

    /** Downloads what is missing. Throws [IOException] when the server can't be reached. */
    fun fetch(game: Game) {
        val system = consoleById(game.consoleId)?.libretro ?: return
        for (art in Art.entries) {
            val target = file(game, art)
            if (target.length() > 0) continue
            val name = safeArtName(game.fileName.substringBeforeLast('.'))
            val found = download(system, art, name, target) ||
                bestArtName(game.fileName, index(system, art))?.let { download(system, art, it, target) } == true
            if (!found) target.writeBytes(ByteArray(0))
        }
    }

    private fun file(game: Game, art: Art): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(game.uri.toByteArray())
        return File(directory, hash.joinToString("") { "%02x".format(it) } + "-${art.name.lowercase()}.png")
    }

    private fun index(system: String, art: Art): List<String> = synchronized(indexes) {
        indexes.getOrPut("$system/${art.folder}") {
            val page = open("${encode(system)}/${art.folder}/")?.use { it.readBytes().decodeToString() }.orEmpty()
            links.findAll(page).map { Uri.decode(it.groupValues[1].replace("&amp;", "&")) }.toList()
        }
    }

    private fun download(system: String, art: Art, name: String, target: File): Boolean {
        val input = open("${encode(system)}/${art.folder}/${encode(name)}.png") ?: return false
        val temporary = File(target.path + ".tmp")
        input.use { source -> temporary.outputStream().use { source.copyTo(it) } }
        return temporary.renameTo(target)
    }

    /** Null when the server says there is no such file. */
    private fun open(path: String) = (URL("https://thumbnails.libretro.com/$path").openConnection() as HttpURLConnection).run {
        connectTimeout = 10_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "Thunderclap")
        when (responseCode) {
            HttpURLConnection.HTTP_OK -> inputStream
            HttpURLConnection.HTTP_NOT_FOUND -> {
                disconnect()
                null
            }
            else -> throw IOException("Artwork server answered $responseCode")
        }
    }

    /** The server can't find some names with plain brackets, which Android leaves alone. */
    private fun encode(part: String) = Uri.encode(part).replace("(", "%28").replace(")", "%29")

    private companion object {
        val links = Regex("""href="([^"]+)\.png"""")
    }
}

/** Libretro replaces characters that some file systems don't allow. */
fun safeArtName(name: String): String = name.replace(Regex("""[&*/:`<>?\\|"]"""), "_")

/** The name for the same game, preferring the one with the most matching and fewest other tags. */
fun bestArtName(fileName: String, names: List<String>): String? {
    val wanted = artKey(fileName.substringBeforeLast('.'))
    if (wanted.isEmpty()) return null
    val tags = artTags(fileName)
    return names.filter { artKey(it) == wanted }
        .maxWithOrNull(compareBy({ (artTags(it) intersect tags).size }, { -(artTags(it) - tags).size }))
}

private val tagPattern = Regex("""\(([^)]*)\)|\[[^\]]*]""")

private fun artKey(name: String): String = name
    .replace(tagPattern, "")
    .replace(Regex("""^\d{4} - """), "")
    .lowercase()
    .filter { it.isLetterOrDigit() }

private fun artTags(name: String): Set<String> =
    tagPattern.findAll(name).flatMap { it.groupValues[1].split(',') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()
