package io.github.gerruhtz.thunderclap

import android.net.Uri
import java.io.InputStream

/** Libretro's public thumbnail library, which needs no account. */
class Libretro : ArtSource {
    private val indexes = mutableMapOf<String, TitleIndex<String>>()

    override val name = "libretro"

    override fun covers(consoleId: String) = consoleById(consoleId)?.libretro != null

    override fun open(game: Game, art: Art): InputStream? {
        val system = consoleById(game.consoleId)?.libretro ?: return null
        val folder = when (art) {
            Art.Box -> "Named_Boxarts"
            Art.Screen -> "Named_Snaps"
            Art.Hero -> return null
        }
        val directory = "https://thumbnails.libretro.com/${Uri.encode(system)}/$folder/"
        val name = safeArtName(game.fileName.substringBeforeLast('.'))
        return httpGet("$directory${Uri.encode(name)}.png")
            ?: index(directory).best(game.fileName)?.let { httpGet("$directory${Uri.encode(it)}.png$LISTED") }
    }

    private fun index(directory: String) = synchronized(indexes) {
        indexes.getOrPut(directory) {
            val page = httpGet(directory)?.use { it.readBytes().decodeToString() }.orEmpty()
            TitleIndex(linkedImages(page).map { Uri.decode(it) }) { it }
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
