package app.materialbox.books.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import app.materialbox.books.BooksApp
import app.materialbox.books.MainActivity
import app.materialbox.books.R
import app.materialbox.books.data.Book
import app.materialbox.common.CarCallback
import app.materialbox.common.CarId
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** A part of a book in the player's list. The book comes last, because its name can have anything in it. */
internal fun partId(book: String, part: Int) = "$part $book"
internal fun bookOf(id: String?) = id?.substringAfter(' ', "")?.ifEmpty { null }

/** Plays audiobooks in the background, and remembers where you are, also when the app itself is closed. */
@OptIn(UnstableApi::class)
class ListeningService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container get() = (application as BooksApp).container

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_notification) })
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).setSeekBackIncrementMs(SKIP_MS).setSeekForwardIncrementMs(SKIP_MS).build()
        player.addListener(Remembering(player))
        val session = MediaLibrarySession.Builder(this, Skipping(player), object : CarCallback(scope, CarBooks(this@ListeningService, container) { b -> b.audio!!.parts.indices.mapNotNull { item(b, it) } }, mapOf(BACK to { it.seekBack() }, ON to { it.seekForward() })) {
            // Only a part's name comes in; where its file is stays inside the app.
            override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
                later { items.mapNotNullTo(ArrayList()) { i -> bookOf(i.mediaId)?.let { container.library.book(it) }?.let { item(it, i.mediaId.substringBefore(' ').toIntOrNull() ?: return@let null) } } }

            override fun onSetMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, items: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
                fromCar(session, items) ?: super.onSetMediaItems(session, controller, items, startIndex, startPositionMs)
        })
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setMediaButtonPreferences(listOf(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_30).setDisplayName("Back 30 seconds").setSessionCommand(BACK).setSlots(CommandButton.SLOT_BACK).build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setDisplayName("Forward 30 seconds").setSessionCommand(ON).setSlots(CommandButton.SLOT_FORWARD).build(),
            ))
            .build()
        this.session = session
        // A car that shows these looks at them again.
        scope.launch {
            container.library.books.map { all -> all.orEmpty().filter { it.audio != null }.map { listOf(it.id, it.shelf, it.audio, it.heardToMs / 60_000) } }.distinctUntilChanged().drop(1).collect {
                for (tab in listOf("started", "all", "chapters")) session.notifyChildrenChanged(CarId(tab).toString(), Int.MAX_VALUE, null)
            }
        }
    }

    private fun item(book: Book, part: Int): MediaItem? {
        val p = book.audio?.parts?.getOrNull(part) ?: return null
        return MediaItem.Builder().setMediaId(partId(book.id, part)).setUri(container.library.file(book.id, true, p.file).toUri()).setMediaMetadata(
            MediaMetadata.Builder().setTitle(book.info.title).setArtist(book.info.author).setAlbumTitle(book.info.title).setArtworkUri(book.square?.toUri()).setDurationMs(p.lengthMs).setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER).build(),
        ).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session
    /** Swiped away while paused, there's nothing to keep going for. */
    override fun onTaskRemoved(rootIntent: Intent?) { if (session?.player?.isPlaying != true) stopSelf() }
    override fun onDestroy() { scope.cancel(); session?.run { player.release(); release() }; session = null; super.onDestroy() }

    /** The buttons for another song, on a steering wheel or headphones, skip a little: the next file of a book can be hours away. */
    private class Skipping(player: Player) : ForwardingPlayer(player) {
        private val also = intArrayOf(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().let { c -> if (c.contains(COMMAND_SEEK_FORWARD)) c.buildUpon().addAll(*also).build() else c }
        override fun isCommandAvailable(command: Int) = availableCommands.contains(command)
        override fun seekToNext() = seekForward()
        override fun seekToNextMediaItem() = seekForward()
        override fun seekToPrevious() = seekBack()
        override fun seekToPreviousMediaItem() = seekBack()
        // The player itself stops at the end of a file.
        override fun seekForward() = skip(SKIP_MS)
        override fun seekBack() = skip(-SKIP_MS)

        private fun skip(ms: Long) {
            val to = currentPosition + ms; val at = currentMediaItemIndex
            // A file that is still being opened has no length of its own yet.
            val length = duration.takeIf { it != C.TIME_UNSET } ?: currentMediaItem?.mediaMetadata?.durationMs ?: C.TIME_UNSET
            when {
                to < 0 && at > 0 -> seekTo(at - 1, ((getMediaItemAt(at - 1).mediaMetadata.durationMs ?: 0) + to).coerceAtLeast(0))
                length != C.TIME_UNSET && to >= length && at < mediaItemCount - 1 -> seekTo(at + 1, to - length)
                else -> seekTo(to.coerceIn(0, if (length == C.TIME_UNSET) Long.MAX_VALUE else length))
            }
        }
    }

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

    companion object {
        const val SKIP_MS = 30_000L
        // As commands of the app's own, or a car wouldn't show their buttons.
        private val BACK = SessionCommand("app.materialbox.books.BACK", Bundle.EMPTY); private val ON = SessionCommand("app.materialbox.books.ON", Bundle.EMPTY)
    }
}
