package io.github.gerruhtz.thunderclap

import java.text.Normalizer

private val tagPattern = Regex("""\(([^)]*)\)|\[[^\]]*]""")

/** The bare title without tags or release number. By hand, as regexes are slow on Android. */
fun titleKey(name: String): String = buildString {
    val numbered = name.length > 7 && name.startsWith(" - ", 4) && (0..3).all { name[it].isDigit() }
    var i = if (numbered) 7 else 0
    while (i < name.length) {
        val char = name[i]
        val end = when (char) {
            '(' -> name.indexOf(')', i)
            '[' -> name.indexOf(']', i)
            else -> -1
        }
        if (end > 0) i = end else if (char.isLetterOrDigit()) append(plain(char.lowercaseChar()))
        i++
    }
}

/** "é" and "e" count as the same letter. */
private fun plain(char: Char): Char =
    if (char.code < 128) char else Normalizer.normalize(char.toString(), Normalizer.Form.NFD)[0]

/** What is between round brackets, such as the region and version. */
fun titleTags(name: String): Set<String> =
    tagPattern.findAll(name).flatMap { it.groupValues[1].split(',') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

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
