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

/** Folders that have files like games, which are not. */
private val notForGames = setOf("bios", "firmware", "saves", "states", "android")

/** What the user said about a folder whose name we don't know. */
sealed interface FolderChoice {
    data class For(val console: Console) : FolderChoice
    data object NoGames : FolderChoice
}

/** A folder whose name says nothing, with [files] that could be for several consoles. */
data class UnknownFolder(val uri: String, val name: String, val files: Int, val extensions: Set<String>, val choice: FolderChoice? = null) {
    /** The consoles that use files like these. */
    val candidates: List<Console> get() = consoles.filter { console -> extensions.any { it in console.extensions } }
}

fun scan(roots: List<Node>, choices: Map<String, FolderChoice> = emptyMap()): List<Game> = scan(roots, emptyList(), choices).games

/** [unreadable] has the folders that couldn't be read. */
class Scan(val games: List<Game>, val unreadable: List<Node>, val unknown: List<UnknownFolder>)

/**
 * A folder that can't be read, such as one on a memory card that is not there, keeps
 * the games it had according to [known]. [choices] are by the address of the folder.
 */
fun scan(roots: List<Node>, known: List<Game>, choices: Map<String, FolderChoice>): Scan {
    val unreadable = mutableListOf<Node>()
    val unknown = mutableListOf<UnknownFolder>()
    val games = roots.flatMap { root ->
        try {
            val found = scanFolder(root, consoleForFolder(root.name), false, choices, 0)
            unknown += found.unknown
            found.games
        } catch (e: UnreadableFolder) {
            unreadable += root
            known.filter { it.uri.startsWith(root.uri) }
        }
    }
    return Scan(inOrder(games.distinctBy { it.uri }), unreadable, unknown.distinctBy { it.uri })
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

private class Found(val games: List<Game>, val unknown: List<UnknownFolder>)

/**
 * With no known [named] console, subfolder names and then file extensions decide.
 * When it is [chosen] by the user for a folder above this one, names still go first.
 */
private fun scanFolder(folder: Node, named: Console?, chosen: Boolean, choices: Map<String, FolderChoice>, depth: Int): Found {
    val choice = choices[folder.uri].takeIf { named == null || chosen }
    val console = (choice as? FolderChoice.For)?.console ?: named
    val isChosen = chosen || choice is FolderChoice.For
    val (folders, files) = folder.children.partition { it.isFolder }
    val sheetNames = files.filter { it.extension in sheets }.map { it.baseName }
    val unclear = mutableListOf<Node>()

    val games = files.mapNotNull { file ->
        if (file.name.startsWith(".")) return@mapNotNull null
        if ((console == null || console.id in arcadeConsoles) && file.name.lowercase() in firmware) return@mapNotNull null
        // Only hide tracks that belong to a sheet: a lone .bin can be a whole game.
        if (file.extension in tracks && sheetNames.any { file.name.startsWith(it) }) return@mapNotNull null
        val owner = when {
            console != null && file.extension in console.extensions -> console
            console == null || isChosen -> consoleForExtension(file.extension)
            else -> null
        }
        if (owner == null) {
            if (console == null && consoles.any { file.extension in it.extensions }) unclear += file
            return@mapNotNull null
        }
        val related = if (file.extension in sheets) {
            files.filter {
                it !== file && (it.name.startsWith(file.baseName) || file.extension == "gdi" && sheetNames.size == 1 && gdiTrack.matches(it.name))
            }
        } else {
            emptyList()
        }
        Game(file.uri, file.name, cleanTitle(file.name), owner.id, related.map { it.uri }, file.size, related.sumOf { it.size })
    }
    val inside = if (depth >= MAX_DEPTH) {
        emptyList()
    } else {
        folders.filter { !it.name.startsWith(".") && it.name.lowercase() !in skippedFolders }.map { child ->
            val inherited = console?.takeUnless { isChosen && child.name.lowercase() in notForGames }
            val byName = if (console == null || isChosen) consoleForFolder(child.name) else null
            scanFolder(child, byName ?: inherited, isChosen && byName == null && inherited != null, choices, depth + 1)
        }
    }
    val unknown = when {
        folder.name.lowercase() in notForGames -> emptyList()
        choice is FolderChoice.For -> {
            val all = games + inside.flatMap { it.games }
            val extensions = files.map { it.extension } + all.map { it.fileName.substringAfterLast('.', "").lowercase() }
            listOf(UnknownFolder(folder.uri, folder.name, all.size, extensions.toSet(), choice)) + inside.flatMap { it.unknown }
        }
        else -> unknownFolders(folder, unclear, inside.flatMap { it.unknown }, choice)
    }
    return Found(games + inside.flatMap { it.games }, unknown)
}

/** Takes folders with one game each together as the folder they are in, as discs often have their own. */
private fun unknownFolders(folder: Node, unclear: List<Node>, inside: List<UnknownFolder>, choice: FolderChoice?): List<UnknownFolder> {
    val (single, others) = inside.partition { it.files == 1 && it.choice == null }
    if (unclear.isEmpty() && single.size < 2 && choice == null) return inside
    val extensions = unclear.map { it.extension }.toSet() + single.flatMap { it.extensions }
    return others + UnknownFolder(folder.uri, folder.name, unclear.size + single.size, extensions, choice)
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
