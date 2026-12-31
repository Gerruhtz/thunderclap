package io.github.gerruhtz.thunderclap

import android.net.Uri
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.IOException

/**
 * Descriptions from Wikipedia, and facts from Wikidata. Needs no account, but is
 * sent the names of games. It refuses those who ask too often, so games are looked
 * up several at once and with pauses.
 */
class Wikipedia : InfoSource {
    override val name = "Wikipedia"

    private class Article(val title: String, val item: String?)

    override suspend fun info(games: List<Game>): Map<Game, GameInfo> {
        val named = games.filter { it.consoleId !in arcadeConsoles || ' ' in it.title }
        val names = named.associateWith { namesFor(it.title) }
        val known = articles(names.values.flatten())
        val matches = names.mapValuesTo(mutableMapOf()) { (_, tries) -> tries.firstNotNullOfOrNull { known[it] } }
        val searched = named.filter { matches[it] == null }.associateWith { search(it.title) }
        val found = articles(searched.values.filterNotNull())
        searched.forEach { (game, title) -> matches[game] = title?.let { found[it] } }

        val articles = matches.values.filterNotNull().distinctBy { it.title }
        val summaries = summaries(articles.map { it.title })
        val facts = facts(articles.mapNotNull { it.item })
        return matches.mapNotNull { (game, article) ->
            val summary = summaries[article?.title] ?: return@mapNotNull null
            game to (facts[article?.item] ?: GameInfo(null, null, emptyList(), null, null, name)).copy(summary = summary)
        }.toMap()
    }

    /** Those of [names] that are articles about a game. Redirects count, as "Pokémon Black Version" is in one with White. */
    private suspend fun articles(names: List<String>): Map<String, Article> = names.distinct().chunked(MOST_NAMES).flatMap { some ->
        val answer = get("$WIKIPEDIA&action=query&prop=pageprops&redirects=1&titles=${list(some)}").optJSONObject("query") ?: JSONObject()
        fun renamed(key: String) = answer.optJSONArray(key)?.objects().orEmpty().associate { it.optString("from") to it.optString("to") }
        val written = renamed("normalized")
        val redirects = renamed("redirects")
        val pages = answer.optJSONArray("pages")?.objects().orEmpty().associateBy { it.optString("title") }
        some.mapNotNull { name ->
            val title = (written[name] ?: name).let { redirects[it] ?: it }
            val facts = pages[title]?.optJSONObject("pageprops") ?: return@mapNotNull null
            if (!describesGame(facts.text("wikibase-shortdesc").orEmpty())) return@mapNotNull null
            name to Article(title, facts.text("wikibase_item"))
        }
    }.toMap()

    /** The title of the article for a game that is written in another way. */
    private suspend fun search(title: String): String? {
        val answer = get("$WIKIPEDIA&action=query&list=search&srlimit=5&srprop=&srsearch=${Uri.encode("${bare(title)} video game")}")
        return parse { answer.getJSONObject("query").getJSONArray("search").objects() }
            .map { it.optString("title") }
            .find { sameTitle(it.substringBefore(" ("), bare(title)) }
    }

    private suspend fun summaries(titles: List<String>): Map<String, String> = titles.chunked(MOST_SUMMARIES).flatMap { some ->
        val answer = get("$WIKIPEDIA&action=query&prop=extracts&exintro=1&explaintext=1&exlimit=max&titles=${list(some)}")
        answer.optJSONObject("query")?.optJSONArray("pages")?.objects().orEmpty().mapNotNull { page ->
            page.text("extract")?.trim()?.ifEmpty { null }?.let { page.optString("title") to it }
        }
    }.toMap()

    private suspend fun facts(items: List<String>): Map<String, GameInfo> {
        val claims = entities(items, "claims").mapValues { (_, entity) -> entity.optJSONObject("claims") ?: JSONObject() }
        fun values(item: String, property: String): List<Any> = claims[item]?.optJSONArray(property)?.objects().orEmpty()
            .mapNotNull { it.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.opt("value") }
        fun links(item: String, property: String, most: Int) =
            values(item, property).mapNotNull { (it as? JSONObject)?.text("id") }.take(most)

        val named = claims.keys.flatMap { links(it, GENRE, 5) + links(it, DEVELOPER, 1) }.distinct()
        val labels = entities(named, "labels&languages=en")
            .mapValues { (_, entity) -> entity.optJSONObject("labels")?.optJSONObject("en")?.text("value") }
        return claims.keys.associateWith { item ->
            // Written as "+2003-11-21T00:00:00Z".
            val years = values(item, RELEASED).mapNotNull { (it as? JSONObject)?.text("time")?.drop(1)?.take(4)?.toIntOrNull() }
            val most = values(item, MOST_PLAYERS).mapNotNull { (it as? JSONObject)?.text("amount")?.trimStart('+')?.toIntOrNull() }.maxOrNull()
            GameInfo(
                summary = null,
                year = years.minOrNull(),
                genres = links(item, GENRE, 5).mapNotNull { labels[it] }.filter(::saysHowItPlays).map(::shortGenre).take(2),
                players = most?.let { if (it > 1) "1-$it" else "1" },
                developer = links(item, DEVELOPER, 1).firstNotNullOfOrNull { labels[it] },
                source = name,
            )
        }
    }

    private suspend fun entities(ids: List<String>, props: String): Map<String, JSONObject> = ids.chunked(MOST_NAMES).flatMap { some ->
        val answer = get("$WIKIDATA&action=wbgetentities&props=$props&ids=${list(some)}").optJSONObject("entities") ?: JSONObject()
        some.mapNotNull { id -> answer.optJSONObject(id)?.let { id to it } }
    }.toMap()

    private fun list(items: List<String>) = Uri.encode(items.joinToString("|"))

    private suspend fun get(url: String): JSONObject {
        var refusals = 0
        while (true) {
            delay(PAUSE_MS)
            val wait = try {
                val answer = parse { JSONObject(httpGet(url)?.use { it.readBytes().decodeToString() } ?: throw IOException("No answer")) }
                // Some refusals look like any other answer.
                val error = answer.optJSONObject("error") ?: return answer
                val code = error.optString("code")
                if ("busy" !in code && "ratelimited" !in code || ++refusals > REFUSALS) throw IOException("It answered $code")
                WAIT_S
            } catch (e: HttpException) {
                if (e.status != TOO_MANY || ++refusals > REFUSALS) throw e
                e.retryAfter ?: WAIT_S
            }
            delay(wait.coerceIn(1, MOST_WAIT_S) * 1000L)
        }
    }

    private companion object {
        const val WIKIPEDIA = "https://en.wikipedia.org/w/api.php?format=json&formatversion=2"
        const val WIKIDATA = "https://www.wikidata.org/w/api.php?format=json"

        /** What they allow in one question. */
        const val MOST_NAMES = 50
        const val MOST_SUMMARIES = 20

        /** Apps that don't name a contact may ask 10 times a minute. */
        const val PAUSE_MS = 6500L
        const val TOO_MANY = 429
        const val REFUSALS = 4
        const val WAIT_S = 15
        const val MOST_WAIT_S = 120

        const val GENRE = "P136"
        const val DEVELOPER = "P178"
        const val RELEASED = "P577"
        const val MOST_PLAYERS = "P1873"
    }
}

private fun bare(title: String) = title.substringBefore(" (").substringBefore(" [")

/** What an article about a game can be called, most precise first. */
fun namesFor(title: String): List<String> {
    val bare = bare(title)
    return listOf("$bare (video game)", bare, bare.replace(": ", " ")).distinct()
}

/** Whether a short description, such as "2003 video game", is about a game and not a series or a film. */
fun describesGame(description: String): Boolean {
    val words = description.lowercase().split(' ', ',', '-', '/')
    return words.any { it == "game" || it == "games" } && words.none { it in notAGame }
}

private val notAGame = setOf("series", "franchise", "company", "developer", "publisher", "character", "film", "genre", "list")

private val themes = listOf("fiction", "christmas", "video game with", "apocalyptic", "fantasy")

/** Wikidata also lists themes as genres, such as "Christmas video game". */
fun saysHowItPlays(genre: String): Boolean = themes.none { it in genre.lowercase() }

/** "role-playing video game" becomes "Role-playing". */
fun shortGenre(name: String): String =
    name.removeSuffix(" game").removeSuffix(" video").ifEmpty { name }.replaceFirstChar { it.uppercase() }
