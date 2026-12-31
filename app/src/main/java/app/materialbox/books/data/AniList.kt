package app.materialbox.books.data

import app.materialbox.books.details.AniListSignedOut
import app.materialbox.books.details.Print
import app.materialbox.books.details.Work
import app.materialbox.books.details.Works
import app.materialbox.books.addons.number
import app.materialbox.books.details.plain
import app.materialbox.books.addons.text
import app.materialbox.books.details.volume
import app.materialbox.books.details.workId
import app.materialbox.common.attempt
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.UUID
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A series there. AniList gives the parts of many light novels one each: this one starts at volume [from] of ours. */
@Serializable
data class Entry(val id: Int, val title: String, val volumes: Int? = null, val ended: Boolean = false, val from: Int = 1)

/** What one of your series is on AniList. No [entries] and not [asks]: it stays off there. */
@Serializable
data class Link(val entries: List<Entry> = emptyList(), /** Nobody could tell, so you have to. */ val asks: Boolean = false, /** You chose it. */ val mine: Boolean = false, /** How many volumes were known then. */ val known: Int = 0)

/** How far you are with an [Entry]. */
@Serializable
data class Far(val volumes: Int, val done: Boolean = false, val chapters: Int = 0) { fun beyond(o: Far?) = o == null || volumes > o.volumes || chapters > o.chapters || done && !o.done }

/**
 * Tells AniList how far you are with manga and light novels. It only goes there: nothing on AniList changes what's here,
 * and a count of volumes or chapters is never made lower there. The sign-in opens nearly all of an account, so it's locked to this phone,
 * and isn't in backups or the sync.
 */
class AniList(dir: File, private val works: Works, private val reads: Reads, private val library: Library, private val scope: CoroutineScope, private val locker: Locker, private val site: String = "https://anilist.co", private val pauseMs: Long = 3_000, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable data class Kept(val token: String? = null, val name: String? = null, val until: Long = 0, /** A sign-in that was started, and when. */ val asking: String? = null, val asked: Long = 0, val links: Map<String, Link> = emptyMap(), val sent: Map<Int, Far> = emptyMap(), val last: Long = 0, /** The account doesn't take this sign-in any more. */ val over: Boolean = false)
    private val store = Store(File(dir, "anilist.json"), Kept.serializer(), Kept())
    val state: StateFlow<Kept?> get() = store.value
    private val said = MutableStateFlow<String?>(null)
    /** Why it couldn't send the last time. */
    val problem: StateFlow<String?> get() = said
    private val wake = Channel<Unit>(Channel.CONFLATED); private val turn = Mutex()

    /** The page to sign in on. */
    suspend fun begin(): String {
        val key = UUID.randomUUID().toString()
        // Better known before than after you signed in.
        if (withContext(Dispatchers.IO) { locker.open(locker.lock(key)) } != key) throw IOException("This phone can't keep the sign-in safe")
        store.update { it.copy(asking = key, asked = now()) }; return "$site/api/v2/oauth/authorize?client_id=$CLIENT&response_type=token&state=$key"
    }

    /** Comes back from there. Any page or app can open this address, so it only counts after [begin], and once. */
    suspend fun finish(address: String): String {
        val said = address.substringAfter('#', "").split('&').filter { '=' in it }.associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val k = store.get(); val token = said["access_token"]?.takeIf { it.length in 20..8_000 && it.all { c -> c.isLetterOrDigit() || c in ".-_" } }
        if (k.asking == null || now() - k.asked !in 0..HOUR || said["state"].let { it != null && it != k.asking }) throw IOException("That sign-in wasn't started here. Try again from Settings.")
        store.update { it.copy(asking = null) }
        if (token == null) throw IOException("AniList didn't sign you in")
        val me = (try { works.ask("query{Viewer{name}}", null, token) } catch (_: AniListSignedOut) { throw IOException("AniList didn't sign you in") })["Viewer"] as? JsonObject; val name = me?.text("name") ?: throw IOException("AniList didn't say who you are")
        val locked = withContext(Dispatchers.IO) { locker.lock(token) }
        // Another account hasn't been told anything yet.
        store.update { Kept(locked, name, now() + (said["expires_in"]?.toLongOrNull() ?: (365 * 86_400L)) * 1000, links = it.links, sent = if (name == it.name) it.sent else emptyMap()) }
        request(); return name
    }
    suspend fun signOut() { store.update { Kept(links = it.links) }; said.value = null }

    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch { store.get(); combine(library.books.filterNotNull(), reads.kept.filterNotNull()) { b, w -> far(b, w.works) }.distinctUntilChanged().debounce(QUIET_MS).collect { request() } }
        scope.launch(Dispatchers.Default) {
            for (x in wake) for (wait in longArrayOf(60_000, 300_000, 0)) { val again = attempt { send() }.fold({ said.value = null; false }, { said.value = it.message; it !is AniListSignedOut && signedIn(store.get()) }); if (!again || wait == 0L) break; delay(wait) }
        }
    }
    fun request() { wake.trySend(Unit) }
    private fun signedIn(k: Kept) = k.token != null && !k.over && k.until > now()

    /** The series you've started, with the highest volume and chapter you finished. Sites count the chapters of novels in their own ways, so those aren't told. */
    private fun far(books: List<Book>, all: List<Followed>): Map<String, Pair<Double, Int>> {
        val by = books.filter { it.info.code != null }.groupBy { it.info.workId }
        return all.mapNotNull { f -> val mine = by[f.work.id].orEmpty().filter { it.shelf != ShelfKind.WANT }; val c = f.chapters; if (mine.isEmpty() && (c == null || c.opened == 0L)) null else f.work.id to ((mine.filter { it.shelf == ShelfKind.FINISHED }.maxOfOrNull { it.info.volume ?: 0.0 } ?: 0.0) to if (f.work.print == Print.NOVEL) 0 else (c?.top ?: 0.0).toInt()) }.toMap()
    }

    /** Sends what's new. */
    suspend fun send() = turn.withLock {
        val k = store.get(); if (!signedIn(k)) return@withLock
        val token = withContext(Dispatchers.IO) { locker.open(k.token!!) } ?: run { store.update { it.copy(over = true) }; throw AniListSignedOut() }
        try {
            var wrong: Throwable? = null; val all = reads.load(); val want = LinkedHashMap<Entry, Far>()
            for ((id, last) in far(library.load(), all)) {
                val w = all.first { it.work.id == id }.work; val link = attempt { link(w) }.getOrElse { if (it is AniListSignedOut) throw it; wrong = it; null } ?: continue; for (e in link.entries) part(e, last.first, last.second)?.let { if (it.beyond(store.get().sent[e.id])) want[e] = it }
            }
            for (some in want.entries.chunked(50)) {
                val there = there(some.map { it.key.id }, token)
                for ((e, far) in some) {
                    // Signed out meanwhile, or somebody else is in.
                    if (store.get().token != k.token) return@withLock
                    val t = there[e.id]
                    if (t != null) step(far, t)?.let { (status, volumes, chapters) ->
                        delay(pauseMs)
                        works.ask("mutation(\$m:Int,\$s:MediaListStatus,\$v:Int,\$c:Int){SaveMediaListEntry(mediaId:\$m,status:\$s,progressVolumes:\$v,progress:\$c){id}}", buildJsonObject { put("m", e.id); put("s", status); put("v", volumes); if (chapters > 0) put("c", chapters) }, token)
                    }
                    store.update { if (it.token != k.token) it else it.copy(sent = it.sent + (e.id to far), last = now()) }
                }
            }
            wrong?.let { throw it }
        } catch (e: AniListSignedOut) { store.update { if (it.token != k.token) it else it.copy(over = true) }; throw e }
    }

    private class There(val volumes: Int?, val chapters: Int?, val ended: Boolean, val status: String?, val progress: Int, val read: Int)
    private suspend fun there(ids: List<Int>, token: String): Map<Int, There> {
        val answer = works.ask("query(\$ids:[Int]){Page(perPage:50){media(id_in:\$ids,type:MANGA){id volumes chapters status mediaListEntry{status progress progressVolumes}}}}", buildJsonObject { put("ids", buildJsonArray { ids.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }) }, token)
        return media(answer).associate { o -> val m = o["mediaListEntry"] as? JsonObject; o.number("id")!!.toInt() to There(o.number("volumes")?.toInt(), o.number("chapters")?.toInt(), o.text("status") == "FINISHED", m?.text("status"), m?.number("progressVolumes")?.toInt() ?: 0, m?.number("progress")?.toInt() ?: 0) }
    }
    /** What to change there, if anything. What's finished there stays finished, and counts only go up. */
    private fun step(far: Far, t: There): Triple<String, Int, Int>? {
        val chapters = if (far.chapters == 0) 0 else maxOf(t.read, if (t.chapters != null && t.chapters > 0) minOf(far.chapters, t.chapters) else far.chapters); val more = chapters > t.read
        val volumes = maxOf(t.progress, if (t.volumes != null && t.volumes > 0) minOf(far.volumes, t.volumes) else far.volumes); val done = t.ended && (t.volumes != null && volumes >= t.volumes || t.chapters != null && t.chapters > 0 && chapters >= t.chapters)
        val status = when { t.status == "COMPLETED" -> return null; done -> "COMPLETED"; t.status == "REPEATING" -> "REPEATING"; volumes > t.progress || more || t.status == null || t.status == "PLANNING" -> "CURRENT"; else -> return null }
        return if (status == t.status && volumes == t.progress && !more) null else Triple(status, volumes, chapters)
    }

    private suspend fun link(w: Work): Link {
        val had = store.get().links[w.id]
        // Only a longer series can have got another part.
        if (had != null && (had.mine && had.entries.isEmpty() || had.asks || had.known >= w.known)) return had
        val whole = attempt { reads.whole(w) }.getOrDefault(w); val first = had?.entries?.firstOrNull()?.id ?: whole.anilist ?: found(whole)
        val new = if (first == null) Link(asks = true, known = w.known) else chain(first, whole, pauseMs).let { Link(it, asks = it.isEmpty(), mine = had?.mine == true, known = w.known) }
        store.update { it.copy(links = it.links + (w.id to new)) }; return new
    }
    /** The one series there that has just this name. */
    private suspend fun found(w: Work): Int? { val names = listOfNotNull(w.title, w.other).map(::plain).toSet(); return options(w, w.title).filter { e -> plain(e.title) in names }.singleOrNull()?.id }

    /** [first], and those that follow it for as long as we know more volumes than they have. */
    private suspend fun chain(first: Int, w: Work, pause: Long = 0): List<Entry> {
        val all = ArrayList<Entry>(); var at: Int? = first; var from = 1
        while (at != null && all.none { it.id == at } && all.size < 12) {
            delay(pause); val o = works.ask("query(\$id:Int){Media(id:\$id){id volumes status title{english romaji} relations{edges{relationType node{id type format}}}}}", buildJsonObject { put("id", at) })["Media"] as? JsonObject ?: break
            val e = entry(o)?.copy(from = from) ?: break; all += e
            if (w.print != Print.NOVEL || !e.ended || e.volumes == null || from + e.volumes > w.known) break
            from += e.volumes
            at = ((o["relations"] as? JsonObject)?.get("edges") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.text("relationType") == "SEQUEL" }.mapNotNull { it["node"] as? JsonObject }.filter { it.text("format") == "NOVEL" }.singleOrNull()?.number("id")?.toInt()
        }
        return all
    }
    private fun part(e: Entry, last: Double, chapters: Int): Far? {
        val n = floor(last).toInt() - e.from + 1; if (n < 0 || n == 0 && e.from > 1) return null
        val v = if (e.volumes != null && e.volumes > 0) minOf(n, e.volumes) else n; return Far(v, e.ended && e.volumes != null && v >= e.volumes, chapters)
    }

    /** What it could be, to choose from. */
    suspend fun options(w: Work, query: String): List<Entry> {
        val of = if (w.print == Print.MANGA) "format_not:NOVEL" else "format:NOVEL"
        return media(works.ask("query(\$q:String){Page(perPage:20){media(search:\$q,type:MANGA,$of,sort:SEARCH_MATCH){id volumes status title{english romaji}}}}", buildJsonObject { put("q", query.trim()) })).mapNotNull(::entry)
    }
    /** Your choice for [w]; null to leave it off. */
    suspend fun choose(w: Work, e: Entry?) { val new = Link(if (e == null) emptyList() else chain(e.id, w).ifEmpty { throw IOException("AniList doesn't know this one") }, mine = true, known = w.known); store.update { it.copy(links = it.links + (w.id to new)) }; request() }

    private fun media(answer: JsonObject) = ((answer["Page"] as? JsonObject)?.get("media") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.number("id") != null }
    private fun entry(o: JsonObject): Entry? { val t = o["title"] as? JsonObject; return Entry(o.number("id")?.toInt() ?: return null, t?.text("english") ?: t?.text("romaji") ?: return null, o.number("volumes")?.toInt(), o.text("status") == "FINISHED") }

    companion object { const val CLIENT = 62279; const val BACK = "mbbooks"; private const val HOUR = 3_600_000L; private const val QUIET_MS = 4_000L }
}
