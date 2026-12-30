package app.materialbox.books.data

import kotlinx.coroutines.Dispatchers
import app.materialbox.common.attempt
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.InSeries
import app.materialbox.books.details.Series
import app.materialbox.books.details.SeriesBook
import app.materialbox.books.details.SeriesFinder
import app.materialbox.books.details.seriesKey
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** The book after one you finished: [book] is yours already, or null. */
data class NextBook(val series: InSeries, val info: BookInfo, val book: Book?)

/** Finds the series of the books in your library, and keeps the lists of them for when there's no connection. */
class SeriesShelf(dir: File, private val finder: SeriesFinder, private val library: Library, private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable data class Listed(val at: Long, /** Null when nobody has a list. */ val series: Series? = null)
    @Serializable data class Kept(/** When each book was looked up. */ val asked: Map<String, Long> = emptyMap(), val lists: Map<String, Listed> = emptyMap(), /** Next books you didn't want. */ val passed: Set<String> = emptySet()) {
        fun of(s: InSeries, author: String?) = lists[seriesKey(s.name, author)]?.series
        fun of(b: Book) = b.series?.takeIf { it.known }?.let { of(it, b.info.author) }
    }
    private val store = Store(File(dir, "series.json"), Kept.serializer(), Kept())
    val kept get() = store.value
    private val turn = Mutex()

    fun start() { scope.launch(Dispatchers.Default) { store.get(); library.books.filterNotNull().map { all -> all.map { it.id }.toSet() }.distinctUntilChanged().conflate().collect { attempt { look() } } } }

    /** Looks up the books that weren't yet, a few at a time. Stops at the first sign of trouble, and goes on another time. */
    suspend fun look() = turn.withLock {
        val asked = store.get().asked
        val todo = library.load().filter { b -> b.info.code == null && b.series.open() && now() - (asked[b.id] ?: 0) > if (b.series == null) AGAIN else LATER }
        // Most are found at once. The others are asked for one by one, slowly, and nothing else waits for them.
        val rest = todo.chunked(20).flatMap { some -> val found = finder.find(some.map { it.info }); some.filter { b -> found[b.id]?.let { library.series(b.id, it); asked(b) } == null } }
        lists(); var more = false
        for (b in rest) { attempt { finder.said(b.info, quiet = true) }.getOrNull()?.let { library.series(b.id, it); more = true }; asked(b) }
        if (more) lists()
        val here = library.load().map { it.id }.toSet(); store.update { k -> k.copy(asked = k.asked.filterKeys { it in here }) }
    }

    private suspend fun asked(b: Book) { store.update { it.copy(asked = it.asked + (b.id to now())) } }
    private suspend fun lists() {
        for (g in library.load().filter { it.series?.known == true }.groupBy { seriesKey(it.series!!.name, it.info.author) }.values) {
            val b = g.firstOrNull { it.series!!.id != null } ?: g.first(); val list = list(b.series!!, b.info.author) ?: continue
            // The list may know more than was said about each book.
            for (x in library.load()) { val at = list.books.firstOrNull { it.info.key == x.id } ?: continue; if (x.series == null || !x.series.mine && x.series.number == null) library.series(x.id, b.series.copy(number = at.number, mine = false)) }
        }
    }

    /** Asked again now and then, as new books come out. What was there stays when that doesn't work. */
    suspend fun list(s: InSeries, author: String?): Series? {
        val key = seriesKey(s.name, author); val had = store.get().lists[key]
        if (had != null && now() - had.at < (if (had.series == null) WEEK else FORTNIGHT)) return had.series
        val new = attempt { finder.whole(s, author) }; if (new.isFailure) return had?.series
        val series = new.getOrNull() ?: had?.series
        // Covers found one by one stay found.
        val seen = had?.series?.books.orEmpty().associate { it.info.key to it.info.cover }
        suspend fun keep(s: Series?) = s.also { store.update { k -> k.copy(lists = k.lists + (key to Listed(now(), s))) } }
        val first = keep(series?.copy(books = series.books.map { b -> if (b.info.cover == null) b.copy(info = b.info.copy(cover = seen[b.info.key])) else b })) ?: return null
        if (first.books.none { it.info.cover == null }) return first
        return keep(first.copy(books = first.books.map { b -> if (b.info.cover == null && SeriesShelf.out(b)) b.copy(info = b.info.copy(cover = attempt { finder.cover(b.info) }.getOrNull())) else b }))
    }

    /** For a book that may not be yours. */
    suspend fun of(info: BookInfo): InSeries? {
        library.book(info.key)?.series?.let { s -> return s.takeIf { it.known } }
        store.get().lists.values.firstNotNullOfOrNull { l -> l.series?.let { s -> s.books.firstOrNull { it.info.key == info.key }?.let { InSeries(s.name, it.number) } } }?.let { return it }
        return attempt { finder.find(listOf(info))[info.key] }.getOrNull() ?: attempt { finder.said(info) }.getOrNull()
    }

    suspend fun pass(id: String) { store.update { it.copy(passed = it.passed + id) } }
    /** What you fill in yourself stays. */
    suspend fun set(id: String, name: String, number: Double?) { library.change(id) { it.copy(series = InSeries(name.trim(), number, mine = true)) } }
    /** Looks it up again. */
    suspend fun forget(id: String) { store.update { it.copy(asked = it.asked - id) }; library.change(id) { it.copy(series = null) }; scope.launch(Dispatchers.Default) { attempt { look() } } }

    companion object {
        private const val DAY = 86_400_000L; private const val WEEK = 7 * DAY; private const val FORTNIGHT = 14 * DAY; private const val AGAIN = 30 * DAY; private const val LATER = 90 * DAY
        private fun InSeries?.open() = this == null || !mine && id == null

        /** What to read after [b]: the next whole number that's out and that you haven't finished. */
        fun next(b: Book, books: List<Book>, kept: Kept?, today: LocalDate = LocalDate.now()): NextBook? {
            val s = b.series?.takeIf { it.known } ?: return null; val list = kept?.of(b)?.books
            val yours = books.filter { it.id != b.id && it.series?.known == true && seriesKey(it.series.name, it.info.author) == seriesKey(s.name, b.info.author) }
            val at = s.number ?: list?.firstOrNull { it.info.key == b.id }?.number
            val all: List<SeriesBook> = if (list == null) yours.map { SeriesBook(it.info, it.series!!.number) }.sortedBy { it.number ?: 1e9 } else list
            val after = if (at != null) all.filter { it.number != null && it.number > at } else all.dropWhile { it.info.key != b.id }.drop(1)
            val open = after.filter { x -> out(x, today) && books.none { it.id == x.info.key && it.shelf == ShelfKind.FINISHED } }
            val x = open.firstOrNull { it.number == null || it.number % 1 == 0.0 } ?: open.firstOrNull() ?: return null
            val own = books.firstOrNull { it.id == x.info.key }
            return NextBook(s.copy(number = x.number, mine = false), own?.info ?: x.info, own)
        }
        fun out(b: SeriesBook, today: LocalDate = LocalDate.now()) = b.out == null || b.out <= today.toString()

        /** For Home: after the last one you finished of each series, unless you're in another one of it. */
        fun nexts(books: List<Book>, kept: Kept?): List<NextBook> = books.filter { it.series?.known == true }.groupBy { seriesKey(it.series!!.name, it.info.author) }.values
            .filter { g -> g.none { it.shelf == ShelfKind.READING } }.mapNotNull { g -> g.filter { it.shelf == ShelfKind.FINISHED }.maxWithOrNull(compareBy({ it.series!!.number ?: -1.0 }, { it.opened })) }
            .sortedByDescending { it.opened }.mapNotNull { next(it, books, kept) }.filter { it.info.key !in kept?.passed.orEmpty() }.take(3)
    }
}
