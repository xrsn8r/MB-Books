package app.materialbox.books.data

import app.materialbox.books.details.InSeries
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.jsonArray
import app.materialbox.books.details.BookInfo
import app.materialbox.books.text.Chapter
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
enum class ShelfKind(val title: String) { READING("Reading"), WANT("Want to"), FINISHED("Finished") }

/** The text of a book, on this phone. */
@Serializable
data class TextCopy(val file: String, val from: String, val bytes: Long, val chapters: List<Chapter>) { val length get() = chapters.lastOrNull()?.to ?: 0 }

@Serializable
data class AudioPart(val file: String, val title: String?, val lengthMs: Long)
/** A chapter of an audiobook. [startMs] counts from the start of the whole book, whatever files it's in. */
@Serializable
data class AudioChapter(val title: String, val startMs: Long, val endMs: Long)
@Serializable
data class AudioCopy(val parts: List<AudioPart>, val from: String, val bytes: Long, val chapters: List<AudioChapter>) {
    val lengthMs get() = parts.sumOf { it.lengthMs }
    fun chapterAt(ms: Long) = chapters.indexOfLast { it.startMs <= ms }.coerceAtLeast(0)
    /** The file that holds [ms], and where in it. */
    fun find(ms: Long): Pair<Int, Long> { var left = ms.coerceAtLeast(0); parts.forEachIndexed { i, p -> if (left < p.lengthMs || i == parts.lastIndex) return i to minOf(left, p.lengthMs); left -= p.lengthMs }; return 0 to 0 }
    fun startOf(part: Int) = parts.take(part).sumOf { it.lengthMs }
}

/** The pages of a manga, on this phone. */
@Serializable
data class ComicCopy(val file: String, val from: String, val bytes: Long, val pages: Int)

@Serializable
data class Highlight(val from: Int, val to: Int, val text: String, val at: Long)

/** A page to come back to. [made] is its name on every device. */
@Serializable
data class Bookmark(val place: Int, val made: Long = System.currentTimeMillis())
/** Up to 0.5.0, only the place was kept. */
private object Bookmarks : JsonTransformingSerializer<List<Bookmark>>(ListSerializer(Bookmark.serializer())) {
    override fun transformDeserialize(element: JsonElement) = JsonArray(element.jsonArray.map { if (it is JsonPrimitive) JsonObject(mapOf("place" to it, "made" to it)) else it })
}

@Serializable
data class Book(
    val id: String, val info: BookInfo, val shelf: ShelfKind = ShelfKind.WANT, val added: Long = 0,
    val text: TextCopy? = null, val audio: AudioCopy? = null, /** Taken from the file, when nobody else has one. */ val ownCover: String? = null,
    /** How far you've read, in letters. */ val readTo: Int = 0, /** How far you've listened, in the whole book. */ val heardToMs: Long = 0,
    val opened: Long = 0, /** Whether you listened last, instead of reading. */ val listenedLast: Boolean = false,
    val highlights: List<Highlight> = emptyList(), @Serializable(with = Bookmarks::class) val bookmarks: List<Bookmark> = emptyList(), val speed: Float? = null,
    /** How long the text and the audiobook are that the places above count in, for when they aren't on this phone. */ val readOf: Int = 0, val heardOf: Long = 0, val series: InSeries? = null, /** Places in it count pages instead of letters. */ val comic: ComicCopy? = null,
) {
    val readPart get() = textLength.takeIf { it > 0 }?.let { (readTo.toFloat() / it).coerceIn(0f, 1f) }
    val heardPart get() = audioLength.takeIf { it > 0 }?.let { (heardToMs.toFloat() / it).coerceIn(0f, 1f) }
    val textLength get() = text?.length ?: comic?.pages ?: readOf
    val audioLength get() = audio?.lengthMs ?: heardOf

    /** The same places in another edition, which has [length] letters. */
    fun inEdition(length: Int): Book {
        val of = textLength; if (length <= 0 || of == length) return copy(readOf = length.coerceAtLeast(0))
        return copy(readTo = scaled(readTo, of, length), highlights = highlights.map { it.copy(from = scaled(it.from, of, length), to = scaled(it.to, of, length)) }, bookmarks = bookmarks.map { it.copy(place = scaled(it.place, of, length)) }, readOf = length)
    }
    /** The same place in another recording, which takes [length]. */
    fun inRecording(length: Long) = copy(heardToMs = scaled(heardToMs, audioLength, length), heardOf = length)

    /** How far you are, in whichever way you used last. */
    val part get() = (if (listenedLast) heardPart ?: readPart else readPart ?: heardPart) ?: 0f
    /** Where listening goes on: from the start again, once it's finished. */
    fun goOnMs() = heardToMs.takeIf { it < (audio?.lengthMs ?: 0) - 5_000 } ?: 0
    val here get() = text != null || audio != null || comic != null
    val readChapter get() = text?.chapters?.let { c -> c.getOrNull(c.indexOfLast { it.from <= readTo }.coerceAtLeast(0)) }
    val heardChapter get() = audio?.let { it.chapters.getOrNull(it.chapterAt(heardToMs)) }
    val cover get() = info.cover ?: ownCover ?: info.square
    val square get() = info.square ?: cover
}

/** Your books. Their files are in [files], one folder a book. */
class Library(dir: File, scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    val files = File(dir, "books")
    @Serializable private data class All(val books: List<Book> = emptyList())
    private val store = Store(File(dir, "library.json"), All.serializer(), All())
    /** Null until it was read. */
    val books: StateFlow<List<Book>?> = store.value.map { it?.books }.stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun load() = store.get().books

    /** For when the app starts: clears what a download left when the app was closed halfway, and puts back what it hadn't replaced yet. */
    suspend fun tidy() = withContext(Dispatchers.IO) {
        files.listFiles().orEmpty().flatMap { it.listFiles().orEmpty().toList() }.forEach { f ->
            if (f.name.endsWith(".old")) { val at = File(f.path.removeSuffix(".old")); if (at.exists()) f.deleteRecursively() else f.renameTo(at) } else if (f.name.endsWith(".new")) f.deleteRecursively()
        }
    }
    suspend fun book(id: String) = store.get().books.firstOrNull { it.id == id }

    /** Adds a book, or finds the one that's already there. */
    suspend fun add(info: BookInfo, shelf: ShelfKind = ShelfKind.WANT, series: InSeries? = null): Book {
        val id = info.key
        return store.update { a -> if (a.books.any { it.id == id }) a else All(a.books + Book(id, info, shelf, now(), series = series)) }.books.first { it.id == id }
    }

    suspend fun change(id: String, change: (Book) -> Book) { store.update { a -> All(a.books.map { if (it.id == id) change(it) else it }) } }

    /** Doesn't replace what you filled in yourself, or what somebody knew for sure. */
    suspend fun series(id: String, s: InSeries) = change(id) { b -> val had = b.series; if (had == null || !had.mine && (s.id != null || had.number == null)) b.copy(series = s) else b }

    /** [place] is the first letter on the page, and [seen] the last. */
    suspend fun read(id: String, place: Int, seen: Int = place) = change(id) { b -> moved(b.copy(readTo = place, opened = now(), listenedLast = false), b.text?.let { seen >= it.length - END_LETTERS } ?: b.comic?.let { seen >= it.pages - 1 } ?: false) }
    suspend fun heard(id: String, ms: Long) = change(id) { b -> moved(b.copy(heardToMs = ms, opened = now(), listenedLast = true), b.audio?.let { ms >= it.lengthMs - END_MS } == true) }
    /** Opening a book you wanted to read makes it one you're reading, and its last page finishes it. */
    private fun moved(b: Book, atEnd: Boolean) = b.copy(shelf = if (atEnd) ShelfKind.FINISHED else ShelfKind.READING)

    /** Deletes the files of one way, and keeps the book with how far you were. */
    suspend fun removeFiles(id: String, audio: Boolean) {
        change(id) { if (audio) it.copy(audio = null, heardOf = it.audioLength) else it.copy(text = null, comic = null, readOf = it.textLength) }
        withContext(Dispatchers.IO) { folder(id, audio).deleteRecursively() }
    }
    suspend fun remove(id: String) { merge { all -> all.filter { it.id != id } } }

    /** Changes the whole library at once. The files of books that are gone go too; their ids come back. */
    suspend fun merge(change: (List<Book>) -> List<Book>): Set<String> {
        var gone = emptySet<String>()
        store.update { a -> All(change(a.books)).also { new -> gone = a.books.map { it.id }.toSet() - new.books.map { it.id }.toSet() } }
        withContext(Dispatchers.IO) { gone.forEach { File(files, folderName(it)).deleteRecursively() } }
        return gone
    }
    /** The file couldn't be read, so what's here isn't everything. */
    val damaged get() = store.damaged

    fun folder(id: String, audio: Boolean) = File(File(files, folderName(id)), if (audio) "audio" else "text")
    fun file(id: String, audio: Boolean, name: String) = File(folder(id, audio), name)
    fun coverFile(id: String) = File(File(files, folderName(id)), "cover")

    private companion object {
        const val END_LETTERS = 400; const val END_MS = 20_000L
        fun folderName(id: String) = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}

internal fun scaled(n: Int, of: Int, to: Int): Int = scaled(n.toLong(), of.toLong(), to.toLong()).toInt()
internal fun scaled(n: Long, of: Long, to: Long): Long = if (of <= 0 || of == to) (if (to > 0) n.coerceAtMost(to) else n) else (n.toDouble() * to / of).toLong().coerceIn(0, to)

/**
 * Finds the same place in the other way of having a book: the chapter with the same name or number, and as far into it.
 * Without chapters that match, as far into the whole book.
 */
object SamePlace {
    fun inAudio(place: Int, text: TextCopy, audio: AudioCopy): Long {
        val c = text.chapters.indexOfLast { it.from <= place }.coerceAtLeast(0); val chapter = text.chapters.getOrNull(c) ?: return 0
        val other = match(c, text.chapters.map { it.title }, audio.chapters.map { it.title })?.let(audio.chapters::get)
            ?: return (audio.lengthMs * (place.toDouble() / maxOf(text.length, 1))).toLong()
        return other.startMs + ((other.endMs - other.startMs) * part(place - chapter.from, chapter.to - chapter.from)).toLong()
    }
    fun inText(ms: Long, text: TextCopy, audio: AudioCopy): Int {
        val c = audio.chapterAt(ms); val chapter = audio.chapters.getOrNull(c) ?: return 0
        val other = match(c, audio.chapters.map { it.title }, text.chapters.map { it.title })?.let(text.chapters::get)
            ?: return (text.length * (ms.toDouble() / maxOf(audio.lengthMs, 1))).toInt()
        return other.from + ((other.to - other.from) * part(ms - chapter.startMs, chapter.endMs - chapter.startMs)).toInt()
    }
    private fun part(n: Number, of: Number) = if (of.toDouble() <= 0) 0.0 else (n.toDouble() / of.toDouble()).coerceIn(0.0, 0.999)

    internal fun match(index: Int, mine: List<String>, theirs: List<String>): Int? {
        val name = mine.getOrNull(index) ?: return null
        val bare = bare(name)
        if (bare.isNotEmpty()) theirs.indices.filter { bare(theirs[it]) == bare }.singleOrNull()?.let { return it }
        // Numbers can start over in a second part, so they only count when each comes once on both sides.
        val n = number(name) ?: return null
        if (mine.count { number(it) == n } != 1) return null
        return theirs.indices.filter { number(theirs[it]) == n }.singleOrNull()
    }
    private fun bare(t: String) = t.lowercase().replace(Regex("""^(chapter|part)?\s*([0-9]+|[ivxl]+)?\s*[.:\-–—]*\s+""", RegexOption.IGNORE_CASE), "").trim().takeIf { it.any(Char::isLetter) && number(it) == null && it != "chapter" }.orEmpty()
    private val WORDS = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty".split(' ')
    internal fun number(t: String): Int? {
        val s = t.lowercase().trim()
        val word = Regex("""^(?:chapter\s+)?([0-9]{1,3}|[ivxl]+|[a-z]+)\b""").find(s)?.groupValues?.get(1) ?: return null
        word.toIntOrNull()?.let { return it }
        WORDS.indexOf(word).takeIf { it >= 0 }?.let { return it + 1 }
        // "I" on its own could be a word, so it has to be all there is, or follow "chapter".
        if (word.any { it !in "ivxl" } || !(s.startsWith("chapter") || s.trimEnd('.') == word || s.startsWith("$word."))) return null
        val v = word.map { mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50)[it]!! }
        return v.indices.sumOf { if (it + 1 < v.size && v[it] < v[it + 1]) -v[it] else v[it] }
    }
}
