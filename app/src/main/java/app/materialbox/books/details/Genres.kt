package app.materialbox.books.details

import app.materialbox.books.data.Store
import app.materialbox.common.attempt
import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

enum class Genre(val title: String, val subject: String, val colour: Long) {
    CLASSICS("Classics", "classic literature", 0xFF5A4632), MYSTERY("Mystery", "mystery", 0xFF24466F), ADVENTURE("Adventure", "adventure", 0xFF8A4B10),
    FANTASY("Fantasy", "fantasy", 0xFF583590), ROMANCE("Romance", "romance", 0xFF8C2D45), SCIFI("Sci-fi", "science fiction", 0xFF1D6259),
    HISTORY("History", "history", 0xFF5B5A1D), HORROR("Horror", "horror", 0xFF5C2326), LIVES("True stories", "biography", 0xFF3D4B57),
}

/** What's popular in each genre. Kept for a week, so Search opens at once and Open Library is asked rarely. */
class Genres(dir: File, private val details: Details, private val now: () -> Long = System::currentTimeMillis) {
    @Serializable data class Kept(val at: Long, val books: List<BookInfo>)
    @Serializable data class All(val by: Map<Genre, Kept> = emptyMap())
    private val store = Store(File(dir, "genres.json"), All.serializer(), All())
    val state get() = store.value
    private val turn = Mutex()

    /** One question at a time. What was there stays when it can't be asked again. */
    suspend fun load(genre: Genre): List<BookInfo> = turn.withLock {
        val had = store.get().by[genre]
        if (had != null && now() - had.at < WEEK) return had.books
        val new = attempt { details.popular(genre.subject) }.getOrNull()?.ifEmpty { null } ?: return had?.books.orEmpty()
        store.update { it.copy(by = it.by + (genre to Kept(now(), new.map { b -> b.copy(about = null) }))) }.by.getValue(genre).books
    }

    private companion object { const val WEEK = 7 * 86_400_000L }
}
