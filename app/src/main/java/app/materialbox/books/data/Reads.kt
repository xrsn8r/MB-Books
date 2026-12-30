package app.materialbox.books.data

import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Named
import app.materialbox.books.details.Print
import app.materialbox.books.details.Work
import app.materialbox.books.details.Works
import app.materialbox.books.details.at
import app.materialbox.books.details.numberOf
import app.materialbox.books.details.plain
import app.materialbox.books.details.volume
import app.materialbox.books.details.workId
import app.materialbox.common.attempt
import java.io.File
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Which way pages turn. */
@Serializable
enum class Way(val title: String) { RIGHT("Right to left"), LEFT("Left to right"), STRIP("One long strip") }

/** The same series at a site that an extension knows, and how far you are with its chapters. */
@Serializable
data class Linked(val source: Long, val site: String, val url: String, val title: String, /** What the extension keeps for itself. */ val memo: JsonObject? = null, val read: Set<String> = emptySet(), /** The chapter you're in, and its page. */ val at: String? = null, val page: Int = 0, val opened: Long = 0) {
    /** The highest number you've read. */
    val top get() = read.mapNotNull { it.substringBefore('#').toDoubleOrNull() }.maxOrNull()
}

/** A manga or light novel you keep. Its volumes are books in the library. */
@Serializable
data class Followed(val work: Work, val shelf: ShelfKind = ShelfKind.WANT, val added: Long = 0, val opened: Long = 0, /** Null for what's usual where it's from. */ val way: Way? = null, /** The highest volume that was seen anywhere, for series nobody has counted. */ val most: Int = 0, /** When its details were looked up. */ val asked: Long = 0, val chapters: Linked? = null) {
    val turns get() = way ?: when (work.from) { "KR", "CN", "TW" -> Way.STRIP; else -> Way.RIGHT }
}

/** Your manga and light novels, apart from the other books. */
class Reads(dir: File, private val works: Works, private val library: Library, private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable data class All(val works: List<Followed> = emptyList())
    private val store = Store(File(dir, "works.json"), All.serializer(), All())
    val kept get() = store.value
    val damaged get() = store.damaged
    suspend fun load() = store.get().works

    fun start() { scope.launch { store.get(); library.books.filterNotNull().conflate().collect { follow(it) } } }

    /** What you open is what you're reading, and the last volume finishes a series that has ended. */
    private suspend fun follow(books: List<Book>) {
        val by = books.filter { it.info.code != null }.groupBy { it.info.workId }; if (by.isEmpty()) return
        store.update { a -> All(a.works.map { f -> val mine = by[f.work.id].orEmpty(); val at = mine.maxOfOrNull { it.opened } ?: 0; if (at <= f.opened) f else f.copy(opened = at, shelf = if (done(f, mine)) ShelfKind.FINISHED else ShelfKind.READING) }) }
    }
    private fun done(f: Followed, mine: List<Book>) = !f.work.running && f.work.known > 0 && mine.none { it.shelf == ShelfKind.READING } && mine.any { it.shelf == ShelfKind.FINISHED && it.info.volume!! >= f.work.known }

    /** Adds a series, or finds the one that's there. */
    suspend fun add(w: Work, shelf: ShelfKind = ShelfKind.WANT): Followed = store.update { a -> if (a.works.any { it.work.same(w) }) a else All(a.works + Followed(w, shelf, now(), asked = now())) }.works.first { it.work.same(w) }
    private suspend fun change(id: String, change: (Followed) -> Followed) { store.update { a -> All(a.works.map { if (it.work.id == id) change(it) else it }) } }
    suspend fun shelve(w: Work, shelf: ShelfKind) { val f = add(w, shelf); change(f.work.id) { it.copy(shelf = shelf) } }
    suspend fun way(id: String, way: Way) = change(id) { it.copy(way = way) }
    suspend fun link(id: String, l: Linked?) = change(id) { it.copy(chapters = l) }
    /** You're at [page] of a chapter. */
    suspend fun chapter(id: String, key: String, page: Int) = change(id) { f -> val t = now(); f.copy(chapters = f.chapters?.copy(at = key, page = page, opened = t), opened = t, shelf = if (f.shelf == ShelfKind.FINISHED && f.chapters?.read?.contains(key) == true) f.shelf else ShelfKind.READING) }
    /** Marks chapters as read or not. With the [last] one a series that has ended is finished. */
    suspend fun chapters(id: String, keys: Collection<String>, read: Boolean, last: Boolean = false) = change(id) { f ->
        val c = f.chapters ?: return@change f; val t = now()
        f.copy(chapters = c.copy(read = if (read) c.read + keys else c.read - keys.toSet(), at = c.at.takeIf { !read || it !in keys }, page = if (read && c.at in keys) 0 else c.page, opened = t), opened = t, shelf = if (read && last && !f.work.running) ShelfKind.FINISHED else if (read || c.read.size > keys.size) ShelfKind.READING else f.shelf)
    }
    suspend fun most(id: String, n: Int) = change(id) { if (n in it.most + 1..999) it.copy(most = n) else it }
    /** With all its volumes and their files. */
    suspend fun remove(id: String) { store.update { a -> All(a.works.filter { it.work.id != id }) }; library.merge { all -> all.filter { it.info.workId != id } } }

    /** Looks up everything about a series, and keeps it when it's yours. */
    suspend fun whole(w: Work): Work {
        val f = store.get().works.firstOrNull { it.work.same(w) }
        if (f != null && f.asked > 0 && now() - f.asked < (if (f.work.running) DAY else MONTH) && (f.work.print == Print.MANGA || f.work.tomes.isNotEmpty())) return f.work
        val new = works.whole(f?.work ?: w)
        // Its volumes are known by the name it has here.
        if (f != null) change(f.work.id) { it.copy(work = new.copy(id = f.work.id, anilist = new.anilist ?: f.work.anilist), asked = now()) }
        return if (f != null) new.copy(id = f.work.id) else new
    }

    /** Marks volumes as read up to and with [n], or [n] and those after it as not. */
    suspend fun seen(w: Work, n: Double, read: Boolean) {
        val f = add(w); val t = now()
        val all = if (read) (1..n.toInt()).map(Int::toDouble) + n + f.work.tomes.map { it.number }.filter { it < n } else emptyList()
        var mine = emptyList<Book>()
        library.merge { books ->
            val ids = all.distinct().map { f.work.info(it) }; val new = ids.filter { i -> books.none { it.id == i.key } }.map { Book(it.key, it, ShelfKind.FINISHED, t) }
            (books.map { b -> val v = b.info.volume; if (v == null || b.info.workId != f.work.id) b else if (read && v <= n) b.copy(shelf = ShelfKind.FINISHED) else if (!read && v >= n) b.copy(shelf = ShelfKind.WANT, readTo = 0, heardToMs = 0) else b } + new).also { l -> mine = l.filter { it.info.workId == f.work.id } }
        }
        change(f.work.id) { it.copy(shelf = if (done(it, mine)) ShelfKind.FINISHED else if (mine.any { b -> b.shelf != ShelfKind.WANT }) ShelfKind.READING else ShelfKind.WANT, opened = maxOf(t, mine.maxOfOrNull { b -> b.opened } ?: 0)) }
    }

    /** Which volume a file is, of a series that's yours from now on. */
    suspend fun place(name: String, series: String?, number: Double?, author: String?, print: Print): BookInfo {
        val said = Named.of(name); val title = series ?: said.series; val want = plain(title)
        if (said.chapter && number == null) return add(Work.mine(print, name.substringBeforeLast('.').replace('_', ' ').trim(), author).copy(volumes = 1)).work.info(1.0)
        fun fits(w: Work) = w.print == print && (plain(w.title) == want || w.other?.let(::plain) == want || w.tomes.any { t -> t.title?.let { plain(Named.of(it).series) } == want })
        val w = store.get().works.firstOrNull { fits(it.work) }?.work ?: attempt { works.search(print, title).firstOrNull(::fits)?.let { works.whole(it) } }.getOrNull() ?: Work.mine(print, title, author)
        val f = add(w); val n = number ?: f.work.numberOf(said) ?: 1.0
        most(f.work.id, n.toInt()); return f.work.info(n)
    }

    /** The volume of [info]'s series that a name means. */
    suspend fun number(info: BookInfo, name: Named): Double? = store.get().works.firstOrNull { it.work.id == info.workId }?.work?.numberOf(name) ?: name.number

    @Serializable data class Front(val at: Long = 0, val now: List<Work> = emptyList(), val all: List<Work> = emptyList())
    @Serializable data class Fronts(val by: Map<Print, Front> = emptyMap())
    private val fronts = Store(File(dir, "works-front.json"), Fronts.serializer(), Fronts())
    val front get() = fronts.value
    private val turn = Mutex()
    /** Asks for the popular lists again once a day. */
    suspend fun refresh(print: Print) = turn.withLock {
        val had = fronts.get().by[print]; if (had != null && now() - had.at < DAY) return@withLock
        attempt { works.front(print) }.onSuccess { (n, a) -> fronts.update { it.copy(by = it.by + (print to Front(now(), n, a))) } }
    }

    /** Takes over what other devices have. */
    suspend fun merge(new: List<Followed>, gone: Set<String>) {
        store.update { a -> val by = new.associateBy { it.work.id }; All(a.works.filter { it.work.id !in gone }.map { f -> by[f.work.id]?.let { n -> n.copy(work = if (n.work.tomes.isEmpty() && f.work.id == n.work.id) n.work.copy(tomes = f.work.tomes) else n.work, asked = f.asked) } ?: f } + new.filter { n -> a.works.none { it.work.id == n.work.id } }) }
    }

    companion object {
        private const val DAY = 86_400_000L; private const val MONTH = 30 * DAY

        /** You read it by chapters rather than by volumes. */
        fun byChapter(f: Followed?, mine: List<Book>): Boolean { val c = f?.chapters ?: return false; return c.opened >= (mine.maxOfOrNull { it.opened } ?: 0) && (c.opened > 0 || mine.none { it.here }) }

        /** How many volumes to show: all that are known, and one more of a series nobody has counted. */
        fun count(w: Work, f: Followed?, mine: List<Book>): Int { val have = maxOf(mine.maxOfOrNull { it.info.volume ?: 0.0 }?.toInt() ?: 0, f?.most ?: 0); return maxOf(w.known, if (w.known == 0 || w.running && have >= w.known) have + 1 else have) }

        /** The volume to go on with, or null when you're through. */
        fun current(w: Work, f: Followed?, mine: List<Book>): Double? {
            mine.filter { it.shelf == ShelfKind.READING }.maxByOrNull { it.opened }?.let { return it.info.volume }
            val last = mine.filter { it.shelf == ShelfKind.FINISHED }.maxOfOrNull { it.info.volume ?: 0.0 } ?: return w.tomes.firstOrNull()?.number ?: 1.0
            return w.tomes.firstOrNull { it.number > last }?.number ?: (floor(last) + 1).takeIf { it <= count(w, f, mine) }
        }

        /** After a volume you finished. */
        fun next(b: Book, works: List<Followed>, books: List<Book>): NextBook? {
            val f = works.firstOrNull { it.work.id == b.info.workId } ?: return null; val at = b.info.volume ?: return null; val mine = books.filter { it.info.workId == f.work.id }
            val n = f.work.tomes.firstOrNull { it.number > at }?.number ?: (floor(at) + 1).takeIf { it <= count(f.work, f, mine) } ?: return null
            val own = mine.firstOrNull { it.info.volume == n }; return NextBook(app.materialbox.books.details.InSeries(f.work.title, n), own?.info ?: f.work.info(n), own)
        }
    }
}
