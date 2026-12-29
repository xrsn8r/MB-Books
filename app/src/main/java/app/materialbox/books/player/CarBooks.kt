package app.materialbox.books.player

import android.content.Context
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import app.materialbox.books.AppContainer
import app.materialbox.books.BooksApp
import app.materialbox.books.R
import app.materialbox.books.data.Book
import app.materialbox.books.data.ShelfKind
import app.materialbox.common.CarId
import app.materialbox.common.CarShelves
import app.materialbox.common.CoverProvider
import app.materialbox.common.carFolder
import app.materialbox.common.carItem
import java.io.File
import java.text.Normalizer
import java.util.Locale

/** Your audiobooks, as Android Auto shows them. A tap goes on where you were. [parts] gives a book's files to the player. */
@OptIn(UnstableApi::class)
class CarBooks(private val context: Context, private val container: AppContainer, private val parts: (Book) -> List<MediaItem>) : CarShelves {
    private suspend fun books() = container.library.load().filter { it.audio != null }
    /** The ones you're in the middle of, the last first. */
    private fun List<Book>.started() = filter { it.heardToMs > 0 && it.shelf != ShelfKind.FINISHED }.sortedByDescending { it.opened }

    override suspend fun shelf(id: CarId): List<MediaItem>? = when (id.kind) {
        "root" -> listOf(tab("started", "Continue", R.drawable.ic_car_play), tab("all", "Audiobooks", R.drawable.ic_car_headphones), tab("chapters", "Chapters", R.drawable.ic_car_chapters))
        "started" -> books().started().map { book(it) }
        "all" -> books().sortedBy { plain(it.info.title) }.map { book(it) }
        "chapters" -> (container.listening.now.value.book?.let { container.library.book(it) }?.takeIf { it.audio != null } ?: books().started().firstOrNull())?.let(::chapters).orEmpty()
        else -> null
    }

    private fun chapters(b: Book): List<MediaItem> {
        val here = b.audio!!.chapterAt(b.heardToMs)
        return b.audio.chapters.mapIndexed { i, c -> carItem(CarId("book", b.id, "${c.startMs}"), c.title, time(c.endMs - c.startMs) + if (i == here) " · You're here" else "", cover(b), b.info.title) }
    }

    override suspend fun search(words: String): List<MediaItem> { val w = words(words); return if (w.isEmpty()) emptyList() else books().filter { it.has(w) }.map { book(it) } }

    override suspend fun play(id: CarId, player: Player): MediaItemsWithStartPosition? = container.library.book(id.what)?.let { start(it, id.item?.toLongOrNull(), player) }

    /** On from [atMs], or where you were. */
    private fun start(book: Book, atMs: Long?, player: Player): MediaItemsWithStartPosition? {
        val audio = book.audio ?: return null
        container.listening.replaced(book)
        val (part, at) = audio.find(atMs ?: book.goOnMs())
        player.setPlaybackSpeed(container.listening.speedOf(book))
        return MediaItemsWithStartPosition(parts(book), part, at)
    }

    /** "Play my book", or the title and author of one. */
    override suspend fun ask(words: String, player: Player): MediaItemsWithStartPosition? {
        val w = words(words); val all = books()
        val book = if (w.isEmpty()) all.started().firstOrNull() ?: all.maxByOrNull { it.added } else all.filter { it.has(w) }.maxByOrNull { it.opened }
        return book?.let { start(it, null, player) }
    }

    override suspend fun last(player: Player) = books().started().firstOrNull()?.let { start(it, null, player) }

    private fun words(said: String) = plain(said).split(' ').filter { it.isNotEmpty() && it !in SMALL }
    private fun Book.has(words: List<String>) = plain("${info.title} ${info.author.orEmpty()}").let { t -> words.all { it in t } }
    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase().replace(OTHER, " ").trim()

    private fun tab(kind: String, title: String, @DrawableRes icon: Int) = carFolder(CarId(kind), title, cover = Uri.parse("android.resource://${context.packageName}/$icon"))
    private fun book(b: Book): MediaItem {
        val left = b.audio!!.lengthMs - b.heardToMs; val done = b.shelf == ShelfKind.FINISHED
        return carItem(CarId("book", b.id, ""), b.info.title, listOfNotNull(b.info.author, if (done) "Finished" else if (b.heardToMs > 0) "${time(left)} left" else time(left)).joinToString(" · "), cover(b), done = if (done) 1f else b.heardPart ?: 0f)
    }
    private fun time(ms: Long): String { val m = ms / 60_000; return if (m < 60) "$m min" else String.format(Locale.US, "%d h %d min", m / 60, m % 60) }
    private fun cover(b: Book): Uri? = b.square?.let { CoverProvider.address(context, it) }

    private companion object {
        val MARKS = Regex("\\p{Mn}+"); val OTHER = Regex("[^\\p{L}\\p{N}]+")
        val SMALL = setOf("my", "the", "a", "by", "book", "audiobook", "read", "reading")
    }
}

/** Opens the covers that [CarBooks] names, as an address on the web or a file of a book. */
class CarCovers : CoverProvider() {
    override suspend fun cover(what: String): File? {
        val app = context!!.applicationContext as BooksApp
        return if (what.startsWith("http")) fromWeb(app, app.container.coverHttp, what) else Uri.parse(what).path?.let(::File)?.takeIf { it.isFile && it.canonicalPath.startsWith(app.container.library.files.canonicalPath) }
    }
}
