package app.materialbox.books.data

import app.materialbox.books.text.Comic
import app.materialbox.books.details.volume
import app.materialbox.books.details.print
import app.materialbox.books.details.plain
import app.materialbox.books.details.numberOf
import app.materialbox.books.details.at
import app.materialbox.books.details.Work
import app.materialbox.books.details.Print
import app.materialbox.books.details.Named
import app.materialbox.books.details.BookInfo
import app.materialbox.books.addons.Addons
import app.materialbox.books.addons.Copy
import app.materialbox.books.addons.RemotePart
import app.materialbox.books.player.M4bChapters
import app.materialbox.books.player.Mark
import app.materialbox.books.text.Epub
import app.materialbox.common.attempt
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** A copy that's on its way to the phone. [part] is null while its size isn't known, [problem] says why it stopped. */
data class Fetch(val book: String, val title: String, val audio: Boolean, val part: Float?, val problem: String? = null, val step: String = "Downloading", /** When the copy turned out to be several books: they wait until you've chosen. */ val volumes: List<Volume> = emptyList()) {
    val busy get() = problem == null && volumes.isEmpty()
}

/** How long an audio file plays, and its name for itself. */
fun interface AudioProbe { fun look(file: File): Pair<Long, String?>? }

/**
 * Gets copies onto the phone, and puts files from anywhere into the library. Files arrive in a folder of their own and
 * only take the place of the old ones once everything is there and can be opened.
 */
class Fetching(
    private val library: Library, private val addons: Addons, private val torBox: TorBox, http: OkHttpClient, private val probe: AudioProbe, private val scope: CoroutineScope,
    /** Whether it may use this connection. */ private val mayLoad: () -> Boolean = { true }, /** Keeps the app going in the background meanwhile. */ private val onStart: () -> Unit = {}, /** For collections with names the app can't make sense of. */ private val sorter: app.materialbox.books.ai.Sorter? = null,
    /** Which volume of its series a name means. */ private val number: suspend (BookInfo, Named) -> Double? = { _, n -> n.number },
) {
    private val http = http.newBuilder().readTimeout(java.time.Duration.ofSeconds(40)).build()
    private val now = MutableStateFlow<Map<String, Fetch>>(emptyMap())
    /** By [key]. */
    val state: StateFlow<Map<String, Fetch>> = now
    private val jobs = ConcurrentHashMap<String, Job>(); private val again = ConcurrentHashMap<String, () -> Unit>()
    private class Collection(val download: Long, val book: Book, val copy: Copy); private val collections = ConcurrentHashMap<String, Collection>()
    private val turn = Semaphore(2)

    fun key(book: String, audio: Boolean) = "$book ${if (audio) "audio" else "text"}"

    fun get(book: Book, copy: Copy) {
        val key = key(book.id, copy.audio)
        start(book, copy, { get(book, copy) }) {
            val found = addons.resolve(copy)
            found.files.ifEmpty {
                val comic = book.info.print == Print.MANGA; val (id, files) = torBox(found.debrid, if (copy.audio) SOUND else if (comic) COMICS else setOf("epub"), key)
                if (book.info.code != null && !copy.audio) {
                    val all = numbered(book.info, files)
                    if (all.size > 1) { collections[key] = Collection(id, book, copy); throw Several(all) }
                    return@start links(id, all.single().files)
                }
                val told = Volumes.split(files, copy.audio, book.info.author)
                val volumes = if (told.size > 1 || !copy.audio || sorter?.ready != true || !Volumes.unsure(files)) told else {
                    show(key) { it.copy(step = "Sorting the books", part = null) }
                    // Without an answer it's one book, as the names say.
                    attempt { sorter.sort(files, book.info.author) }.getOrDefault(told).also { show(key) { f -> f.copy(step = "Downloading") } }
                }
                if (volumes.size > 1) { collections[key] = Collection(id, book, copy); throw Several(volumes) }
                links(id, if (copy.audio) files else files.sortedByDescending { it.size }.take(1))
            }
        }
    }

    /** One volume a file. The same one in two files is only there once. */
    private suspend fun numbered(info: BookInfo, files: List<TorBox.RemoteFile>): List<Volume> = files.map { f -> f to number(info, Named.of(f.name).let { n -> if (n.to != null) n.copy(number = null) else n }) }
        .groupBy { (f, n) -> n ?: f.name }.values.map { g -> val (f, n) = g.minBy { (f, _) -> if (f.name.endsWith(".cbz", true)) 0 else 1 }; Volume(f.name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' '), n?.takeIf { it % 1 == 0.0 }?.toInt(), listOf(f), of = n) }.sortedBy { it.of ?: 1e9 }

    /** Has the AI sort them again. Throws in words that say what's wrong. */
    suspend fun sort(key: String) {
        val c = collections[key] ?: return; val files = now.value[key]?.volumes?.flatMap { it.files }?.sortedWith(compareBy(InOrder) { it.name }) ?: return
        val all = sorter!!.sort(files, c.book.info.author); if (all.size < 2) throw IOException("The AI thinks this is one book.")
        now.update { m -> m[key]?.takeIf { it.volumes.isNotEmpty() }?.let { m + (key to it.copy(volumes = all)) } ?: m }
    }

    /** Gets [chosen] from a copy with several books, each as a book of its own. The one you looked for stays the one it was. */
    suspend fun choose(key: String, chosen: List<Volume>, find: suspend (title: String, author: String?) -> app.materialbox.books.details.BookInfo?) {
        val c = collections.remove(key) ?: return; val all = now.value[key]?.volumes.orEmpty(); now.update { it - key }
        val mine = Volumes.wanted(all, c.book.info.title)?.takeIf { it in chosen } ?: chosen.singleOrNull()
        if (c.book.info.code != null && !c.copy.audio) {
            for (v in chosen) one(if (v.of == null || v.of == c.book.info.volume) c.book.takeIf { v.of != null || v === mine } ?: continue else library.add(c.book.info.at(v.of)), c, v)
            return
        }
        for (v in chosen) {
            // Their names say which series it is, until somebody knows for sure.
            val series = v.series?.takeIf { v.number != null }?.let { app.materialbox.books.details.InSeries(it, v.number?.toDouble()) }
            val book = if (v === mine) c.book else library.add(attempt { find(v.title, c.book.info.author) }.getOrNull() ?: app.materialbox.books.details.BookInfo(v.title, c.book.info.author))
            if (series != null) library.series(book.id, series)
            one(book, c, v)
        }
    }
    private fun one(book: Book, c: Collection, v: Volume) { start(book, c.copy, { one(book, c, v) }) { links(c.download, v.files) } }

    private fun start(book: Book, copy: Copy, retry: () -> Unit, parts: suspend () -> List<RemotePart>) {
        val key = key(book.id, copy.audio)
        val before = jobs[key]; if (before?.isActive == true) return
        again[key] = retry; collections -= key
        show(key, Fetch(book.id, book.info.title, copy.audio, null, step = "Waiting"))
        jobs[key] = scope.launch {
            // One that was stopped may still be letting go of the same folder.
            before?.join()
            val work = File(library.folder(book.id, copy.audio).path + ".new")
            val done = try { attempt {
                if (!mayLoad()) throw IOException("Waiting for Wi-Fi. You can allow mobile data in Settings.")
                turn.withPermit {
                    show(key) { it.copy(step = "Finding the file") }
                    withContext(Dispatchers.IO) { work.deleteRecursively(); work.mkdirs() }
                    val parts = parts()
                    show(key) { it.copy(step = "Downloading") }
                    val files = parts.mapIndexed { i, p -> val f = File(work, "%04d".format(i)); load(p, f) { done -> show(key) { it.copy(part = done?.let { d -> (i + d) / parts.size }) } }; f to p.title }
                    show(key) { it.copy(step = "Opening", part = null) }
                    if (copy.audio) audio(book.id, files, copy.addonName, work) else if (book.info.print == Print.MANGA) comic(book.id, files.first().first, copy.addonName, work, book.info.volume) else text(book.id, files.first().first, copy.addonName, work)
                }
            } } finally { withContext(NonCancellable + Dispatchers.IO) { work.deleteRecursively() } }
            // Before it's told, so "Try again" can start at once.
            coroutineContext[Job]?.let { jobs.remove(key, it) }
            done.onSuccess { again -= key; now.update { it - key } }.onFailure { e -> if (e is Several) show(key) { it.copy(volumes = e.volumes, part = null) } else show(key) { it.copy(problem = e.message ?: "This copy couldn't be downloaded", part = null) } }
        }
        onStart()
    }

    fun again(key: String) { again[key]?.invoke() ?: forget(key) }
    fun forget(key: String) { jobs[key]?.cancel(); again -= key; collections -= key; now.update { it - key } }

    /** Adds a book from a file you have. Its own title finds the rest. */
    suspend fun import(files: List<Pair<String, File>>, /** Chosen among manga or light novels. */ print: Print? = null, place: (suspend (name: String, series: String?, number: Double?, author: String?, Print) -> BookInfo)? = null, find: suspend (title: String, author: String?) -> BookInfo?): Book {
        val first = files.first().second
        val kind = withContext(Dispatchers.IO) { kind(first) }
        if (place != null && kind == Kind.ZIP && print != Print.NOVEL) { val inside = withContext(Dispatchers.IO) { inner(first, first.parentFile!!) { true } }; if (inside.isNotEmpty()) return import(inside, Print.MANGA, place, find) }
        if (place != null && (kind == Kind.COMIC || print != null && kind == Kind.EPUB)) {
            var one: String? = null
            for ((name, f) in files) {
                val k = withContext(Dispatchers.IO) { kind(f) }
                val id = if (k == Kind.COMIC || k == Kind.EPUB && print == Print.MANGA) { val a = withContext(Dispatchers.IO) { Comic.about(f) }; library.add(place(name, a?.series, a?.number, a?.author, Print.MANGA)).id.also { comic(it, f, "Your files", first.parentFile!!, null) } }
                else if (k == Kind.EPUB) { val b = withContext(Dispatchers.IO) { Epub(f).read() }; library.add(place(b.title?.takeIf { Named.of(it).number != null || Named.of(name).number == null } ?: name, null, null, b.author, Print.NOVEL)).id.also { text(it, f, "Your files", first.parentFile!!) } }
                else throw IOException(k.problem)
                if (one == null) one = id
            }
            return library.book(one!!)!!
        }
        if (kind == Kind.EPUB) {
            val b = withContext(Dispatchers.IO) { Epub(first).read() }
            val title = b.title ?: files.first().first.substringBeforeLast('.')
            val info = find(title, b.author) ?: app.materialbox.books.details.BookInfo(title, b.author)
            val book = library.add(info); text(book.id, first, "Your files", first.parentFile!!); return library.book(book.id)!!
        }
        if (kind != Kind.AUDIO && kind != Kind.ZIP) throw IOException(kind.problem)
        val title = files.first().first.substringBeforeLast('.').replace('_', ' ').replace(Regex("""(?i)[\s\-(]*(part|cd|disc)?\s*0*1\)?$"""), "").trim().ifEmpty { "Audiobook" }
        val book = library.add(find(title, null) ?: app.materialbox.books.details.BookInfo(title, null))
        audio(book.id, files.map { it.second to it.first.substringBeforeLast('.') }, "Your files", first.parentFile!!); return library.book(book.id)!!
    }

    private suspend fun torBox(magnets: List<String>, kinds: Set<String>, key: String): Pair<Long, List<TorBox.RemoteFile>> {
        var wrong: Throwable? = null
        for (m in magnets) attempt {
            val (id, files) = torBox.fetch(m) { p -> show(key) { it.copy(step = "TorBox is fetching it", part = p) } }
            val fit = files.filter { it.name.substringAfterLast('.').lowercase() in kinds }.sortedWith(compareBy(InOrder) { it.name })
            if (fit.isEmpty()) throw IOException(if (kinds === SOUND) "There's no audio in this copy" else if (kinds === COMICS) "There's no manga in this copy that MB Books can open" else "There's no EPUB in this copy")
            return id to fit
        }.onFailure { wrong = it }
        throw wrong ?: IOException("There's nothing in this copy")
    }

    private suspend fun links(id: Long, files: List<TorBox.RemoteFile>) = files.map { RemotePart(torBox.link(id, it.id), it.name, it.name.substringAfterLast('/').substringBeforeLast('.'), emptyMap()) }
    /** Not a problem: it has to be asked first. */
    private class Several(val volumes: List<Volume>) : Exception()

    /** Goes on where it stopped when the connection was lost. */
    private suspend fun load(from: RemotePart, to: File, progress: (Float?) -> Unit) {
        var tries = 0; var most = 0L
        while (true) {
            val had = to.length()
            try {
                return runInterruptible(Dispatchers.IO) {
                    val request = Request.Builder().url(from.url).apply { from.headers.forEach { (k, v) -> runCatching { header(k, v) } }; if (had > 0) header("Range", "bytes=$had-") }.build()
                    http.newCall(request).execute().use { r ->
                        if (r.code == 416 && had > 0) return@use
                        if (r.code == 408 || r.code == 429 || r.code >= 500) throw Busy("The site is too busy (${r.code}). Try again later.")
                        if (!r.isSuccessful) throw Gone("The site answered with an error (${r.code})")
                        val on = r.code == 206; val size = r.body.contentLength().takeIf { it >= 0 }?.plus(if (on) had else 0)
                        if ((size ?: 0) > to.parentFile!!.usableSpace) throw Gone("There isn't enough free storage")
                        FileOutputStream(to, on).use { out ->
                            val buffer = ByteArray(64 * 1024); var done = if (on) had else 0L; var said = -1
                            r.body.byteStream().let { input -> while (true) { val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n); done += n; if (size != null && size > 0) ((done * 200) / size).toInt().let { if (it != said) { said = it; progress(it / 200f) } } } }
                            if (size != null && done < size) throw IOException("The connection was lost")
                        }
                    }
                }
            } catch (e: Gone) { throw e } catch (e: IOException) {
                if (to.parentFile!!.usableSpace < 1_000_000) throw IOException("There isn't enough free storage")
                // Sites that can't go on in the middle start over: only getting further than ever counts.
                if (to.length() > most) most = to.length() else if (++tries >= 4) throw if (e is Busy) e else IOException("The connection was lost. Try again.")
                kotlinx.coroutines.delay(1_500L * (tries + 1))
            }
        }
    }
    private class Gone(message: String) : IOException(message)
    private class Busy(message: String) : IOException(message)

    private suspend fun text(id: String, file: File, from: String, work: File) = withContext(Dispatchers.IO) {
        val kind = kind(file); if (kind != Kind.EPUB) throw IOException(kind.problem)
        val book = Epub(file).read()
        val cover = book.cover?.let { Epub(file).picture(it) }
        val ready = File(work, "ready").apply { deleteRecursively(); mkdirs() }; file.copyTo(File(ready, "book.epub"))
        val size = file.length()
        put(ready, library.folder(id, false)); if (cover != null) library.coverFile(id).writeWhole(cover)
        library.change(id) { b -> b.inEdition(book.length).let { it.copy(text = TextCopy("book.epub", from, size, book.chapters), ownCover = if (cover != null) library.coverFile(id).toURI().toString() else it.ownCover) } }
    }

    /** [wanted] is the volume to take from a file that holds several. */
    private suspend fun comic(id: String, given: File, from: String, work: File, wanted: Double?) = withContext(Dispatchers.IO) {
        val file = when (val k = kind(given)) {
            Kind.COMIC, Kind.EPUB -> given
            Kind.ZIP -> { val all = ZipFile(given).use { z -> Comic.volumes(z).map { it.name } }; val one = all.singleOrNull() ?: all.singleOrNull { wanted != null && wanted in Named.of(it) }
                if (one == null) throw IOException(if (all.isEmpty()) k.problem else "This file holds several volumes, and none is clearly this one"); inner(given, work) { it == one }.single().second }
            else -> throw IOException(k.problem)
        }
        val (pages, cover) = Comic(file).use { c -> c.pages.size to c.pages.indices.firstOrNull()?.let { i -> runCatching { c.picture(i, 480, 700).first() }.getOrNull() } }
        if (pages == 0) throw IOException("There are no pages in this copy")
        val ready = File(work, "ready").apply { deleteRecursively(); mkdirs() }; val size = file.length(); if (!file.renameTo(File(ready, "book.cbz"))) file.copyTo(File(ready, "book.cbz"))
        put(ready, library.folder(id, false))
        if (cover != null) library.coverFile(id).writeWhole(java.io.ByteArrayOutputStream().also { cover.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray())
        library.change(id) { b -> b.inEdition(pages).let { it.copy(comic = ComicCopy("book.cbz", from, size, pages), ownCover = if (cover != null) library.coverFile(id).toURI().toString() else it.ownCover) } }
    }

    private suspend fun audio(id: String, given: List<Pair<File, String?>>, from: String, work: File) = withContext(Dispatchers.IO) {
        val ready = File(work, "ready").apply { deleteRecursively(); mkdirs() }
        val files = given.flatMap { (f, title) -> when (kind(f)) { Kind.AUDIO -> listOf(f to title); Kind.ZIP -> unpack(f, work); else -> throw IOException(if (kind(f) == Kind.EPUB) "This copy is a book to read, not an audiobook" else kind(f).problem) } }
        if (files.isEmpty()) throw IOException("There's no audio in this copy")
        val marks = ArrayList<Mark>(); var at = 0L
        val parts = files.mapIndexed { i, (f, given) ->
            val inside = M4bChapters.read(f); val seen = probe.look(f)
            val length = inside?.lengthMs?.takeIf { it > 0 } ?: seen?.first?.takeIf { it > 0 } ?: throw IOException("One of the audio files can't be played")
            val name = "%04d".format(i); if (!f.renameTo(File(ready, name))) f.copyTo(File(ready, name))
            val title = seen?.second?.ifBlank { null } ?: given
            if (inside != null && inside.marks.isNotEmpty()) marks += inside.marks.filter { it.startMs < length }.map { Mark(it.title, at + it.startMs) } else marks += Mark(title ?: "Part ${i + 1}", at)
            at += length; AudioPart(name, title, length)
        }
        // Every file often has the name of the book: then their numbers say more.
        val same = marks.size > 1 && marks.map { it.title }.distinct().size == 1
        val chapters = marks.mapIndexed { i, m -> AudioChapter(if (same || m.title.isBlank()) "Part ${i + 1}" else m.title, if (i == 0) 0 else m.startMs, marks.getOrNull(i + 1)?.startMs ?: at) }.filter { it.endMs > it.startMs }
        val bytes = ready.listFiles()!!.sumOf { it.length() }
        put(ready, library.folder(id, true))
        library.change(id) { it.inRecording(at).copy(audio = AudioCopy(parts, from, bytes, chapters)) }
    }

    /** The old files stay until the new ones are there. */
    private fun put(ready: File, at: File) {
        val old = File(at.path + ".old"); old.deleteRecursively(); at.parentFile!!.mkdirs()
        if (at.exists() && !at.renameTo(old) || !ready.renameTo(at)) { if (!at.exists()) old.renameTo(at); throw IOException("The files couldn't be saved") }
        old.deleteRecursively()
    }

    /** The volumes in a zip file. */
    private fun inner(zip: File, work: File, take: (String) -> Boolean): List<Pair<String, File>> = ZipFile(zip).use { z -> Comic.volumes(z).filter { take(it.name) }.mapIndexed { i, e -> val f = File(work, "${zip.name}-v$i"); save(z.getInputStream(e), f, work); e.name.substringAfterLast('/') to f } }
    private fun save(from: java.io.InputStream, to: File, work: File) { var left = work.usableSpace - 50_000_000; from.use { input -> to.outputStream().use { out -> val b = ByteArray(64 * 1024); while (true) { val n = input.read(b); if (n < 0) break; left -= n; if (left < 0) throw IOException("There isn't enough free storage"); out.write(b, 0, n) } } } }

    /** The audio in a zip file. Their names inside are only used to sort them, never as places on the phone. */
    private fun unpack(zip: File, work: File): List<Pair<File, String?>> = ZipFile(zip).use { z ->
        val inside = z.entries().asSequence().filter { !it.isDirectory && it.name.substringAfterLast('.').lowercase() in SOUND && !it.name.substringAfterLast('/').startsWith("._") }.sortedWith(compareBy(InOrder) { it.name }).toList()
        inside.mapIndexed { i, e ->
            val f = File(work, "${zip.name}-$i"); save(z.getInputStream(e), f, work)
            f to e.name.substringAfterLast('/').substringBeforeLast('.')
        }
    }

    private fun show(key: String, f: Fetch) = now.update { it + (key to f) }
    private inline fun show(key: String, change: (Fetch) -> Fetch) = now.update { all -> all[key]?.let { all + (key to change(it)) } ?: all }

    internal enum class Kind(val problem: String) {
        EPUB(""), AUDIO(""), COMIC("This copy is manga, not a book"), RAR("This copy is a RAR or CBR file, which MB Books can't open. Look for a CBZ."), ZIP("This is a zip file, not a book"), PDF("This copy is a PDF, which MB Books can't open yet"), KINDLE("This copy is in Kindle's format, which MB Books can't open. Look for an EPUB."),
        PAGE("The site gave a web page instead of the file. Try another copy."), OTHER("MB Books can't open this kind of file"),
    }

    companion object {
        val SOUND = setOf("mp3", "m4b", "m4a", "aac", "ogg", "opus", "flac", "wav")

        val COMICS = setOf("cbz", "zip", "epub")

        /** What a file really is, whatever its name says. */
        internal fun kind(f: File): Kind {
            val b = ByteArray(80); val n = f.inputStream().use { it.read(b) }; if (n < 4) return Kind.OTHER
            val s = b.toString(Charsets.ISO_8859_1)
            return when {
                s.startsWith("PK") -> if (runCatching { ZipFile(f).use { it.getEntry("META-INF/container.xml") != null } }.getOrDefault(false)) Kind.EPUB else if (runCatching { ZipFile(f).use { z -> z.entries().asSequence().none { it.name.substringAfterLast('.').lowercase() in SOUND } && Comic.volumes(z).isEmpty() && Comic.pictures(z).isNotEmpty() } }.getOrDefault(false)) Kind.COMIC else Kind.ZIP
                s.startsWith("Rar!") -> Kind.RAR
                s.startsWith("%PDF") -> Kind.PDF
                s.startsWith("BOOKMOBI", 60) -> Kind.KINDLE
                s.startsWith("ID3") || s.startsWith("ftyp", 4) || s.startsWith("OggS") || s.startsWith("fLaC") || s.startsWith("RIFF") -> Kind.AUDIO
                (b[0].toInt() and 0xff) == 0xff && (b[1].toInt() and 0xe0) == 0xe0 -> Kind.AUDIO
                s.trimStart().startsWith("<") -> Kind.PAGE
                else -> Kind.OTHER
            }
        }

        /** "Part 10" after "Part 9". */
        internal val InOrder = Comparator<String> { a, b ->
            val x = PIECES.findAll(a.lowercase()).map { it.value }.toList(); val y = PIECES.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(x.size, y.size)) {
                val c = if (x[i][0].isDigit() && y[i][0].isDigit()) x[i].toBigInteger().compareTo(y[i].toBigInteger()) else x[i].compareTo(y[i])
                if (c != 0) return@Comparator c
            }
            x.size - y.size
        }
        private val PIECES = Regex("""[0-9]+|[^0-9]+""")
    }
}

/** Puts what addons found in order: the same book in a kind of file the app can open comes first. */
object BestCopy {
    /** Null when the app can't open this kind of file; [why] says so. */
    fun opens(c: Copy): Boolean = c.audio || c.format.orEmpty().lowercase().let { f -> BAD.none { it in f } }
    fun score(c: Copy, title: String, author: String?): Int {
        val want = app.materialbox.books.details.bookKey(title, author); val have = app.materialbox.books.details.bookKey(c.title, c.author)
        val names = app.materialbox.books.details.plain(c.title)
        var s = 0
        if (have.substringBefore('/') == want.substringBefore('/')) s += 50 else if (want.substringBefore('/') in names) s += 25
        if (author != null && c.author != null) s += if (have.substringAfter('/') == want.substringAfter('/')) 30 else -20
        if ("epub" in c.format.orEmpty().lowercase()) s += 10
        if (!opens(c)) s -= 100
        if (listOf("summary", "study guide", "abridged", "sample", "excerpt").any { it in names && it !in want } && "unabridged" !in names) s -= 30
        return s
    }
    /** The same, for volume [number] of a manga or light novel. */
    fun opens(c: Copy, print: Print): Boolean = c.audio || c.format.orEmpty().lowercase().let { f -> if (print == Print.MANGA) MANGA_BAD.none { it in f } else BAD.none { it in f } }
    fun score(c: Copy, w: Work, number: Double): Int {
        val n = Named.of(c.title); val names = plain(c.title); val f = c.format.orEmpty().lowercase()
        val said = plain(n.series); val titles = listOfNotNull(w.title, w.title.substringBefore(':'), w.other).map(::plain).filter { it.isNotEmpty() }; val tome = w.tomes.firstOrNull { it.number == number }?.title
        var s = if (tome != null && plain(tome) in names) 90 else if (said in titles) 50 else if (titles.any { " $it " in " $names " }) 25 else return -100
        val at = w.numberOf(n)
        s += if (n.to != null) (if (number in n) 20 else -60) else if (at == null) (if (n.chapter) -60 else 0) else if (at == number) 40 else -60
        if (!c.audio) { val novel = Regex("""\b(light )?novels?\b""").containsMatchIn(names); if (w.print == Print.MANGA) { if ("cbz" in f || "cbz" in names) s += 15; if (novel) s -= 120 } else { if ("epub" in f) s += 10; if ("manga" in names.split(' ')) s -= 120 } }
        return if (opens(c, w.print)) s else s - 100
    }
    private val MANGA_BAD = listOf("pdf", "mobi", "azw", "djvu", "cbr", "rar", "fb2", "txt", "doc", "rtf", "lit")
    private val BAD = listOf("pdf", "mobi", "azw", "djvu", "cbz", "cbr", "fb2", "txt", "doc", "rtf", "lit")
}
