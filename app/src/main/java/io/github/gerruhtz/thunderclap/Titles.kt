package io.github.gerruhtz.thunderclap

import java.text.Normalizer

private val tagPattern = Regex("""\(([^)]*)\)|\[[^\]]*]""")

/** Words that differ between names of the same game, as in "Legend of Zelda, The". */
private val fillers = setOf("the", "a", "an", "and", "version", "decrypted", "encrypted", "trimmed")

private val numerals = mapOf(
    "ii" to "2", "iii" to "3", "iv" to "4", "v" to "5", "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9",
)

/**
 * What stays the same however a game's name is written: no tags, release
 * number, punctuation or fillers. By hand, as regexes are slow on Android.
 */
fun titleKey(name: String): String = buildString {
    val word = StringBuilder()
    fun endWord() {
        val text = word.toString()
        if (text !in fillers) append(numerals[text] ?: text)
        word.clear()
    }
    val numbered = name.length > 7 && name.startsWith(" - ", 4) && (0..3).all { name[it].isDigit() }
    var i = if (numbered) 7 else 0
    while (i < name.length) {
        val char = name[i]
        val end = when (char) {
            '(' -> name.indexOf(')', i)
            '[' -> name.indexOf(']', i)
            else -> -1
        }
        if (char.isLetterOrDigit()) word.append(plain(char.lowercaseChar())) else endWord()
        i = if (end > 0) end + 1 else i + 1
    }
    endWord()
}

/** "é" and "e" count as the same letter. */
private fun plain(char: Char): Char =
    if (char.code < 128) char else Normalizer.normalize(char.toString(), Normalizer.Form.NFD)[0]

/** Whether every word of [query] is somewhere in [title]. */
fun matches(title: String, query: String): Boolean {
    fun simple(text: String) = text.lowercase().map { if (it.isLetterOrDigit()) plain(it) else ' ' }.joinToString("")
    val name = simple(title)
    return simple(query).split(' ').all { it in name }
}

/** What is between round brackets, such as the region and version. */
fun titleTags(name: String): Set<String> =
    tagPattern.findAll(name).flatMap { it.groupValues[1].split(',') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

/** The first title with the next letter, or going back, the start of this letter or the one before. */
fun letterJump(titles: List<String>, from: Int, forward: Boolean): Int {
    fun letter(index: Int) = titles[index].firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#'
    if (from !in titles.indices) return 0
    if (forward) return (from + 1..titles.lastIndex).find { letter(it) != letter(from) } ?: titles.lastIndex
    var start = (from - 1).coerceAtLeast(0)
    while (start > 0 && letter(start - 1) == letter(start)) start--
    return start
}

/** Finds things by game title. There can be thousands of them, so they are sorted out only once. */
class TitleIndex<T : Any>(items: List<T>, private val name: (T) -> String) {
    private val byKey = items.groupBy { titleKey(name(it)) }

    fun all(fileName: String): List<T> {
        val wanted = titleKey(fileName.substringBeforeLast('.'))
        return if (wanted.isEmpty()) emptyList() else byKey[wanted].orEmpty()
    }

    /** The one for the same game with the most matching and fewest other tags. */
    fun best(fileName: String): T? {
        val tags = titleTags(fileName)
        return all(fileName).maxWithOrNull(
            compareBy({ (titleTags(name(it)) intersect tags).size }, { -(titleTags(name(it)) - tags).size }),
        )
    }
}
