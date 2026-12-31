package app.materialbox.books.details

import app.materialbox.books.addons.text
import app.materialbox.books.data.AppJson
import app.materialbox.common.attempt
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/** The place of a book in a series. Without a [name], you said it isn't in one. */
@Serializable
data class InSeries(val name: String, val number: Double? = null, /** What the source calls it: "wd:Q1" or "ol:OL1L". */ val id: String? = null, /** You filled it in, so nobody else changes it. */ val mine: Boolean = false) {
    val known get() = name.isNotEmpty()
}

/** [out] is the day it came out, or comes out, as far as that's known. */
@Serializable
data class SeriesBook(val info: BookInfo, val number: Double? = null, val out: String? = null)
/** Its books, in the order to read them. */
@Serializable
data class Series(val name: String, val books: List<SeriesBook>)

/** The same series, whoever names it. Different authors can have one with the same name. */
fun seriesKey(name: String, author: String?) = plain(name).removePrefix("the ").removeSuffix(" series").removeSuffix(" trilogy").removeSuffix(" saga").trim() + "/" + bookKey("", author).substringAfter('/')

/** "3", or "2.5" for a story in between. */
fun numberText(n: Double) = if (n % 1 == 0.0) "${n.toInt()}" else "$n"

/** Many titles end with their series: "Low Tide (The Harbour, Book 2)". */
object SeriesTitle {
    private const val N = """(\d{1,3}(?:\.\d)?|one|two|three|four|five|six|seven|eight|nine|ten)"""
    private val WORDS = "one two three four five six seven eight nine ten".split(' ')
    private val BRACKETS = Regex("""\s*[(\[]\s*([^()\[\]]*?\p{L}[^()\[\]]*?)[,:\s]*\s(?:book|volume|vol\.?|no\.?|#)\s*#?$N\s*[)\]]""", RegexOption.IGNORE_CASE)
    private val HASH = Regex("""\s*[(\[]\s*([^()\[\]]*?\p{L}[^()\[\]]*?)[,:\s]*#$N\s*[)\]]""", RegexOption.IGNORE_CASE)
    private val AFTER = Regex("""\s*(?::|\s[-–—])\s*([^:]*?\p{L}[^:]*?),\s*(?:book|volume|vol\.?)\s*#?$N\s*$""", RegexOption.IGNORE_CASE)
    private val OF = Regex("""\s*(?::|\s[-–—]|[(\[])\s*(?:book|volume|part)\s+$N\s+(?:of|in)\s+(?:the\s+)?([^:()\[\]]+?)(?:\s+series)?\s*[)\]]?\s*$""", RegexOption.IGNORE_CASE)

    /** The title without its series, and the series. */
    fun split(title: String): Pair<String, InSeries?> {
        for (r in listOf(BRACKETS, HASH, AFTER, OF)) {
            val m = r.find(title) ?: continue; val (name, n) = if (r === OF) m.groupValues[2] to m.groupValues[1] else m.groupValues[1] to m.groupValues[2]
            val bare = title.removeRange(m.range).trim().trimEnd(':', '-', ',').trim(); if (bare.isEmpty()) continue
            return bare to InSeries(name.trim().trimEnd(','), number(n))
        }
        return title to null
    }
    fun number(n: String?) = n?.trim()?.lowercase()?.let { it.toDoubleOrNull() ?: WORDS.indexOf(it).takeIf { i -> i >= 0 }?.let { i -> i + 1.0 } }
}

/**
 * Finds out which series books are in, and what else is. Wikidata knows whole series with their order. What it doesn't
 * have often stands in Open Library, or in the titles that shops give books.
 */
class SeriesFinder(http: OkHttpClient, private val details: Details, private val wikidata: String = "https://query.wikidata.org") {
    private val http = http.newBuilder().callTimeout(40, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).build()

    /** By the key of the book. Those it doesn't know are missing. */
    suspend fun find(books: List<BookInfo>): Map<String, InSeries> {
        val names = books.flatMap { b -> listOf(b.title, b.title.replace(Regex("""[(\[].*?[)\]]"""), " ").replace(Regex("""\s+"""), " ").trim(), b.title.substringBefore(':').trim()) }.filter { it.isNotEmpty() }.distinct()
        val rows = ask("""SELECT ?t ?aLabel ?s ?sLabel ?n WHERE { VALUES ?t { ${names.joinToString(" ") { n -> quoted(n).let { "$it@en $it@mul" } }} } ?b rdfs:label ?t ; wdt:P50 ?a ; p:P179 ?p . ?p ps:P179 ?s . OPTIONAL { ?p pq:P1545 ?n } $LABELS }""")
        val by = books.associate { b -> b.key to rows.filter { r -> bookKey(r["t"].orEmpty(), if (b.author == null) null else r["aLabel"]) == b.key && r.named("sLabel") != null } }
        // Some are in a part of a series and in the whole of it: the larger one counts.
        val unsure = by.values.filter { l -> l.distinctBy { it["s"] }.size > 1 }.flatten().mapNotNull { it["s"]?.substringAfterLast('/') }.distinct()
        val sizes = if (unsure.isEmpty()) emptyMap() else ask("SELECT ?s (COUNT(DISTINCT ?x) AS ?n) WHERE { VALUES ?s { ${unsure.joinToString(" ") { "wd:$it" }} } ?x wdt:P179 ?s } GROUP BY ?s").associate { it["s"] to (it["n"]?.toIntOrNull() ?: 0) }
        return by.mapNotNull { (key, l) ->
            val r = l.maxWithOrNull(compareBy({ SeriesTitle.number(it["n"]) != null }, { sizes[it["s"]] ?: 0 })) ?: return@mapNotNull null
            key to InSeries(r.getValue("sLabel"), SeriesTitle.number(r["n"]), "wd:" + r.getValue("s").substringAfterLast('/'))
        }.toMap()
    }

    /** From what the sources of details say about one book. */
    suspend fun said(b: BookInfo, /** In the background: Apple only when the others don't say. */ quiet: Boolean = false): InSeries? {
        if (quiet) { details.find(b.title, b.author, Source.APPLE); details.series[b.key]?.let { return it } }
        details.find(b.title, b.author, quiet = quiet); details.series[b.key]?.let { return it }
        // "The Harbour 3" tells enough, once there are others called like it.
        val m = Regex("""^(.{5,}?) (\d{1,2})$""").find(b.title.substringBefore(':').trim()) ?: return null
        return InSeries(m.groupValues[1], m.groupValues[2].toDouble()).takeIf { b.author != null && titled(it, b.author).distinctBy { x -> x.number }.size > 2 }
    }
    /** For books Open Library has no picture of. */
    suspend fun cover(b: BookInfo): String? = details.find(b.title, b.author, Source.APPLE)?.cover

    /** Every book of a series, or null when nobody has a list. */
    suspend fun whole(s: InSeries, author: String?): Series? {
        val id = s.id?.substringAfter(':')
        val listed = when {
            id != null && s.id.startsWith("wd:") -> list("VALUES ?s { wd:$id }", author)
            id != null && s.id.startsWith("ol:") -> details.inSeries("series_key:$id")
            else -> attempt { list("VALUES ?l { ${quoted(s.name)}@en ${quoted(s.name)}@mul } ?s rdfs:label ?l .", author).takeIf { l -> author == null || l.any { bookKey("", it.info.author) == bookKey("", author) } } }.getOrNull().orEmpty().ifEmpty { titled(s, author) }
        }
        val all = tidy(listed); if (all.size < 2) return null
        val writer = author ?: all.firstNotNullOfOrNull { it.info.author }
        val known = if (writer == null || all.all { it.info.cover != null }) emptyMap() else attempt { details.by(writer) }.getOrDefault(emptyList()).sortedBy { it.cover == null }.distinctBy { it.key }.associateBy { it.key }
        return Series(s.name, all.map { b -> known[b.info.key]?.let { k -> b.copy(info = k.copy(title = b.info.title, author = b.info.author ?: k.author, year = b.info.year ?: k.year, cover = b.info.cover ?: k.cover)) } ?: b })
    }

    private suspend fun list(which: String, author: String?): List<SeriesBook> {
        val rows = ask("SELECT ?b ?bLabel ?n ?aLabel ?d WHERE { $which ?b p:P179 ?p . ?p ps:P179 ?s . OPTIONAL { ?p pq:P1545 ?n } OPTIONAL { ?b wdt:P50 ?a } OPTIONAL { ?b wdt:P577 ?d } $LABELS } LIMIT 1000")
        val mine = author?.let { bookKey("", it) }
        return rows.filter { it.named("bLabel") != null }.groupBy { it["b"] }.values.map { l ->
            val names = l.mapNotNull { it.named("aLabel") }; val out = l.mapNotNull { it["d"]?.take(10) }.filter { it.length == 10 && it[4] == '-' }.minOrNull()
            SeriesBook(BookInfo(l[0].getValue("bLabel"), names.firstOrNull { bookKey("", it) == mine } ?: names.firstOrNull() ?: author, out?.take(4)?.toIntOrNull()), l.firstNotNullOfOrNull { SeriesTitle.number(it["n"]) }, out)
        }
    }

    /** Put together from titles that name their series, or are called after it: "The Harbour 3". */
    private suspend fun titled(s: InSeries, author: String?): List<SeriesBook> {
        val key = seriesKey(s.name, author); val name = plain(s.name).removePrefix("the ")
        return attempt { details.search(listOfNotNull(s.name, author).joinToString(" "), quiet = true) }.getOrDefault(emptyList()).filter { author == null || bookKey("", it.author) == bookKey("", author) }.mapNotNull { b ->
            val at = details.series[b.key]?.takeIf { seriesKey(it.name, author) == key }?.number
                ?: Regex("""^${Regex.escape(name)}(?: (\d{1,3}))?$""").find(b.key.substringBefore('/'))?.let { it.groupValues[1].toDoubleOrNull() ?: 1.0 }
            at?.let { SeriesBook(b, it) }
        }
    }

    /** In order, each once. Books about the series and collections have no number, and stay out when the others do. */
    private fun tidy(all: List<SeriesBook>): List<SeriesBook> {
        val counted = all.filter { it.number != null }
        val l = if (counted.size > 1) counted.sortedWith(compareBy({ it.number }, { it.out ?: "9" })).distinctBy { it.number }.distinctBy { it.info.key }
        else all.sortedBy { it.out ?: it.info.year?.toString() ?: "9" }.distinctBy { it.info.key }
        // Only the last ones have no date: they're still being written.
        val dated = l.dropLastWhile { it.out == null }; return if (dated.size > 1 && dated.all { it.out != null }) dated + l.drop(dated.size).map { it.copy(out = "9999") } else l
    }

    internal suspend fun ask(query: String): List<Map<String, String>> = runInterruptible(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$wikidata/sparql").header("User-Agent", "MB-Books").header("Accept", "application/sparql-results+json").post(FormBody.Builder().add("query", query).build()).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Wikidata answered with an error (${r.code})")
            val all = runCatching { AppJson.parseToJsonElement(r.body.string()).jsonObject["results"]!!.jsonObject["bindings"] as JsonArray }.getOrElse { throw IOException("The answer makes no sense") }
            all.mapNotNull { (it as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonObject)?.text("value")?.let { t -> k to t } }?.toMap() }
        }
    }

    internal companion object {
        const val LABELS = """SERVICE wikibase:label { bd:serviceParam wikibase:language "en,mul,de,fr,es". }"""
        fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace(Regex("""\s"""), " ") + "\""
        /** Things without a name get their number for one. */
        fun Map<String, String>.named(key: String) = this[key]?.takeIf { !Regex("""Q\d+""").matches(it) }
    }
}
