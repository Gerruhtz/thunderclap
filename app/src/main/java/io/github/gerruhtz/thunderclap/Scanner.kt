package io.github.gerruhtz.thunderclap

/** A file or folder from any source, so scanning can be tested without Android. */
class Node(
    val name: String,
    val uri: String,
    val isFolder: Boolean,
    val size: Long = 0,
    val modified: Long = 0,
    private val list: () -> List<Node> = { emptyList() },
) {
    val children: List<Node> by lazy(list)
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    val baseName: String get() = name.substringBeforeLast('.')
}

/** [related] holds the other files of a multi-file game, such as disc tracks. */
data class Game(
    val uri: String,
    val fileName: String,
    val title: String,
    val consoleId: String,
    val related: List<String> = emptyList(),
    val size: Long = 0,
    /** Of the [related] files together. */
    val relatedSize: Long = 0,
) {
    /** The same on this device and on RomM, if it is the same file or set of files. */
    val fileKey: String
        get() = if (related.isEmpty()) {
            "$consoleId/${sameName(fileName)}/$size"
        } else {
            setKey(consoleId, fileName.substringBeforeLast('.'), totalSize)
        }

    val totalSize: Long get() = size + relatedSize

    /** Whether it is on the RomM server rather than on this device. */
    val isRemote: Boolean get() = uri.startsWith(REMOTE)
}

/** The [Game.fileKey] of a game made of several files, which is a folder on RomM. */
fun setKey(consoleId: String, name: String, size: Long): String = "$consoleId/${sameName(name)}/set/$size"

/** Tools that copy games replace different characters, so "Zelda, The" can also be "Zelda_ The". */
private fun sameName(name: String): String =
    name.lowercase().map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")

const val REMOTE = "romm:"

private const val MAX_DEPTH = 4
val sheets = setOf("cue", "gdi", "m3u")
private val tracks = setOf("bin", "img", "raw")
/** The tracks of a GDI disc are not named after it. */
private val gdiTrack = Regex("""track\d+\.(bin|raw|iso|wav)""", RegexOption.IGNORE_CASE)
/** Firmware that arcade emulators want next to the games. */
private val firmware = setOf("neogeo.zip", "neogeo.7z", "pgm.zip", "qsound.zip", "qsound_hle.zip", "skns.zip", "decocass.zip", "isgsm.zip", "nmk004.zip")
private val skippedFolders = setOf("savedata", "ppsspp_state", "cheats", "textures", "system")

fun scan(roots: List<Node>): List<Game> = scan(roots, emptyList()).games

/** [unreadable] has the folders that couldn't be read. */
class Scan(val games: List<Game>, val unreadable: List<Node>)

/**
 * A folder that can't be read, such as one on a memory card that is not there, keeps
 * the games it had according to [known].
 */
fun scan(roots: List<Node>, known: List<Game>): Scan {
    val unreadable = mutableListOf<Node>()
    val games = roots.flatMap { root ->
        try {
            scanFolder(root, consoleForFolder(root.name), 0)
        } catch (e: UnreadableFolder) {
            unreadable += root
            known.filter { it.uri.startsWith(root.uri) }
        }
    }
    return Scan(inOrder(games.distinctBy { it.uri }), unreadable)
}

class UnreadableFolder(cause: Throwable? = null) : Exception(cause)

/** By title, with games of the same name told apart. */
fun inOrder(games: List<Game>): List<Game> = tellApart(games).sortedBy { it.title.lowercase() }

/** Adds the region and version to games that would otherwise look the same. */
private fun tellApart(games: List<Game>): List<Game> {
    val copies = games.groupingBy { it.consoleId to it.title }.eachCount()
    return games.map { game ->
        if (copies.getValue(game.consoleId to game.title) == 1) return@map game
        val details = tags.findAll(game.fileName).joinToString(" ") { it.value.trim() }
        game.copy(title = "${game.title} $details".trim())
    }
}

/** With no known [console], subfolder names and then file extensions decide. */
private fun scanFolder(folder: Node, console: Console?, depth: Int): List<Game> {
    val (folders, files) = folder.children.partition { it.isFolder }
    val sheetNames = files.filter { it.extension in sheets }.map { it.baseName }

    val games = files.mapNotNull { file ->
        if (file.name.startsWith(".")) return@mapNotNull null
        if (console?.id in arcadeConsoles && file.name.lowercase() in firmware) return@mapNotNull null
        val owner = when {
            console == null -> consoleForExtension(file.extension)
            file.extension in console.extensions -> console
            else -> null
        } ?: return@mapNotNull null
        // Only hide tracks that belong to a sheet: a lone .bin can be a whole game.
        if (file.extension in tracks && sheetNames.any { file.name.startsWith(it) }) return@mapNotNull null
        val related = if (file.extension in sheets) {
            files.filter {
                it !== file && (it.name.startsWith(file.baseName) || file.extension == "gdi" && sheetNames.size == 1 && gdiTrack.matches(it.name))
            }
        } else {
            emptyList()
        }
        Game(file.uri, file.name, cleanTitle(file.name), owner.id, related.map { it.uri }, file.size, related.sumOf { it.size })
    }
    if (depth >= MAX_DEPTH) return games
    return games + folders
        .filter { !it.name.startsWith(".") && it.name.lowercase() !in skippedFolders }
        .flatMap { scanFolder(it, console ?: consoleForFolder(it.name), depth + 1) }
}

private val tags = Regex("""\s*(\([^)]*\)|\[[^\]]*])""")
private val releaseNumber = Regex("""^\d{4} - """)
private val underscoreArticle = Regex("""_ (The|A|An)\b""")
/** What tools add to the name, which is not part of the title. */
private val toolWords = Regex("""\s+(decrypted|encrypted|trimmed)$""", RegexOption.IGNORE_CASE)
private val trailingArticle = Regex("""^(.+?), (The|A|An)( - .*)?$""")

/** "Legend of Zelda, The - Oracle of Ages (USA).zip" becomes "The Legend of Zelda: Oracle of Ages". */
fun cleanTitle(fileName: String): String {
    val base = fileName.substringBeforeLast('.')
    val title = base
        .replace(tags, "")
        .replace(releaseNumber, "")
        .trim()
        .replace(toolWords, "")
        .replace(underscoreArticle, ", $1")
        .replace(trailingArticle, "$2 $1$3")
        .replaceFirst(" - ", ": ")
        .trim()
    return title.ifEmpty { base }
}
