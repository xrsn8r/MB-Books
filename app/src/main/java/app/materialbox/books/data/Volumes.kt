package app.materialbox.books.data

import app.materialbox.books.details.bookKey
import app.materialbox.books.details.plain

/** One book of a collection: [title] for the library, and [number] when the files say which one of a series it is. */
data class Volume(val title: String, val number: Int?, val files: List<TorBox.RemoteFile>, val series: String? = null, /** Which volume of a manga or light novel it is. */ val of: Double? = null) { val bytes get() = files.sumOf { it.size } }

/** Tells which files of a download are separate books, from their folders and names. When in doubt it's one book. */
object Volumes {
    private val PIECE = Regex("""\b(part|pt|cd|disc|disk|chapter|chap|ch|track|episode|ep|side|teil)\b[\s.#]*\d+(\s*(of|/)\s*\d+)?|\b\d+\s*of\s*\d+\b""", RegexOption.IGNORE_CASE)
    private val BRACKETS = Regex("""[(\[{][^)\]}]*[)\]}]""")
    private val NUMBER = Regex("""\b(?:book|vol|volume|season|no|bk|band)\b[\s.#]*0*(\d{1,3})\b""", RegexOption.IGNORE_CASE); private val FIRST = Regex("""^0*(\d{1,3})\b"""); private val LAST = Regex("""\b0*(\d{1,3})$""")
    /** Smaller files that differ only in their number are chapters. */
    private const val WHOLE_BOOK = 80_000_000L

    fun split(files: List<TorBox.RemoteFile>, audio: Boolean, author: String? = null): List<Volume> {
        val sorted = files.sortedWith(compareBy(Fetching.InOrder) { it.name })
        val groups = groups(sorted, 0, audio); if (groups.size < 2) return listOf(Volume("", null, sorted))
        return named(groups, author)
    }

    /** One book as far as the names tell, though it's called or as big as several. */
    fun unsure(files: List<TorBox.RemoteFile>) = files.size > 1 && (files.sumOf { it.size } > 1_600_000_000L || files.any { f -> SEVERAL.containsMatchIn(f.name.substringBeforeLast('/', "").replace('_', ' ')) })
    private val SEVERAL = Regex("""\b(series|collection|complete|trilogy|saga|box ?set|books|(books?|vols?|volumes?)\W*\d+\s*(-|–|to)\s*\d+)\b""", RegexOption.IGNORE_CASE)

    private fun groups(files: List<TorBox.RemoteFile>, depth: Int, audio: Boolean): List<Pair<String, List<TorBox.RemoteFile>>> {
        val (loose, inside) = files.partition { it.name.trim('/').split('/').size == depth + 1 }
        val folders = inside.groupBy { it.name.trim('/').split('/')[depth] }
        val apart = loose(loose, audio)
        // The one folder around everything.
        if (loose.isEmpty() && folders.size == 1) return groups(inside, depth + 1, audio).let { g -> if (g.size == 1) listOf(folders.keys.single() to g.single().second) else g }
        // "CD 1" and "CD 2" are pieces of a book.
        if (folders.keys.any { bare(it).none(Char::isLetter) }) return listOf("" to files)
        return folders.flatMap { (name, f) -> groups(f, depth + 1, audio).let { g -> if (g.size == 1) listOf(name to f) else g } } + apart
    }

    private fun loose(files: List<TorBox.RemoteFile>, audio: Boolean): List<Pair<String, List<TorBox.RemoteFile>>> {
        if (files.isEmpty()) return emptyList()
        val whole = listOf(stem(files.first()) to files)
        // The same book in two files, or in pieces.
        val by = files.groupBy { plain(bare(stem(it))) }
        if (by.size < 2 || by.keys.any { k -> k.none(Char::isLetter) }) return whole
        if (audio) {
            // Separate MP3 files are nearly always the chapters of one book. An M4B holds a whole one.
            if (files.any { !it.name.endsWith(".m4b", true) }) return whole
            if (by.keys.map { it.filter { c -> !c.isDigit() } }.distinct().size == 1 && by.values.any { v -> v.sumOf { it.size } < WHOLE_BOOK }) return whole
        }
        return by.values.map { (stem(it.first()).takeIf { _ -> it.size == 1 } ?: bare(stem(it.first()))) to it }
    }

    private fun stem(f: TorBox.RemoteFile) = f.name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ')
    private fun bare(name: String) = name.replace(PIECE, " ").replace(Regex("""[\s\-,.]+$"""), "").trim()

    private fun named(groups: List<Pair<String, List<TorBox.RemoteFile>>>, author: String?): List<Volume> {
        val names = groups.map { (n, _) -> n.replace('_', ' ').replace(BRACKETS, " ").replace(Regex("""\s+"""), " ").trim().ifEmpty { n } }
        val pieces = names.map { n -> n.split(Regex("""\s+[-–—]\s+|:\s+""")).map(String::trim).filter(String::isNotEmpty) }
        fun same(p: String) = plain(p).filter { !it.isDigit() }.trim()
        // What every book's name has is the series.
        val shared = pieces.map { p -> p.map(::same).toSet() }.reduce { a, b -> a intersect b }; val writer = plain(author.orEmpty())
        val series = pieces.first().firstOrNull { p -> same(p) in shared && plain(p) != writer }?.replace(Regex("""\b(complete|collection|box ?set|audiobooks?|(books?|vols?|volumes?|bk)\b[\s.#]*[\d\s\-–]*|\d+(\s*[-–]\s*\d+)?)(?=\W|$)""", RegexOption.IGNORE_CASE), " ")?.replace(Regex("""\s+"""), " ")?.trim(' ', ',', '-', '.', '#')?.takeIf { it.count(Char::isLetter) > 2 }
        return groups.mapIndexed { i, (whole, files) ->
            val own = pieces[i].filter { p -> same(p) !in shared && plain(p) != writer && same(p).let { it.isNotEmpty() && it !in setOf("book", "vol", "volume") } }
            val title = own.firstOrNull()?.replace(Regex("""^(?:(?:book|vol|volume|bk)\b[\s.#]*)?0*\d{1,3}[\s.,:)\-]+(?=\p{L})""", RegexOption.IGNORE_CASE), "")?.replace(Regex("""[,\s]+(?:book|vol|volume|bk)\b[\s.#]*\d{1,3}$""", RegexOption.IGNORE_CASE), "")?.trim()
            val number = (NUMBER.find(whole) ?: FIRST.find(names[i]) ?: pieces[i].firstNotNullOfOrNull { LAST.find(it) })?.groupValues?.get(1)?.toIntOrNull()
            Volume(title?.ifEmpty { null } ?: names[i], number, files, series)
        }.let { l -> if (l.all { it.number != null }) l.sortedBy { it.number } else l }
    }

    /** The one that's the book you were looking for, when that's clear. */
    fun wanted(all: List<Volume>, title: String): Volume? {
        fun name(t: String) = bookKey(t, null).substringBefore('/')
        val want = name(title)
        return all.singleOrNull { name(it.title) == want } ?: all.filter { " $want " in " ${plain(it.title)} " || it.files.any { f -> " $want " in " ${plain(stem(f))} " } }.let { hits ->
            // A series is often named after its first book.
            hits.singleOrNull() ?: if (hits.size == all.size) all.singleOrNull { it.number == 1 } else null
        }
    }
}
