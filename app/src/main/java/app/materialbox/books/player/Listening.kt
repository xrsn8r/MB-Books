package app.materialbox.books.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.materialbox.books.data.AudioCopy
import app.materialbox.books.data.Book
import app.materialbox.books.data.Library
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What's playing. [jumps] goes up whenever the place changes by hand. */
data class Heard(val book: String? = null, val playing: Boolean = false, val loading: Boolean = false, val speed: Float = 1f, val problem: String? = null, val jumps: Int = 0)

/** When it stops by itself: at a time, or at the end of a chapter. */
sealed interface Sleep { data class At(val time: Long) : Sleep; data class ChapterEnd(val atMs: Long) : Sleep }

/** What the screens use to listen. Everything is on the main thread. */
class Listening(private val context: Context, private val library: Library, private val scope: CoroutineScope, val speedOf: (Book) -> Float) {
    private val state = MutableStateFlow(Heard())
    val now: StateFlow<Heard> = state
    private val sleeping = MutableStateFlow<Sleep?>(null)
    val sleep: StateFlow<Sleep?> = sleeping
    private var controller: MediaController? = null; private var connecting = false
    private val waiting = ArrayList<(MediaController) -> Unit>()
    private var starts: List<Long> = emptyList(); private var jumps = 0; private var timer: Job? = null
    private var pretended: Long? = null
    private var known: Pair<String, AudioCopy>? = null; private var watching: Job? = null

    /** The place in the whole book. */
    val positionMs: Long get() = pretended ?: controller?.let { (starts.getOrNull(it.currentMediaItemIndex) ?: 0) + it.currentPosition } ?: 0

    fun connect() {
        if (controller != null || connecting || pretended != null) return
        connecting = true
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, ListeningService::class.java)))
            .setListener(object : MediaController.Listener { override fun onDisconnected(c: MediaController) { if (controller === c) { controller = null; state.value = Heard() } } }).buildAsync()
        future.addListener({
            connecting = false
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onPositionDiscontinuity(from: Player.PositionInfo, to: Player.PositionInfo, reason: Int) { if (reason == Player.DISCONTINUITY_REASON_SEEK) jumps++ }
                override fun onEvents(player: Player, events: Player.Events) = show(player)
            })
            bookOf(c.currentMediaItem?.mediaId)?.let { id -> scope.launch { library.book(id)?.let(::know); show(c) } }
            show(c); waiting.forEach { it(c) }; waiting.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    private fun with(block: (MediaController) -> Unit) { controller?.let(block) ?: run { waiting += block; connect() } }
    private fun know(book: Book) {
        val audio = book.audio ?: return
        starts = audio.parts.indices.map(audio::startOf); known = book.id to audio
        // When its files are deleted or replaced, there's nothing left to play from.
        if (watching == null) watching = scope.launch { library.books.collect { all -> known?.let { (id, a) -> if (all != null && all.none { it.id == id && it.audio == a }) { known = null; if (state.value.book == id) stop() } } } }
    }

    /** Plays [book] from [atMs], or on where you were. */
    fun play(book: Book, atMs: Long? = null) {
        val audio = book.audio ?: return
        with { c ->
            if (bookOf(c.currentMediaItem?.mediaId) == book.id && c.mediaItemCount == audio.parts.size) { if (atMs != null) seekTo(atMs) }
            else load(c, book, audio, atMs)
            c.prepare(); c.play()
        }
    }

    /** Has [book] at hand without playing it, so that everything on the player's page works before you press play. */
    fun ready(book: Book) { val audio = book.audio ?: return; with { c -> if (c.currentMediaItem == null) load(c, book, audio, null) } }

    /** [book] is about to be put in the player, but not from here. */
    fun replaced(book: Book) { know(book); if (state.value.book != book.id) sleep(null) }

    private fun load(c: MediaController, book: Book, audio: AudioCopy, atMs: Long?) {
        know(book); sleep(null)
        val (part, at) = audio.find(atMs ?: book.goOnMs())
        c.setMediaItems(audio.parts.indices.map { MediaItem.Builder().setMediaId(partId(book.id, it)).build() }, part, at)
        c.setPlaybackSpeed(speedOf(book))
    }

    fun toggle() = with { c -> if (c.isPlaying || c.playWhenReady && c.playbackState == Player.STATE_BUFFERING) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0); c.play() } }
    fun pause() = with { it.pause() }
    /** The service only writes down places of a prepared player. */
    fun seekTo(ms: Long) = with { c -> if (c.playbackState == Player.STATE_IDLE && c.currentMediaItem != null && c.playerError == null) c.prepare(); val at = ms.coerceAtLeast(0); val part = starts.indexOfLast { it <= at }.coerceAtLeast(0); c.seekTo(part, at - (starts.getOrNull(part) ?: 0)) }
    /** Also from one file into another. */
    fun skip(ms: Long) = seekTo(positionMs + ms)
    fun speed(to: Float) = with { it.setPlaybackSpeed(to) }
    fun stop() = with { sleep(null); it.stop(); it.clearMediaItems() }

    fun sleep(at: Sleep?) {
        timer?.cancel(); sleeping.value = at; val c = controller; c?.volume = 1f
        if (at == null) return
        timer = scope.launch {
            while (true) {
                val left = when (at) { is Sleep.At -> at.time - System.currentTimeMillis(); is Sleep.ChapterEnd -> ((at.atMs - positionMs) / state.value.speed).toLong() }
                if (left <= 0) break
                // The last seconds get softer.
                controller?.volume = if (at is Sleep.At && left < FADE_MS) (left.toFloat() / FADE_MS).let { it * it } else 1f
                delay(if (left > FADE_MS * 2) left - FADE_MS * 2 else 200)
            }
            pause()
            // Tomorrow starts with the first word of the next chapter. A jump in the same millisecond as the pause isn't noticed.
            if (at is Sleep.ChapterEnd) { delay(50); seekTo(at.atMs) }
            controller?.volume = 1f; sleeping.value = null
        }
    }

    private fun show(p: Player) {
        val e: PlaybackException? = p.playerError
        state.value = Heard(bookOf(p.currentMediaItem?.mediaId), p.isPlaying, p.playWhenReady && p.playbackState == Player.STATE_BUFFERING, p.playbackParameters.speed, if (e != null) "This audiobook can't be played" else null, jumps)
    }

    /** For tests of the screens, where nothing really plays. */
    internal fun pretend(now: Heard, at: Long) { state.value = now; pretended = at }

    private companion object { const val FADE_MS = 12_000L }
}
