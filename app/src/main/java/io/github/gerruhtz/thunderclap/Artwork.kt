package io.github.gerruhtz.thunderclap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

private const val MAX_HERO_BYTES = 500_000

enum class Art { Box, Screen, Hero }

/** Somewhere to get artwork. Calls come from several background threads at once. */
interface ArtSource {
    val name: String

    fun covers(consoleId: String): Boolean

    /** Null when it has no such image. Throws [IOException] when it can't be reached. */
    fun open(game: Game, art: Art): InputStream?
}

/** The images we have. An empty file means we looked and there is none. */
class Artwork(context: Context) {
    private val directory = File(context.filesDir, "art").apply { mkdirs() }

    fun find(game: Game, art: Art): File? = file(game, art).takeIf { it.length() > 0 }

    /** Games we have not looked up yet, or with [retry] all that lack something. */
    fun incomplete(games: List<Game>, sources: List<ArtSource>, retry: Boolean): List<Game> = games.filter { game ->
        sources.any { it.covers(game.consoleId) } &&
            Art.entries.any { art -> file(game, art).let { !it.exists() || (retry && it.length() == 0L) } }
    }

    /** Looks again for these games next time, for the images we didn't find. */
    fun forgetMissing(games: List<Game>) = games.forEach { game ->
        Art.entries.map { file(game, it) }.forEach { if (it.exists() && it.length() == 0L) it.delete() }
    }

    /**
     * Gets what is missing from the first of [sources] that has it, or with
     * [replace] also images we already have. Returns the sources that failed.
     */
    fun fetch(game: Game, sources: List<ArtSource>, replace: Boolean): Map<ArtSource, IOException> {
        val failed = mutableMapOf<ArtSource, IOException>()
        for (art in Art.entries) {
            val target = file(game, art)
            if (target.length() > 0 && !replace) continue
            val found = sources.any { source ->
                if (source in failed || !source.covers(game.consoleId)) return@any false
                try {
                    source.open(game, art)?.let { save(it, target, art) } ?: false
                } catch (e: IOException) {
                    failed[source] = e
                    false
                }
            }
            // Only remember that there is none if everyone had the chance to answer.
            if (!found && failed.isEmpty() && !target.exists()) target.createNewFile()
        }
        return failed
    }

    private fun save(input: InputStream, target: File, art: Art): Boolean {
        val temporary = File(target.path + ".tmp")
        input.use { source -> temporary.outputStream().use { source.copyTo(it) } }
        if (art == Art.Hero && temporary.length() > MAX_HERO_BYTES) shrink(temporary)
        return temporary.length() > 0 && temporary.renameTo(target)
    }

    /** Heroes can be several megabytes each, which adds up for a whole library. */
    private fun shrink(file: File) {
        val bitmap = BitmapFactory.decodeFile(file.path) ?: return
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }
        bitmap.recycle()
    }

    private fun file(game: Game, art: Art): File =
        File(directory, sha1(game.uri) + "-${art.name.lowercase()}.png")
}

/** A file name for something that isn't one. */
fun sha1(text: String): String =
    MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).toHex()

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
