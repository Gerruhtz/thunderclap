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
    private val indexes = mutableMapOf<String, ArtIndex>()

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
                index(system, art).best(game.fileName)?.let { download(system, art, it, target, LISTED) } == true
            if (!found) target.writeBytes(ByteArray(0))
        }
    }

    private fun file(game: Game, art: Art): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(game.uri.toByteArray())
        return File(directory, hash.joinToString("") { "%02x".format(it) } + "-${art.name.lowercase()}.png")
    }

    private fun index(system: String, art: Art): ArtIndex = synchronized(indexes) {
        indexes.getOrPut("$system/${art.folder}") {
            val page = open("${Uri.encode(system)}/${art.folder}/")?.use { it.readBytes().decodeToString() }.orEmpty()
            ArtIndex(linkedImages(page).map { Uri.decode(it) })
        }
    }

    private fun download(system: String, art: Art, name: String, target: File, query: String = ""): Boolean {
        val input = open("${Uri.encode(system)}/${art.folder}/${Uri.encode(name)}.png$query") ?: return false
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
}

/**
 * The server can remember for weeks that an image was missing, even once it is
 * there. For images it lists itself, asking slightly differently avoids that.
 */
private const val LISTED = "?listed"

/** The images a directory page links to. Not a regex: Android copies the whole page for every match. */
fun linkedImages(page: String): List<String> = page.splitToSequence("href=\"").drop(1)
    .map { it.substringBefore('"') }
    .filter { it.endsWith(".png") }
    .map { it.removeSuffix(".png").replace("&amp;", "&") }
    .toList()

/** Libretro replaces characters that some file systems don't allow. */
fun safeArtName(name: String): String = name.replace(Regex("""[&*/:`<>?\\|"]"""), "_")

/** Finds artwork by game title. Systems have thousands of names, so they are sorted out only once. */
class ArtIndex(names: List<String>) {
    private val byKey = names.groupBy { artKey(it) }

    /** The name for the same game, preferring the one with the most matching and fewest other tags. */
    fun best(fileName: String): String? {
        val wanted = artKey(fileName.substringBeforeLast('.'))
        if (wanted.isEmpty()) return null
        val tags = artTags(fileName)
        return byKey[wanted]
            ?.maxWithOrNull(compareBy({ (artTags(it) intersect tags).size }, { -(artTags(it) - tags).size }))
    }
}

private val tagPattern = Regex("""\(([^)]*)\)|\[[^\]]*]""")

/** The bare title without tags or release number. By hand, as regexes are slow on Android. */
private fun artKey(name: String): String = buildString {
    val numbered = name.length > 7 && name.startsWith(" - ", 4) && (0..3).all { name[it].isDigit() }
    var i = if (numbered) 7 else 0
    while (i < name.length) {
        val char = name[i]
        val end = when (char) {
            '(' -> name.indexOf(')', i)
            '[' -> name.indexOf(']', i)
            else -> -1
        }
        if (end > 0) i = end else if (char.isLetterOrDigit()) append(char.lowercaseChar())
        i++
    }
}

private fun artTags(name: String): Set<String> =
    tagPattern.findAll(name).flatMap { it.groupValues[1].split(',') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()
