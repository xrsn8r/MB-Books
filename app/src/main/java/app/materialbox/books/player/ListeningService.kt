package app.materialbox.books.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.materialbox.books.BooksApp
import app.materialbox.books.MainActivity
import app.materialbox.books.R
import app.materialbox.books.data.Book
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A part of a book in the player's list. The book comes last, because its name can have anything in it. */
internal fun partId(book: String, part: Int) = "$part $book"
internal fun bookOf(id: String?) = id?.substringAfter(' ', "")?.ifEmpty { null }

/** Plays audiobooks in the background, and remembers where you are, also when the app itself is closed. */
@OptIn(UnstableApi::class)
class ListeningService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container get() = (application as BooksApp).container

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_notification) })
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).setSeekBackIncrementMs(SKIP_MS).setSeekForwardIncrementMs(SKIP_MS).build()
        player.addListener(Remembering(player))
        session = MediaSession.Builder(this, player)
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setMediaButtonPreferences(listOf(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_30).setDisplayName("Back 30 seconds").setPlayerCommand(Player.COMMAND_SEEK_BACK).setSlots(CommandButton.SLOT_BACK).build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setDisplayName("Forward 30 seconds").setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setSlots(CommandButton.SLOT_FORWARD).build(),
            ))
            .setCallback(object : MediaSession.Callback {
                // Only a part's name comes in; where its file is stays inside the app.
                override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
                    later { items.mapNotNullTo(ArrayList()) { i -> bookOf(i.mediaId)?.let { container.library.book(it) }?.let { item(it, i.mediaId.substringBefore(' ').toIntOrNull() ?: return@let null) } } }

                /** Play on headphones or in Android's own controls after the app was closed: on with the last book. */
                override fun onPlaybackResumption(session: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = later {
                    val book = container.library.load().filter { it.audio != null && it.heardToMs > 0 }.maxByOrNull { it.opened } ?: throw UnsupportedOperationException()
                    val (part, at) = book.audio!!.find(book.heardToMs)
                    MediaSession.MediaItemsWithStartPosition(book.audio.parts.indices.mapNotNull { item(book, it) }, part, at)
                }
            }).build()
    }

    private fun <T> later(block: suspend () -> T): ListenableFuture<T> = SettableFuture.create<T>().also { f -> scope.launch { try { f.set(block()) } catch (e: Exception) { f.setException(e) } } }

    private fun item(book: Book, part: Int): MediaItem? {
        val p = book.audio?.parts?.getOrNull(part) ?: return null
        return MediaItem.Builder().setMediaId(partId(book.id, part)).setUri(container.library.file(book.id, true, p.file).toUri()).setMediaMetadata(
            MediaMetadata.Builder().setTitle(book.info.title).setArtist(book.info.author).setAlbumTitle(book.info.title).setArtworkUri(book.square?.toUri()).setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER).build(),
        ).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session
    /** Swiped away while paused, there's nothing to keep going for. */
    override fun onTaskRemoved(rootIntent: Intent?) { if (session?.player?.isPlaying != true) stopSelf() }
    override fun onDestroy() { scope.cancel(); session?.run { player.release(); release() }; session = null; super.onDestroy() }

    /** Writes down the place every few seconds, and whenever it changes by itself. */
    private inner class Remembering(private val player: ExoPlayer) : Player.Listener {
        private var watching: Job? = null
        override fun onIsPlayingChanged(playing: Boolean) {
            watching?.cancel(); save()
            if (playing) watching = scope.launch { while (true) { delay(10_000); save() } }
        }
        override fun onPositionDiscontinuity(from: Player.PositionInfo, to: Player.PositionInfo, reason: Int) { if (reason != Player.DISCONTINUITY_REASON_REMOVE) save() }
        private fun save() {
            if (player.playbackState == Player.STATE_IDLE) return
            val id = bookOf(player.currentMediaItem?.mediaId) ?: return; val part = player.currentMediaItemIndex; val at = player.currentPosition
            container.scope.launch { container.library.book(id)?.audio?.let { container.library.heard(id, it.startOf(part) + at) } }
        }
    }

    companion object { const val SKIP_MS = 30_000L }
}
