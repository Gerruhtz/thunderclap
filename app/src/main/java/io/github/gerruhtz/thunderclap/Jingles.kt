package io.github.gerruhtz.thunderclap

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class Jingle(val title: String, val file: String, val consoleId: String?)

/**
 * Short tunes for games, from a repository made for the Cocoon launcher. They
 * are downloaded from there one by one, because they are not ours to pass on.
 */
class Jingles(context: Context) {
    private val directory = File(context.filesDir, "jingles").apply { mkdirs() }
    private var player: MediaPlayer? = null

    @Volatile
    private var index: TitleIndex<Jingle>? = null

    /** All jingles for a game, as far as we know without looking them up. */
    fun known(game: Game): List<Jingle> = index?.let { jinglesFor(game, it) }.orEmpty()

    /** The jingle to play, from storage unless we [mayDownload]. Slow. */
    fun file(game: Game, chosen: String?, mayDownload: Boolean): File? {
        val index = index ?: load(mayDownload)?.also { index = it } ?: return null
        val options = jinglesFor(game, index)
        val jingle = options.find { it.file == chosen } ?: options.firstOrNull() ?: return null
        val hash = MessageDigest.getInstance("SHA-1").digest(jingle.file.toByteArray())
        val target = File(directory, hash.joinToString("") { "%02x".format(it) })
        if (target.length() > 0) return target
        return target.takeIf { mayDownload && download(jingle.file, target) }
    }

    fun play(file: File) {
        stop()
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            setOnPreparedListener { it.start() }
            setOnErrorListener { _, what, extra ->
                ProbeLog.add("Can't play jingle: $what, $extra")
                true
            }
            setDataSource(file.path)
            prepareAsync()
        }
    }

    fun stop() {
        player?.release()
        player = null
    }

    @Synchronized
    private fun load(mayDownload: Boolean): TitleIndex<Jingle>? {
        val file = File(directory, "index.json")
        val old = System.currentTimeMillis() - file.lastModified() > TimeUnit.DAYS.toMillis(7)
        if (old && mayDownload) {
            try {
                download("index.json", file)
            } catch (e: IOException) {
                // An old list is still better than none.
                if (!file.exists()) throw e
            }
        }
        if (!file.exists()) return null
        val jingles = parse { read(JSONObject(file.readText())) }
        ProbeLog.add("There are ${jingles.size} jingles")
        return TitleIndex(jingles) { it.title }
    }

    /** Repositories have either one list or a list per console. */
    private fun read(json: JSONObject): List<Jingle> = json.keys().asSequence().toList().flatMap { group ->
        json.optJSONArray(group)?.objects().orEmpty().mapNotNull { entry ->
            val file = entry.text("file") ?: return@mapNotNull null
            val title = entry.text("game") ?: entry.text("name") ?: return@mapNotNull null
            val console = consoleForFolder(group) ?: file.split('/').firstNotNullOfOrNull { consoleForFolder(it) }
            Jingle(title, file, console?.id)
        }
    }

    private fun download(path: String, target: File): Boolean {
        val input = httpGet("$REPOSITORY/${Uri.encode(path, "/")}") ?: return false
        val temporary = File(target.path + ".tmp")
        input.use { source -> temporary.outputStream().use { source.copyTo(it) } }
        return temporary.renameTo(target)
    }

    private companion object {
        const val REPOSITORY = "https://raw.githubusercontent.com/Flapperultra02/Cocoon-Community-Jingles/HEAD"
    }
}

/** Jingles for the same game, with those from its own console first. */
fun jinglesFor(game: Game, index: TitleIndex<Jingle>): List<Jingle> =
    index.all(game.fileName).sortedBy { it.consoleId != game.consoleId }
