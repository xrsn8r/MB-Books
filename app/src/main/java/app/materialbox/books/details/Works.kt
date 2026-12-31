package app.materialbox.books.details

import app.materialbox.books.addons.number
import app.materialbox.books.addons.text
import app.materialbox.books.data.AppJson
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** What has a section of its own: they come as a series of volumes. */
@Serializable
enum class Print(val title: String) { MANGA("Manga"), NOVEL("Light novels") }

/** A volume somebody has listed. [number] counts through the whole series, also when its title starts over with every part. */
@Serializable
data class Tome(val number: Double, val title: String? = null, val cover: String? = null, /** Like 2024-03-01. */ val out: String? = null, val english: Boolean = true)

/** A manga or light novel series. [id] is "manga|al:30013": what it is, who told about it, and what it's called there. */
@Serializable
data class Work(
    val id: String, val print: Print, val title: String, /** What else it's called, such as its Japanese name. */ val other: String? = null, val author: String? = null, val year: Int? = null, val about: String? = null, val cover: String? = null,
    /** Of ten. */ val rating: Double? = null, val volumes: Int? = null, val running: Boolean = false, val genres: List<String> = emptyList(), /** The country it's from, like JP. */ val from: String? = null, val anilist: Int? = null, val tomes: List<Tome> = emptyList(),
) {
    /** One of its volumes, as a book. */
    fun info(number: Double): BookInfo = tomes.firstOrNull { it.number == number }.let { t -> BookInfo("$title$VOL${numberText(number)}", author, t?.out?.take(4)?.toIntOrNull(), cover = t?.cover ?: cover, code = "$id|${numberText(number)}") }
    fun same(o: Work) = id == o.id || print == o.print && anilist != null && anilist == o.anilist
    /** How many there are at least. */
    val known get() = maxOf(volumes ?: 0, tomes.maxOfOrNull { it.number }?.toInt() ?: 0)

    companion object {
        internal const val VOL = ", Vol. "
        fun mine(print: Print, title: String, author: String?) = Work("${print.name.lowercase()}|my:${plain(title)}", print, title, author = author)
    }
}

/** Which series a volume belongs to, or null for any other book. */
val BookInfo.workId get() = code?.substringBeforeLast('|')
val BookInfo.volume get() = code?.substringAfterLast('|')?.toDoubleOrNull()
val BookInfo.print get() = code?.let { c -> Print.entries.firstOrNull { c.startsWith(it.name.lowercase() + "|") } }
/** Another volume of the same series. */
fun BookInfo.at(number: Double) = copy(title = title.substringBeforeLast(Work.VOL) + Work.VOL + numberText(number), code = "$workId|${numberText(number)}", cover = null, year = null)

/** What the name of a file or a copy says: the series, and which volume, or from which up to which. */
data class Named(val series: String, val number: Double?, val to: Double? = null, val part: Int? = null, /** Only one chapter. */ val chapter: Boolean = false) {
    operator fun contains(n: Double) = number != null && if (to != null) n in number..to else n == number

    companion object {
        private val OUT = Regex("""\.(cbz|cbr|zip|epub|pdf)$""", RegexOption.IGNORE_CASE); private val BRACKETS = Regex("""[(\[{][^)\]}]*[)\]}]""")
        private const val N = """0*(\d{1,3}(?:\.\d)?)(?![\d.]*\d)"""
        private val VOLUME = Regex("""(?<![\p{L}\d])(?:volumes?|vols?|v|tomes?|tomo|band|books?)[\s.#]*$N(?:\s*(?:-|–|~|to)\s*(?:volume|vol|v)?[\s.]*$N)?""", RegexOption.IGNORE_CASE)
        private val CHAPTER = Regex("""(?<![\p{L}\d])(?:chapters?|chap|ch|c)[\s.#]*0*\d{1,4}(?!\d)""", RegexOption.IGNORE_CASE)
        private val PART = Regex("""(?<![\p{L}\d])part\s*0*(\d{1,2})(?!\d)""", RegexOption.IGNORE_CASE); private val LAST = Regex("""(?<=\S)[\s,\-–#]+$N$""")

        fun of(name: String): Named {
            val bare = name.substringAfterLast('/').replace(OUT, "").replace('_', ' ').replace(BRACKETS, " ").replace(Regex("""\s+"""), " ").trim(' ', '-', ',')
            val v = VOLUME.find(bare); val c = CHAPTER.find(bare); val last = if (v == null && c == null) LAST.find(bare) else null; val part = PART.find(bare)
            val end = listOfNotNull(v?.range?.first, c?.range?.first, last?.range?.first, part?.range?.first).minOrNull() ?: bare.length
            val m = v ?: last
            return Named(bare.take(end).trim(' ', '-', ',', '–', ':', '#').ifEmpty { bare }, m?.groupValues?.get(1)?.toDoubleOrNull(), v?.groupValues?.get(2)?.toDoubleOrNull()?.takeIf { it > v.groupValues[1].toDouble() }, part?.groupValues?.get(1)?.toIntOrNull(), v == null && c != null)
        }
    }
}

/** The number a volume called [n] has in the whole series. */
fun Work.numberOf(n: Named): Double? {
    val number = n.number ?: return null
    if (n.part == null) return number
    return tomes.filter { t -> t.title?.let(Named::of)?.let { it.part == n.part && it.number == number } == true }.singleOrNull()?.number ?: number.takeIf { _ -> tomes.none { it.title?.let(Named::of)?.part != null } }
}

/** AniList doesn't take the sign-in (any more). */
class AniListSignedOut : IOException("AniList signed you out. Sign in again.")

/** Looks up manga at AniList, and light novels at RanobeDB. Neither needs an account. */
class Works(http: OkHttpClient, private val anilist: String = "https://graphql.anilist.co", private val ranobe: String = "https://ranobedb.org/api/v0", private val pictures: String = "https://images.ranobedb.org", private val now: () -> Long = System::currentTimeMillis) {
    private val http = http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()
    private val turn = Mutex(); private var last = 0L; @Volatile private var back = 0L

    suspend fun search(print: Print, query: String): List<Work> {
        val q = query.trim(); if (q.isEmpty()) return emptyList()
        if (print == Print.MANGA) return page(ask("query(\$q:String){Page(perPage:25){media(search:\$q,type:MANGA,format_not:NOVEL,isAdult:false,sort:SEARCH_MATCH){$MEDIA}}}", buildJsonObject { put("q", q) }), "Page", print)
        val url = "$ranobe/series".toHttpUrl().newBuilder().addQueryParameter("q", q).addQueryParameter("limit", "24").addQueryParameter("sort", "Relevance desc").build()
        return (get(url.toString())["series"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::novel) }
    }

    /** What people read now, and what most have read. */
    suspend fun front(print: Print): Pair<List<Work>, List<Work>> {
        val of = if (print == Print.MANGA) "format_not:NOVEL" else "format:NOVEL"
        val answer = ask("query{now:Page(perPage:20){media(type:MANGA,$of,isAdult:false,sort:TRENDING_DESC){$MEDIA}} all:Page(perPage:20){media(type:MANGA,$of,isAdult:false,sort:POPULARITY_DESC){$MEDIA}}}", null)
        return page(answer, "now", print) to page(answer, "all", print)
    }

    /** Everything about [w]. Light novels get their list of volumes, also those AniList told about. */
    suspend fun whole(w: Work): Work {
        val id = w.id.substringAfter('|'); val at = id.substringAfter(':')
        return when {
            id.startsWith("rn:") -> series(at, w)
            id.startsWith("al:") && w.print == Print.NOVEL -> {
                val key = plain(w.title); val names = listOfNotNull(w.title, w.other).map(::plain)
                val near = search(Print.NOVEL, w.title).ifEmpty { w.other?.let { search(Print.NOVEL, it) }.orEmpty() }
                    .filter { x -> val t = plain(x.title); t in names || x.other?.let(::plain) in names || t.startsWith("$key ") || key.startsWith("$t ") }.take(3)
                var by: Work? = null
                for (x in near) { val s = series(x.id.substringAfter("rn:"), x); if (s.anilist == w.anilist) return s; if (by == null && plain(s.title) == key) by = s }
                by ?: w
            }
            id.startsWith("al:") -> page(ask("query(\$id:Int){Page(perPage:1){media(id:\$id){$MEDIA}}}", buildJsonObject { put("id", at.toIntOrNull()) }), "Page", w.print).firstOrNull() ?: w
            else -> w
        }
    }

    private fun page(answer: JsonObject, name: String, print: Print) = ((answer[name] as? JsonObject)?.get("media") as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonObject)?.let { work(it, print) } }

    /** One as AniList tells it, asked for with [MEDIA]. */
    internal fun work(o: JsonObject, print: Print): Work? {
        val id = o.number("id")?.toInt() ?: return null; val t = o["title"] as? JsonObject; val romaji = t?.text("romaji"); val title = t?.text("english") ?: romaji ?: return null
        val staff = ((o["staff"] as? JsonObject)?.get("edges") as? JsonArray).orEmpty().mapNotNull { x -> (x as? JsonObject)?.let { it.text("role").orEmpty() to (((it["node"] as? JsonObject)?.get("name") as? JsonObject)?.text("full") ?: return@mapNotNull null) } }
        return Work("${print.name.lowercase()}|al:$id", print, title, romaji.takeIf { it != title }, (staff.firstOrNull { it.first.startsWith("Story") || it.first.startsWith("Original") } ?: staff.firstOrNull { "Art" in it.first })?.second, (o["startDate"] as? JsonObject)?.number("year")?.toInt(),
            o.text("description")?.let(Details::prose), (o["coverImage"] as? JsonObject)?.text("extraLarge"), o.number("averageScore")?.let { it / 10.0 }, o.number("volumes")?.toInt(), o.text("status") == "RELEASING", (o["genres"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.take(4), o.text("countryOfOrigin"), id)
    }

    private fun novel(o: JsonObject): Work? {
        val title = o.text("title") ?: o.text("romaji") ?: return null; val book = o["book"] as? JsonObject
        return Work("novel|rn:${o.number("id") ?: return null}", Print.NOVEL, title, (o.text("romaji") ?: o.text("romaji_orig")).takeIf { it != title }, year = date(o.number("c_start_date"))?.take(4)?.toIntOrNull(), cover = picture(book?.get("image")), volumes = o.number("c_num_books")?.toInt(), running = o.number("c_end_date") == 99999999L, from = "JP")
    }

    private suspend fun series(id: String, given: Work): Work {
        val o = get("$ranobe/series/$id")["series"] as? JsonObject ?: throw IOException("RanobeDB doesn't know this one")
        val title = o.text("title") ?: o.text("romaji") ?: given.title
        val all = (o["books"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.text("book_type") != "sub" }.sortedBy { it.number("sort_order") ?: 0 }
        val tomes = all.mapIndexed { i, b -> val dates = b["c_release_dates"] as? JsonObject; Tome(i + 1.0, b.text("title") ?: b.text("romaji"), picture(b["image"]), date(dates?.number("en") ?: b.number("c_release_date")), dates == null || "en" in dates) }
        val staff = (o["staff"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.firstOrNull { it.text("role_type") == "author" }; val score = ((o["rating"] as? JsonObject)?.get("score") as? JsonPrimitive)?.doubleOrNull
        return Work("novel|rn:$id", Print.NOVEL, title, (o.text("romaji") ?: o.text("romaji_orig")).takeIf { it != title }, staff?.let { it.text("romaji") ?: it.text("name") }, date(o.number("c_start_date"))?.take(4)?.toIntOrNull(),
            ((o["book_description"] as? JsonObject)?.text("description")?.ifBlank { null } ?: o.text("description")?.ifBlank { null })?.replace(Regex("""\[([^\[\]]*)]\(https?:[^)]*\)"""), "$1")?.trim(), tomes.firstNotNullOfOrNull { it.cover } ?: given.cover, score, tomes.size.takeIf { it > 0 } ?: given.volumes, o.text("publication_status") == "ongoing",
            (o["tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.takeIf { t -> t.text("ttype") == "genre" }?.text("name")?.replaceFirstChar(Char::uppercase) }.take(4), "JP", o.number("anilist_id")?.toInt() ?: given.anilist, tomes)
    }

    private fun picture(e: JsonElement?) = (e as? JsonObject)?.takeIf { (it["nsfw"] as? JsonPrimitive)?.booleanOrNull != true }?.text("filename")?.let { "$pictures/$it" }
    /** 20150201. Unknown days are 99. */
    private fun date(n: Long?) = n?.toString()?.takeIf { it.length == 8 && !it.startsWith("9999") }?.let { "${it.take(4)}-${it.substring(4, 6).let { m -> if (m == "99") "12" else m }}-${it.takeLast(2).let { d -> if (d == "99") "28" else d }}" }

    /** One question at a time, and none for as long as AniList asks for a break. */
    internal suspend fun ask(query: String, variables: JsonObject?, /** Whose account it's about. */ token: String? = null): JsonObject = turn.withLock {
        if (now() < back) throw IOException("AniList wants a short break. Try again in a minute.")
        delay((last + PAUSE_MS - now()).coerceIn(0, PAUSE_MS)); last = now()
        val body = buildJsonObject { put("query", query); if (variables != null) put("variables", variables) }.toString().toRequestBody("application/json".toMediaType())
        val answer = send(Request.Builder().url(anilist).post(body).apply { if (token != null) header("Authorization", "Bearer $token") }.build(), "AniList") { back = now() + (it ?: 60).coerceIn(1, 300) * 1000 }
        answer["data"] as? JsonObject ?: throw IOException("AniList's answer makes no sense")
    }
    private suspend fun get(url: String) = send(Request.Builder().url(url).build(), "RanobeDB") {}

    private suspend fun send(request: Request, who: String, onBreak: (Long?) -> Unit): JsonObject = runInterruptible(Dispatchers.IO) {
        http.newCall(request.newBuilder().header("User-Agent", "MB-Books").header("Accept", "application/json").build()).execute().use { r ->
            if (r.code == 429) { onBreak(r.header("Retry-After")?.toLongOrNull()); throw IOException("$who wants a short break. Try again in a minute.") }
            if (request.header("Authorization") != null && (r.code == 401 || r.code == 400 && "Invalid token" in r.peekBody(4_000).string())) throw AniListSignedOut()
            if (!r.isSuccessful) throw IOException("$who answered with an error (${r.code})")
            runCatching { AppJson.parseToJsonElement(r.body.string()).jsonObject }.getOrElse { throw IOException("$who's answer makes no sense") }
        }
    }

    internal companion object {
        const val PAUSE_MS = 700L
        const val MEDIA = "id title{english romaji} volumes status averageScore countryOfOrigin description(asHtml:false) startDate{year} coverImage{extraLarge} genres staff(perPage:4,sort:RELEVANCE){edges{role node{name{full}}}}"
    }
}
