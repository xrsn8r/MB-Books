package app.materialbox.books.manga

import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateMapOf
import app.materialbox.books.data.Followed
import app.materialbox.books.data.Linked
import app.materialbox.books.data.Reads
import app.materialbox.books.data.Store
import app.materialbox.books.details.Print
import app.materialbox.books.details.Work
import app.materialbox.books.details.numberText
import app.materialbox.books.details.plain
import app.materialbox.books.novels.OnlineText
import app.materialbox.books.novels.PluginSource
import app.materialbox.books.novels.Plugins
import app.materialbox.books.text.Comic
import app.materialbox.common.attempt
import eu.kanade.tachiyomi.network.interceptor.ChallengeException
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** One chapter at a site. [key] is what it's remembered by: its number, so it's the same one at another site. */
@Serializable
data class Chapter(val key: String, val url: String, val name: String, val number: Double? = null, val out: Long = 0, /** Who translated it. */ val by: String? = null, val memo: JsonObject? = null, /** The site only shows it to some. */ val locked: Boolean = false) {
    /** Short, for a button. */
    val label get() = number?.let { "chapter ${numberText(it)}" } ?: name
}

/** A series an extension or plugin found. */
class Candidate(val source: Source, val manga: SManga, /** It has just the same name. */ val exact: Boolean)
class Search(val found: List<Candidate>, /** What went wrong, by site. */ val problems: Map<String, Throwable>)

/** Chapters of manga from the sites that extensions know, and those of light novels from the sites of plugins. */
class Chapters(dir: File, private val cache: File, private val extensions: Extensions, private val plugins: Plugins, private val reads: Reads, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable data class Listed(val source: Long, val url: String, val asked: Long, val all: List<Chapter>)
    @Serializable data class All(val by: Map<String, Listed> = emptyMap())
    private val store = Store(File(dir, "chapters.json"), All.serializer(), All())
    val state: StateFlow<All?> get() = store.value
    suspend fun load() = store.get()

    /** Asks every site at once. Those with just this name come first, then in the order of your extensions. */
    suspend fun search(w: Work, query: String? = null): Search = coroutineScope {
        val names = listOfNotNull(w.title, w.other).map(::plain).filter { it.isNotEmpty() }.toSet(); val wrong = LinkedHashMap<String, Throwable>()
        // Each plugin has an engine to itself while it searches, so not all of them at once.
        val turns = Semaphore(if (w.print == Print.NOVEL) 4 else 100)
        val all = (if (w.print == Print.NOVEL) plugins.sources() else extensions.each().flatMap { (e, r) -> r.exceptionOrNull()?.let { wrong[e.name] = it.told() }; r.getOrDefault(emptyList()) }).map { s ->
            async(Dispatchers.IO) {
                s to attempt {
                    turns.withPermit { withTimeoutOrNull(60.seconds) {
                        for (q in if (query != null) listOf(query) else listOfNotNull(w.title, w.other).distinct()) s.getSearchManga(1, q, s.getFilterList()).mangas.takeIf { it.isNotEmpty() }?.let { return@withTimeoutOrNull it }
                        emptyList()
                    } } ?: throw IOException("It took too long to answer")
                }
            }
        }.awaitAll()
        val found = all.flatMap { (s, r) -> r.exceptionOrNull()?.let { wrong[s.name] = it.told() }; r.getOrDefault(emptyList()).take(12).map { m -> Candidate(s, m, (listOf(m.title) + m.altTitles).any { plain(it) in names }) } }
        Search(found.sortedByDescending { it.exact }, wrong)
    }

    /** From now on [w]'s chapters come from there. What you've read stays read. */
    suspend fun link(w: Work, c: Candidate): Followed {
        val f = reads.add(w); val old = f.chapters
        reads.link(f.work.id, Linked(c.source.id, c.source.name, c.manga.url, c.manga.title, c.manga.memo.takeIf { it.isNotEmpty() }, old?.read.orEmpty(), old?.at, 0, old?.opened ?: 0)); return f
    }

    /** Gets the list of chapters again when it's older than an hour, or at once. */
    suspend fun refresh(f: Followed, force: Boolean = false): List<Chapter> {
        val l = f.chapters ?: return emptyList(); val had = store.get().by[f.work.id]?.takeIf { it.source == l.source && it.url == l.url }
        if (had != null && !force && now() - had.asked in 0..HOUR) return had.all
        val all = told { val s = source(l); if (s is PluginSource) s.chapters(l.url) else withContext(Dispatchers.IO) { order(s.getMangaUpdate(manga(l), had?.all.orEmpty().map(::chapter), fetchDetails = false, fetchChapters = true).chapters()) } }
        store.update { it.copy(by = it.by + (f.work.id to Listed(l.source, l.url, now(), all))) }; return all
    }
    suspend fun forget(id: String) { store.update { it.copy(by = it.by - id) } }

    private suspend fun source(l: Linked) = plugins.source(l.source) ?: extensions.source(l.source) ?: throw IOException("Add or turn on the extension or plugin for ${l.site} first")
    private fun manga(l: Linked) = SManga.create().apply { url = l.url; title = l.title; l.memo?.let { memo = it } }
    @Suppress("DEPRECATION")
    private fun chapter(c: Chapter) = SChapter.create().apply { url = c.url; name = c.name; date_upload = c.out; scanlator = c.by; c.number?.let { number = numberText(it); chapter_number = it.toFloat() }; c.memo?.let { memo = it } }

    /** The pages of a chapter. They're kept for a while, so going back doesn't load them again. */
    suspend fun open(l: Linked, c: Chapter): OnlinePages = told {
        val s = source(l) as? HttpSource ?: throw IOException("${l.site} has no pages to show")
        withContext(Dispatchers.IO) {
            val pages = s.getPageList(chapter(c)); if (pages.isEmpty()) throw IOException(if (c.locked) "${l.site} only shows this chapter to some" else "There are no pages in this chapter")
            OnlinePages(s, pages, room(l, c))
        }
    }
    /** The text of a chapter, with its pictures. It's kept as well, and [ahead] of time it doesn't have to be loaded once you get there. */
    suspend fun read(l: Linked, c: Chapter, ahead: Boolean = false): OnlineText = told {
        val s = source(l) as? PluginSource ?: throw IOException("${l.site} has no text to show"); val dir = withContext(Dispatchers.IO) { room(l, c) }
        val turn = synchronized(reading) { reading.getOrPut(dir.name) { Mutex() } }
        turn.withLock { OnlineText.load(s, c, dir) }.also { if (!ahead) synchronized(reading) { reading.clear() } }
    }
    private val reading = HashMap<String, Mutex>()
    private fun room(l: Linked, c: Chapter): File {
        val home = File(cache, "chapters"); val dir = File(home, MessageDigest.getInstance("SHA-256").digest("${l.source} ${c.url}".toByteArray()).take(16).joinToString("") { "%02x".format(it) }).apply { mkdirs(); setLastModified(now()) }
        trim(home, dir); return dir
    }
    /** The ones opened longest ago go first. */
    private fun trim(home: File, but: File) {
        var room = MOST; for (d in home.listFiles().orEmpty().sortedByDescending { it.lastModified() }) { room -= d.listFiles().orEmpty().sumOf { it.length() }; if (room < 0 && d != but) d.deleteRecursively() }
    }

    companion object {
        private const val HOUR = 3_600_000L; private const val MOST = 400L * 1024 * 1024

        /** The one to go on with: where you stopped, or the first after the last you read. Null when you're through. */
        fun current(l: Linked, all: List<Chapter>): Chapter? {
            all.firstOrNull { it.key == l.at && it.key !in l.read }?.let { return it }
            val last = all.indexOfLast { it.key in l.read }; return if (last < 0) all.firstOrNull() else all.getOrNull(last + 1)
        }
        fun after(all: List<Chapter>, key: String) = all.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.let { all.getOrNull(it + 1) }

        /** In reading order, and only once when several groups translated the same one. */
        @Suppress("DEPRECATION")
        internal fun order(given: List<SChapter>): List<Chapter> {
            val all = given.map { c ->
                val n = c.number?.toDoubleOrNull() ?: c.chapter_number.takeIf { it >= 0 }?.toString()?.toDouble() ?: number(c.name)
                Chapter("", c.url, c.name.trim().ifEmpty { n?.let { "Chapter ${numberText(it)}" } ?: "Chapter" }, n, c.date_upload, (c.scanlators.joinToString(", ").ifEmpty { c.scanlator })?.trim()?.ifEmpty { null }, c.memo.takeIf { it.isNotEmpty() }, c.contentAccess.let { it is SChapter.ContentAccess.Locked || it is SChapter.ContentAccess.Scheduled })
            }
            // Sites list the newest first, but not all of them.
            val first = all.firstNotNullOfOrNull { it.number }; val last = all.asReversed().firstNotNullOfOrNull { it.number }
            val up = if (first != null && last != null && first < last) all else all.reversed()
            val by = HashMap<Double, MutableList<Chapter>>(); val once = ArrayList<Chapter>()
            for (c in up) {
                val same = c.number?.let { by.getOrPut(it) { ArrayList() } }
                // The same number from the same people is another one, like the first of a new season.
                if (same != null && same.isNotEmpty() && c.by != null && same.none { it.by == null || it.by == c.by }) { if (same.last().locked && !c.locked) { once[once.indexOf(same.last())] = c; same[same.lastIndex] = c }; continue }
                same?.add(c); once += c
            }
            val alone = once.groupingBy { it.number }.eachCount(); val known = once.all { it.number != null && alone[it.number] == 1 }
            return (if (known) once.sortedBy { it.number } else once).map { c -> c.copy(key = when { c.number == null -> "#${c.url}"; alone[c.number] == 1 -> numberText(c.number); else -> "${numberText(c.number)}#${c.url}" }) }.distinctBy { it.key }
        }
        /** What number a name says. */
        internal fun number(name: String): Double? {
            val s = name.lowercase().replace(',', '.')
            return (SAID.find(s) ?: VOLUME.replace(s, " ").let { ANY.find(it) })?.groupValues?.get(1)?.toDoubleOrNull()
        }
        private val SAID = Regex("""(?:\bch(?:ap(?:ter)?)?|\bep(?:isode)?|#)[. ]*(\d+(?:\.\d+)?)"""); private val VOLUME = Regex("""\b(?:vol(?:ume)?|season|v|s)[. ]*\d+(?:\.\d+)?"""); private val ANY = Regex("""(\d+(?:\.\d+)?)""")
    }
}

/** Extensions and plugins can fail in every way there is: this gives words for the screen. */
internal suspend fun <T> told(work: suspend () -> T): T = attempt { work() }.getOrElse { throw it.told() }
internal fun Throwable.told(): Throwable = generateSequence(this) { it.cause }.take(6).firstOrNull { it is ChallengeException } ?: when (this) {
    is java.net.UnknownHostException, is java.net.ConnectException -> IOException("The site can't be reached", this)
    is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> IOException("The site took too long to answer", this)
    is IOException -> if ("authenticate with proxy" in message.orEmpty() || "CONNECT: 407" in message.orEmpty()) IOException("This extension goes its own way, which isn't through your server", this)
        else if (message.isNullOrBlank()) IOException("The site didn't answer", this) else this
    is LinkageError -> IOException("This extension needs something MB Books doesn't have", this)
    else -> IOException(message?.takeIf { it.isNotBlank() && it.length < 160 } ?: "The extension couldn't read the site", this)
}

/** The pages of a chapter at a site, loaded when they're needed. How large they are is only known then. */
class OnlinePages(private val source: HttpSource, private val pages: List<Page>, private val dir: File) : Leaves {
    private val sizes = mutableStateMapOf<Int, Comic.Page>(); private val turns = List(pages.size) { Mutex() }
    override val size get() = pages.size
    override fun page(i: Int) = sizes[i]
    override suspend fun ready(i: Int) = turns[i].withLock { if (sizes[i] == null) { val p = told { withContext(Dispatchers.IO) { get(i) } }; sizes[i] = p } }

    private suspend fun get(i: Int): Comic.Page {
        val f = File(dir, "$i"); measure(f)?.let { return it }
        val p = pages[i]; if (p.imageUrl == null) p.imageUrl = source.getImageUrl(p)
        val half = File(dir, "$i.half")
        source.getImage(p).use { r -> half.outputStream().use { o -> r.body.byteStream().copyTo(o) } }
        val m = measure(half); if (m == null) { half.delete(); throw IOException("This page isn't a picture") }
        half.renameTo(f); return m
    }
    private fun measure(f: File): Comic.Page? { if (!f.exists()) return null; val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o); return if (o.outWidth > 0 && o.outHeight > 0) Comic.Page(f.name, o.outWidth, o.outHeight) else null }
    override fun picture(i: Int, width: Int, height: Int) = Comic.picture(File(dir, "$i").readBytes(), sizes.getValue(i), width, height)
    override fun close() {}
}

/** What the reader turns: the pages of a file, or of a chapter at a site. */
interface Leaves : java.io.Closeable {
    val size: Int
    /** Null as long as nobody knows how large it is. */ fun page(i: Int): Comic.Page?
    suspend fun ready(i: Int)
    fun picture(i: Int, width: Int, height: Int): List<android.graphics.Bitmap>
}
class FilePages(private val comic: Comic) : Leaves {
    init { comic.pages }
    override val size get() = comic.pages.size
    override fun page(i: Int) = comic.pages[i]
    override suspend fun ready(i: Int) {}
    override fun picture(i: Int, width: Int, height: Int) = comic.picture(i, width, height)
    override fun close() = comic.close()
}
