package app.materialbox.books.details

import app.materialbox.books.addons.text
import app.materialbox.books.data.AppJson
import app.materialbox.common.attempt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put

/** What a film or show was made from: a book, or a manga or light novel. */
sealed interface Origin {
    val title: String
    data class ABook(val info: BookInfo) : Origin { override val title get() = info.title }
    data class AWork(val work: Work) : Origin { override val title get() = work.title }
}

/**
 * Finds the book behind a film or show that MaterialBox asks about. AniList knows it for anime, and Wikidata for the rest,
 * by the number the film has at IMDb or TMDB: names alone would often lead to another book.
 */
class Origins(private val works: Works, private val series: SeriesFinder, private val details: Details) {
    /** What's known at once: its name. The rest is only looked up for whoever wants to read it, as finding the first book of a series can take a while. */
    private class Lead(val name: String, val open: suspend () -> Origin?)
    private val known = object : LinkedHashMap<String, Lead?>() { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lead?>) = size > 200 }

    /** The name of the book, or null when there is none. [item] is how MaterialBox describes the film. Throws when it couldn't be asked. */
    suspend fun name(title: String, item: String?): String? = lead(title, item)?.name
    /** The book itself. */
    suspend fun find(title: String, item: String?): Origin? = lead(title, item)?.open()

    private suspend fun lead(title: String, item: String?): Lead? {
        val o = item?.let { runCatching { AppJson.parseToJsonElement(it) as? JsonObject }.getOrNull() }; val id = o?.text("id").orEmpty(); val key = id.ifEmpty { title }
        synchronized(known) { if (key in known) return known[key] }
        val anime = o?.text("type") == "anime" || Regex("^(kitsu|mal|anilist|anidb):").containsMatchIn(id)
        val found = if (anime) ofAnime(title) ?: onWikidata(id, title) else onWikidata(id, title)
        synchronized(known) { known[key] = found }; return found
    }

    private suspend fun ofAnime(title: String): Lead? {
        val answer = works.ask("query(\$q:String){Page(perPage:5){media(search:\$q,type:ANIME,sort:SEARCH_MATCH){title{romaji english native} synonyms relations{edges{relationType(version:2) node{type format ${Works.MEDIA}}}}}}}", buildJsonObject { put("q", title) })
        val name = plain(title)
        val same = ((answer["Page"] as? JsonObject)?.get("media") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.firstOrNull { m ->
            val t = m["title"] as? JsonObject; (listOf("romaji", "english", "native").mapNotNull { t?.text(it) } + (m["synonyms"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }).any { plain(it) == name }
        } ?: return null
        val from = ((same["relations"] as? JsonObject)?.get("edges") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { e -> (e["node"] as? JsonObject)?.takeIf { it.text("type") == "MANGA" }?.let { e.text("relationType") to it } }
        // AniList calls it the source when the anime was made from it. Of several, the first one has the story from its beginning.
        val node = from.firstOrNull { it.first == "SOURCE" }?.second ?: from.firstOrNull { it.first == "ADAPTATION" }?.second ?: return null
        return works.work(node, if (node.text("format") == "NOVEL") Print.NOVEL else Print.MANGA)?.let { w -> Lead(w.title) { Origin.AWork(w) } }
    }

    private suspend fun onWikidata(id: String, title: String): Lead? {
        val number = id.substringAfter(':').filter { it.isDigit() }
        val film = when { Regex("""tt\d+""").matches(id.substringBefore(':')) -> "?f wdt:P345 \"${id.substringBefore(':')}\""; id.startsWith("tmdb:") && number.isNotEmpty() -> "{ ?f wdt:P4947 \"$number\" } UNION { ?f wdt:P4983 \"$number\" }"; else -> return null }
        val rows = series.ask("SELECT ?b ?bLabel ?aLabel ?kLabel ?fLabel WHERE { $film . ?f wdt:P144 ?b . ?b wdt:P50 ?a . OPTIONAL { ?b wdt:P31 ?k } ${SeriesFinder.LABELS} } LIMIT 60")
            // A number at TMDB can belong to a film and to a show.
            .let { l -> if (id.startsWith("tmdb:")) l.filter { it["fLabel"]?.let(::plain) == plain(title) } else l }
        val each = rows.filter { it["bLabel"] != null && !Regex("""Q\d+""").matches(it.getValue("bLabel")) }.groupBy { it["b"] }.values.filter { l -> l.none { r -> SCREEN.containsMatchIn(r["kLabel"].orEmpty()) } }
        fun kind(l: List<Map<String, String>>) = l.joinToString(" ") { it["kLabel"].orEmpty() }.lowercase()
        // The one with the name of the film first.
        val l = each.maxByOrNull { if (plain(it[0].getValue("bLabel")) == plain(title)) 1 else 0 } ?: return null; val name = l[0].getValue("bLabel"); val what = kind(l)
        if ("manga" in what || "manhwa" in what || "light novel" in what || "webtoon" in what) {
            val print = if ("light novel" in what) Print.NOVEL else Print.MANGA
            return Lead(name) { works.search(print, name).firstOrNull { w -> val k = plain(name); val t = plain(w.title); t == k || w.other?.let(::plain) == k || t.startsWith("$k ") }?.let(Origin::AWork) }
        }
        val author = l.firstNotNullOfOrNull { it["aLabel"]?.takeIf { a -> !Regex("""Q\d+""").matches(a) } }
        return Lead(name) {
            // A whole series: its first book is where to begin.
            val book = if ("series" in what || "trilogy" in what || "cycle" in what) attempt { series.whole(InSeries(name, null, "wd:" + l[0].getValue("b").substringAfterLast('/')), author) }.getOrNull()?.books?.firstOrNull()?.info else null
            val b = book ?: BookInfo(name, author)
            Origin.ABook(attempt { details.find(b.title, b.author) }.getOrNull() ?: b)
        }
    }

    private companion object { val SCREEN = Regex("film|television|TV |anime|video game|web series|play\\b|musical", RegexOption.IGNORE_CASE) }
}
