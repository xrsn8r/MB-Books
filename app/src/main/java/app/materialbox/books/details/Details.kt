package app.materialbox.books.details

import app.materialbox.books.addons.number
import app.materialbox.books.addons.text
import app.materialbox.books.data.AppJson
import app.materialbox.common.attempt
import java.io.IOException
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/** Where details about books come from. */
@Serializable
enum class Source(val title: String, val about: String) {
    GOOGLE("Google Books", "Covers, ratings and summaries, with your own key"),
    APPLE("Apple audiobooks", "Square covers for audiobooks"),
    OPEN("Open Library", "Fills in what's missing"),
}

@Serializable
data class BookInfo(
    val title: String, val author: String?, val year: Int? = null, val about: String? = null, val cover: String? = null, /** An audiobook's square one. */ val square: String? = null,
    val rating: Double? = null, val ratings: Int? = null, val rated: Source? = null, val pages: Int? = null, val genre: String? = null, /** For a volume of a manga or light novel: "manga|al:30013|3". */ val code: String? = null,
) {
    /** The same book whichever source names it. */
    val key: String get() = code ?: bookKey(title, author)
}

/** Small words, subtitles, "(Unabridged)" and accents don't make another book. */
fun bookKey(title: String, author: String?): String {
    val core = title.replace(Regex("""[(\[].*?[)\]]"""), " ").substringBefore(':').ifBlank { title }
    return plain(core).removePrefix("the ").removePrefix("a ") + "/" + plain(author?.substringBefore(',').orEmpty()).substringAfterLast(' ')
}
internal fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("""\p{M}+"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

/**
 * Finds books and what there is to know about them. Every source is asked at once, and what they say is put together in
 * the order you chose: the first that knows something wins.
 */
class Details(private val http: OkHttpClient, private val google: String = "https://www.googleapis.com", private val apple: String = "https://itunes.apple.com", private val open: String = "https://openlibrary.org", private val covers: String = "https://covers.openlibrary.org", private val now: () -> Long = System::currentTimeMillis) {
    /** Your Google Books key, or null: then the others do it alone. */
    @Volatile var key: String? = null
    @Volatile var order: List<Source> = Source.entries

    private val remembered = object : LinkedHashMap<String, Pair<Long, List<BookInfo>>>(16, 0.75f, true) { override fun removeEldestEntry(eldest: Map.Entry<String, Pair<Long, List<BookInfo>>>) = size > 200 }
    /** What the sources said in passing about the series of books, by their keys. */
    val series = java.util.concurrent.ConcurrentHashMap<String, InSeries>()
    /** Takes the series out of a title, and remembers it. */
    private fun BookInfo.apart(also: String? = null): BookInfo {
        val (bare, s) = SeriesTitle.split(title); val b = copy(title = bare)
        (s ?: also?.let { SeriesTitle.split("$title: $it").second })?.let { series.putIfAbsent(b.key, it) }; return b
    }
    private val appleTurn = Mutex()
    private var appleAt = 0L
    /** What goes on in the background has a slower turn of its own. */
    private val quietTurn = Mutex(); private var quietAt = 0L
    /** Apple stops answering for a while after too many questions, and asking on would only make it longer. */
    @Volatile private var appleBack = 0L

    /** Books that fit [query]. Throws only when none of the sources could be reached. */
    suspend fun search(query: String, without: Source? = null, /** Nobody waits for it, so it must not hold up those who do. */ quiet: Boolean = false): List<BookInfo> {
        val q = query.trim(); if (q.isEmpty()) return emptyList()
        val answers = coroutineScope { (order - setOfNotNull(without)).map { s -> async { attempt { ask(s, q, quiet) } } }.awaitAll() }
        if (answers.all { it.isFailure }) throw IOException("Can't look up books right now. Check your connection.")
        return merge(answers.map { it.getOrDefault(emptyList()) }).sortedByDescending { score(it, q) }
    }

    /** Everything about one book, or null when nobody knows it. */
    suspend fun find(title: String, author: String?, without: Source? = null, quiet: Boolean = false): BookInfo? {
        val key = bookKey(title, author); val name = key.substringBefore('/')
        val all = attempt { search(listOfNotNull(title.replace(Regex("""[(\[].*?[)\]]"""), " ").trim(), author).joinToString(" "), without, quiet) }.getOrDefault(emptyList())
        return all.firstOrNull { it.key == key } ?: if (author == null) all.firstOrNull { it.key.substringBefore('/') == name } else null
    }

    private suspend fun ask(source: Source, q: String, quiet: Boolean): List<BookInfo> {
        val id = "$source ${plain(q)}"
        synchronized(remembered) { remembered[id] }?.let { (at, found) -> if (now() - at < REMEMBER_MS) return found }
        val found = when (source) { Source.GOOGLE -> askGoogle(q); Source.APPLE -> if (quiet) quietTurn.withLock { delay((quietAt + QUIET_PAUSE_MS - now()).coerceIn(0, QUIET_PAUSE_MS)); quietAt = now(); tellApple(q) } else askApple(q); Source.OPEN -> askOpen(q) } ?: return emptyList()
        synchronized(remembered) { remembered[id] = now() to found }
        return found
    }

    /** Whether Google takes this key. Says why when it doesn't. */
    suspend fun check(key: String) {
        try { get("$google/books/v1/volumes".toHttpUrl().newBuilder().addQueryParameter("q", "sea").addQueryParameter("maxResults", "1").addQueryParameter("key", key).build().toString()) }
        catch (e: Refused) { throw IOException("Google doesn't allow this key. Is the Books API turned on for it?") } catch (e: Wrong) { throw IOException("Google doesn't know this key") }
    }

    /** Null when there's no key; that answer isn't remembered. */
    private suspend fun askGoogle(q: String): List<BookInfo>? {
        val key = key?.ifBlank { null } ?: return null
        val url = "$google/books/v1/volumes".toHttpUrl().newBuilder().addQueryParameter("q", q).addQueryParameter("maxResults", "20").addQueryParameter("printType", "books").addQueryParameter("key", key).build()
        return (get(url.toString())["items"] as? JsonArray).orEmpty().mapNotNull { e ->
            val v = (e as? JsonObject)?.get("volumeInfo") as? JsonObject ?: return@mapNotNull null
            val cover = (v["imageLinks"] as? JsonObject)?.let { it.text("thumbnail") ?: it.text("smallThumbnail") }
            val rating = (v["averageRating"] as? JsonPrimitive)?.doubleOrNull
            BookInfo(v.text("title") ?: return@mapNotNull null, v.first("authors"), v.text("publishedDate")?.take(4)?.toIntOrNull(), v.text("description")?.let(::prose),
                cover?.replace("http://", "https://")?.replace("&edge=curl", "")?.replace(Regex("""zoom=\d"""), "zoom=2"), rating = rating, ratings = v.number("ratingsCount")?.toInt(), rated = rating?.let { Source.GOOGLE }, pages = v.number("pageCount")?.toInt()?.takeIf { it > 0 }, genre = v.first("categories")).apart(v.text("subtitle"))
        }
    }

    /** One question at a time with a pause between them, and none for a while after a refusal. */
    private suspend fun askApple(q: String): List<BookInfo> = appleTurn.withLock {
        if (now() >= appleBack) { delay((appleAt + APPLE_PAUSE_MS - now()).coerceIn(0, APPLE_PAUSE_MS)); appleAt = now() }
        tellApple(q)
    }
    private suspend fun tellApple(q: String): List<BookInfo> {
        if (now() < appleBack) throw IOException("Apple wants a break")
        val url = "$apple/search".toHttpUrl().newBuilder().addQueryParameter("term", q).addQueryParameter("media", "audiobook").addQueryParameter("limit", "25").build()
        val answer = try { get(url.toString()) } catch (e: Refused) { appleBack = now() + APPLE_BREAK_MS; throw e }
        return (answer["results"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            BookInfo(o.text("collectionName")?.replace(Regex("""\s*\((?:un)?abridged\)""", RegexOption.IGNORE_CASE), "") ?: return@mapNotNull null, o.text("artistName"),
                about = o.text("description")?.let(::prose), square = o.text("artworkUrl100")?.replace("100x100", "600x600"), genre = o.text("primaryGenreName")).apart()
        }
    }

    /** What people read most of one subject, by Open Library. */
    suspend fun popular(subject: String): List<BookInfo> = askOpen("subject:\"$subject\" language:eng", "readinglog").filter { it.cover != null }.distinctBy { it.key }

    /** What an author wrote, the most read first. */
    suspend fun by(author: String): List<BookInfo> = askOpen("author:\"${author.replace("\"", "")}\"", "readinglog", 100)
    /** The books of a series Open Library has. */
    suspend fun inSeries(q: String): List<SeriesBook> = askOpen(q, limit = 100).map { SeriesBook(it, series[it.key]?.number) }

    private suspend fun askOpen(q: String, sort: String? = null, limit: Int = 20): List<BookInfo> {
        val url = "$open/search.json".toHttpUrl().newBuilder().addQueryParameter("q", q).apply { if (sort != null) addQueryParameter("sort", sort) }.addQueryParameter("limit", "$limit").addQueryParameter("fields", "series_key,series_name,series_position,title,author_name,first_publish_year,cover_i,ratings_average,ratings_count,number_of_pages_median,subject").build()
        return (get(url.toString())["docs"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val rating = (o["ratings_average"] as? JsonPrimitive)?.doubleOrNull
            BookInfo(o.text("title") ?: return@mapNotNull null, o.first("author_name"), o.number("first_publish_year")?.toInt(), cover = o.number("cover_i")?.let { "$covers/b/id/$it-L.jpg" },
                rating = rating, ratings = o.number("ratings_count")?.toInt(), rated = rating?.let { Source.OPEN }, pages = o.number("number_of_pages_median")?.toInt(), genre = o.first("subject")?.takeIf { it.length <= 30 }).apart().also { b -> o.first("series_name")?.let { n -> series[b.key] = InSeries(n, SeriesTitle.number(o.first("series_position")), o.first("series_key")?.let { "ol:$it" }) } }
        }
    }

    private class Wrong : IOException("The question was refused")
    private class Refused(code: Int) : IOException("Refused ($code)")

    private suspend fun get(url: String): JsonObject = runInterruptible(Dispatchers.IO) {
        http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build().newCall(Request.Builder().url(url).header("User-Agent", "MB-Books").build()).execute().use { r ->
            if (r.code == 403 || r.code == 429) throw Refused(r.code)
            if (r.code == 400) throw Wrong()
            if (!r.isSuccessful) throw IOException("The server answered with an error (${r.code})")
            runCatching { AppJson.parseToJsonElement(r.body.string()).jsonObject }.getOrElse { throw IOException("The answer makes no sense") }
        }
    }

    companion object {
        private const val REMEMBER_MS = 6 * 3_600_000L
        internal const val APPLE_PAUSE_MS = 3_200L
        private const val QUIET_PAUSE_MS = 15_000L
        internal const val APPLE_BREAK_MS = 10 * 60_000L

        private fun JsonObject.first(key: String) = (this[key] as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }
        /** Summaries come as web pages; this is what they say, with their paragraphs. */
        internal fun prose(html: String): String = Jsoup.parse(html.replace(Regex("""(?i)<br\s*/?>"""), "\n").replace(Regex("""(?i)</p>"""), "\n\n")).wholeText().lines().map { it.trim() }.fold(StringBuilder()) { b, l -> if (l.isEmpty()) { if (b.isNotEmpty() && !b.endsWith("\n\n")) b.append(if (b.endsWith("\n")) "\n" else "\n\n") } else { b.append(l).append("\n") }; b }.toString().trim()

        /** One entry a book. What an earlier list says about it counts for more. */
        internal fun merge(lists: List<List<BookInfo>>): List<BookInfo> {
            val all = LinkedHashMap<String, BookInfo>()
            for (list in lists) for (b in list) all[b.key] = all[b.key]?.let { a ->
                a.copy(author = a.author ?: b.author, year = listOfNotNull(a.year, b.year).minOrNull(), about = a.about ?: b.about, cover = a.cover ?: b.cover, square = a.square ?: b.square, rating = a.rating ?: b.rating,
                    ratings = if (a.rating != null) a.ratings else b.ratings, rated = a.rated ?: b.rated, pages = a.pages ?: b.pages, genre = a.genre ?: b.genre)
            } ?: b
            return all.values.toList()
        }

        /** The title you typed comes first, then books more people know, and last those that nobody has a cover for. */
        internal fun score(b: BookInfo, q: String): Double {
            val want = plain(q); val title = plain(b.title); val both = "$title ${plain(b.author.orEmpty())}"
            val fits = if (title == want || both == want) 40.0 else if (title.startsWith(want)) 25.0 else 30.0 * want.split(' ').let { w -> w.count { it in both.split(' ') } / w.size.toDouble() } - 10
            return fits + (if (b.cover != null || b.square != null) 12 else 0) + Math.log10(1.0 + (b.ratings ?: 0)) * 4
        }
    }
}
