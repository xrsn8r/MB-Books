package app.materialbox.books.sync

import app.materialbox.books.data.StartPage
import app.materialbox.books.data.AppStyle
import app.materialbox.books.data.Followed
import app.materialbox.books.data.Reads
import app.materialbox.books.details.InSeries
import app.materialbox.books.addons.Addons
import app.materialbox.books.addons.Installed
import app.materialbox.books.addons.Repository
import app.materialbox.books.ai.Picks
import app.materialbox.books.data.Book
import app.materialbox.books.data.Bookmark
import app.materialbox.books.data.Highlight
import app.materialbox.books.data.Languages
import app.materialbox.books.data.Library
import app.materialbox.books.data.Prefs
import app.materialbox.books.data.Reading
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.Store
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.data.scaled
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Source
import app.materialbox.common.Change
import app.materialbox.common.Changes
import app.materialbox.common.Id
import app.materialbox.common.Synced
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
private fun <T> JsonElement.read(of: KSerializer<T>): T? = runCatching { json.decodeFromJsonElement(of, this) }.getOrNull()
private fun List<Change>.gone() = filter { it.value == null }.mapTo(HashSet()) { it.id.key }

/**
 * The library: each book, how far you are in it, and what you marked. Which files are on a phone is its own business.
 * Places say how long the text or recording is they count in, so they fit another edition too.
 */
class SyncedBooks(private val library: Library, /** Books removed on another device. */ private val onGone: (Set<String>) -> Unit = {}) : Synced {
    @Serializable private data class Entry(val info: BookInfo, val shelf: ShelfKind = ShelfKind.WANT, val added: Long = 0, val speed: Float? = null)
    @Serializable internal data class Place(val read: Int = 0, val readOf: Int = 0, val heard: Long = 0, val heardOf: Long = 0, val opened: Long = 0, val listened: Boolean = false)
    @Serializable private data class Mark(val from: Int, val to: Int, val text: String, val of: Int = 0)
    @Serializable private data class Page(val place: Int, val of: Int = 0)

    override val kinds = setOf(BOOK, PLACE, MARK, PAGE, SERIES)

    override suspend fun entries(): Map<Id, JsonElement> = buildMap {
        for (b in library.load()) {
            put(Id(BOOK, b.id), json.encodeToJsonElement(Entry.serializer(), Entry(b.info, b.shelf, b.added, b.speed)))
            if (b.opened > 0 || b.readTo > 0 || b.heardToMs > 0) put(Id(PLACE, b.id), json.encodeToJsonElement(Place.serializer(), Place(b.readTo, b.textLength, b.heardToMs, b.audioLength, b.opened, b.listenedLast)))
            b.series?.let { put(Id(SERIES, b.id), json.encodeToJsonElement(InSeries.serializer(), it)) }
            for (h in b.highlights) put(Id(MARK, "${b.id}\n${h.at}"), json.encodeToJsonElement(Mark.serializer(), Mark(h.from, h.to, h.text, b.textLength)))
            for (p in b.bookmarks) put(Id(PAGE, "${b.id}\n${p.made}"), json.encodeToJsonElement(Page.serializer(), Page(p.place, b.textLength)))
        }
    }

    /** Finding the same words in another edition isn't a change. */
    override fun hash(id: Id, value: JsonElement) = when (id.kind) { MARK -> value.read(Mark.serializer())?.text.hashCode(); PAGE -> 1; else -> Changes.hash(value) }

    override suspend fun apply(changes: List<Change>) {
        val gone = library.merge { all ->
            val by = all.associateByTo(LinkedHashMap()) { it.id }
            // A book comes before what's in it.
            for (c in changes.sortedBy { ORDER.indexOf(it.id.kind) }) {
                val id = c.id.key.substringBefore('\n'); val at = c.id.key.substringAfter('\n', "").toLongOrNull(); val v = c.value; val b = by[id]
                if (c.id.kind == BOOK) { if (v == null) by -= id else v.read(Entry.serializer())?.let { e -> by[id] = (b ?: Book(id, e.info)).copy(info = e.info, shelf = e.shelf, added = e.added, speed = e.speed) }; continue }
                if (b == null) continue
                when (c.id.kind) {
                    PLACE -> v?.read(Place.serializer())?.let { p -> by[id] = b.counting(p.readOf).let { x ->
                        x.copy(readTo = scaled(p.read, p.readOf, x.textLength), heardToMs = scaled(p.heard, p.heardOf, x.audio?.lengthMs ?: p.heardOf), heardOf = x.audio?.lengthMs ?: p.heardOf, opened = p.opened, listenedLast = p.listened)
                    } }
                    SERIES -> { val s = v?.read(InSeries.serializer()); if (v == null || s != null) by[id] = b.copy(series = s) }
                    MARK -> { val m = v?.read(Mark.serializer()); if (at != null && (v == null || m != null)) by[id] = b.counting(m?.of ?: 0).let { x ->
                        x.copy(highlights = (x.highlights.filter { it.at != at } + listOfNotNull(m?.let { Highlight(scaled(it.from, it.of, x.textLength), scaled(it.to, it.of, x.textLength), it.text, at) })).sortedBy { it.from })
                    } }
                    PAGE -> { val p = v?.read(Page.serializer()); if (at != null && (v == null || p != null)) by[id] = b.counting(p?.of ?: 0).let { x ->
                        x.copy(bookmarks = (x.bookmarks.filter { it.made != at } + listOfNotNull(p?.let { Bookmark(scaled(it.place, it.of, x.textLength), at) })).sortedBy { it.place })
                    } }
                }
            }
            by.values.toList()
        }
        if (gone.isNotEmpty()) onGone(gone)
    }

    /** Without a text of its own, a book counts in the one that's read elsewhere. */
    private fun Book.counting(of: Int) = if (text == null && comic == null && of > 0) inEdition(of) else this

    internal companion object { const val BOOK = "book"; const val PLACE = "place"; const val MARK = "mark"; const val PAGE = "bookmark"; const val SERIES = "series"; private val ORDER = listOf(BOOK, PLACE, MARK, PAGE, SERIES) }
}

/** The manga and light novels you keep. Their volumes are books. Lists of volumes stay out: every device can look those up. */
class SyncedReads(private val reads: Reads) : Synced {
    override val kinds = setOf("work")
    override suspend fun entries() = reads.load().associate { Id("work", it.work.id) to json.encodeToJsonElement(Followed.serializer(), it.copy(work = it.work.copy(tomes = emptyList()), asked = 0)) }
    override suspend fun apply(changes: List<Change>) = reads.merge(changes.mapNotNull { it.value?.read(Followed.serializer()) }, changes.gone())
}

/** Where copies come from: the repositories, and the addons with what you filled in for them. */
class SyncedAddons(private val addons: Addons) : Synced {
    @Serializable private data class Entry(val addon: Installed, val settings: Map<String, String>? = null)
    override val kinds = setOf("addon", "repository")

    override suspend fun entries() = entries(settings = true)
    /** [settings] can hold passwords. */
    suspend fun entries(settings: Boolean): Map<Id, JsonElement> = buildMap {
        val all = addons.load()
        all.repos.forEach { put(Id("repository", it.url), json.encodeToJsonElement(Repository.serializer(), it)) }
        all.books.forEach { put(Id("addon", it.addon.id), json.encodeToJsonElement(Entry.serializer(), Entry(it, if (settings) addons.filledIn(it.addon.id).toSortedMap() else null))) }
    }
    override suspend fun apply(changes: List<Change>) {
        val (a, r) = changes.partition { it.id.kind == "addon" }
        if (r.isNotEmpty()) addons.mergeRepos(r.mapNotNull { it.value?.read(Repository.serializer()) }, r.gone())
        if (a.isNotEmpty()) addons.merge(a.mapNotNull { it.value?.read(Entry.serializer()) }.map { it.addon to it.settings }, a.gone())
    }
}

/** Suggestions that were turned down, so no device brings them up again. */
class SyncedDeclined(private val picks: Picks) : Synced {
    override val kinds = setOf("declined")
    override suspend fun entries() = picks.kept.value?.declined.orEmpty().associate { Id("declined", it) to JsonPrimitive(true) }
    override suspend fun apply(changes: List<Change>) = picks.mergeDeclined(changes.filter { it.value != null }.map { it.id.key }, changes.gone())
}

/** Settings that fit every device. Downloading on Wi-Fi, the TorBox sign-in and the OpenRouter key aren't here; that last one goes with [KeySync]. */
class SyncedSettings(private val prefs: Store<Prefs>) : Synced {
    private class One<T>(val of: KSerializer<T>, val get: (Prefs) -> T?, val set: Prefs.(T) -> Prefs) {
        fun write(p: Prefs) = get(p)?.let { json.encodeToJsonElement(of, it) }
        fun take(p: Prefs, v: JsonElement) = v.read(of)?.let { p.set(it) } ?: p
    }
    private val all: Map<String, One<*>> = mapOf(
        "style" to One(AppStyle.serializer(), { it.style }) { copy(style = it) },
        "start" to One(StartPage.serializer(), { it.start }) { copy(start = it) },
        "theme" to One(ThemeMode.serializer(), { it.theme }) { copy(theme = it) },
        "pureBlack" to One(Boolean.serializer(), { it.pureBlack }) { copy(pureBlack = it) },
        "sources" to One(ListSerializer(Source.serializer()), { it.sources }) { s -> copy(sources = s.distinct()) },
        "reading" to One(Reading.serializer(), { it.reading }) { r -> copy(reading = r.copy(size = r.size.coerceIn(12, 40), spacing = r.spacing.coerceIn(1f, 2.5f))) },
        "speed" to One(Float.serializer(), { it.speed }) { copy(speed = it.coerceIn(0.5f, 3.5f)) },
        "likes" to One(String.serializer(), { it.likes }) { copy(likes = it.take(400)) },
        "aiFamily" to One(Boolean.serializer(), { it.aiFamily }) { copy(aiFamily = it) },
        "aiAuto" to One(Boolean.serializer(), { it.aiAuto }) { copy(aiAuto = it) },
        "languages" to One(Languages.serializer(), { it.languages }) { copy(languages = it) },
        GOOGLE to One(String.serializer(), { it.googleKey }) { copy(googleKey = it) },
    )
    override val kinds = setOf("setting")
    override fun knows(id: Id) = id.key in all
    override fun removes(id: Id) = id.key == GOOGLE
    override suspend fun entries(): Map<Id, JsonElement> { val p = prefs.get(); return all.mapNotNull { (name, one) -> one.write(p)?.let { Id("setting", name) to it } }.toMap() }
    override suspend fun apply(changes: List<Change>) { prefs.update { p -> changes.fold(p) { now, c -> val v = c.value; if (v != null) all[c.id.key]?.take(now, v) ?: now else if (c.id.key == GOOGLE) now.copy(googleKey = null) else now } } }

    internal companion object { const val GOOGLE = "googleKey" }
}
