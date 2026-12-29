package app.materialbox.books

import android.content.Intent
import android.os.Looper
import androidx.media3.session.MediaSessionService
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import app.materialbox.common.askedByVoice
import app.materialbox.books.data.AudioChapter
import app.materialbox.books.data.AudioCopy
import app.materialbox.books.data.AudioPart
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.details.BookInfo
import app.materialbox.books.player.ListeningService
import app.materialbox.books.player.Sleep
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** From a tap to sound, through the background service, with a book in two files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = BooksApp::class)
class ListeningTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()
    private val app get() = RuntimeEnvironment.getApplication() as BooksApp
    private val container get() = app.container; private val listening get() = container.listening
    private val service = Robolectric.buildService(ListeningService::class.java)
    private val id = "night ferry/lane"

    private fun wav(seconds: Int): ByteArray = ByteBuffer.allocate(44 + seconds * 16_000).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + seconds * 16_000); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(8000); putInt(16_000); putShort(2); putShort(16); put("data".toByteArray()); putInt(seconds * 16_000)
    }.array()

    private fun until(what: String, done: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000; while (!done()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(2); assertTrue("$what ${listening.positionMs} ${listening.now.value} ${book().heardToMs}", System.nanoTime() < end) } }
    private fun until0(done: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000; while (!done() && System.nanoTime() < end) shadowOf(Looper.getMainLooper()).idle() }
    private fun book() = container.library.books.value!!.single { it.id == id }

    @Before fun start() {
        val s = service.create().get()
        shadowOf(app).setComponentNameAndServiceForBindService(android.content.ComponentName(app, ListeningService::class.java), s.onBind(Intent(MediaSessionService.SERVICE_INTERFACE)))
        var ready = false
        container.scope.launch {
            container.library.add(BookInfo("Night Ferry", "Ivy Lane"))
            listOf(60, 90).forEachIndexed { i, n -> container.library.file(id, true, "$i").apply { parentFile!!.mkdirs(); writeBytes(wav(n)) } }
            container.library.change(id) { it.copy(heardToMs = 65_000, speed = 1.5f, audio = AudioCopy(listOf(AudioPart("0", null, 60_000), AudioPart("1", null, 90_000)), "x", 1, listOf(AudioChapter("One", 0, 70_000), AudioChapter("Two", 70_000, 150_000)))) }
            ready = true
        }
        until0 { ready }
    }
    @After fun stop() { service.destroy() }

    @Test fun goesOnWhereYouWere() {
        // Sound comes out much faster here than from a phone, so places are only exact while nothing plays.
        listening.play(book()); until("is there") { listening.now.value.book == id && listening.positionMs >= 65_000 }
        until("plays") { listening.now.value.playing }; assertEquals(1.5f, listening.now.value.speed)
        listening.pause(); until("paused") { !listening.now.value.playing }; listening.seekTo(65_000); until("there") { listening.positionMs == 65_000L }
        // Back over the start of the second file, into the first.
        listening.skip(-30_000); until("skipped and remembered") { listening.positionMs == 35_000L && book().heardToMs == 35_000L }; assertTrue(book().listenedLast)
        listening.seekTo(149_000); listening.toggle(); until("finished") { book().shelf == ShelfKind.FINISHED }
    }

    @Test fun worksBeforeItPlays() {
        val from = book().heardToMs; listening.ready(book()); until("is there") { listening.now.value.book == id && listening.positionMs == from }
        assertEquals(1.5f, listening.now.value.speed); assertTrue(!listening.now.value.playing); assertEquals(from, book().heardToMs)
        listening.seekTo(35_000); until("moved and remembered") { listening.positionMs == 35_000L && book().heardToMs == 35_000L }; assertTrue(!listening.now.value.playing)
        // Pressing play keeps the sleep timer, and goes on from there.
        listening.sleep(Sleep.At(System.currentTimeMillis() + 600_000)); listening.ready(book()); listening.toggle(); until("plays") { listening.now.value.playing }
        assertTrue(listening.positionMs >= 35_000); assertTrue(listening.sleep.value != null)
    }

    @Test fun stopsWhenItsFilesGo() {
        listening.play(book()); until("plays") { listening.now.value.playing }
        container.scope.launch { container.library.removeFiles(id, true) }; until("stopped") { listening.now.value.book == null && !listening.now.value.playing }
    }

    @Test fun stopsAtTheEndOfAChapter() {
        listening.play(book(), 68_500); until("plays") { listening.now.value.playing }
        listening.sleep(Sleep.ChapterEnd(70_000)); until("asleep") { listening.sleep.value == null && !listening.now.value.playing }
        until("at the next chapter") { listening.positionMs == 70_000L }; until("remembered") { book().heardToMs == 70_000L }
        listening.play(book()); until("plays on") { listening.now.value.playing }
    }

    /** Browsing and playing the way Android Auto does it, in Android's older language. */
    @Test fun playsInTheCar() {
        val name = android.content.ComponentName(app, ListeningService::class.java); val old = Intent("android.media.browse.MediaBrowserService").setComponent(name)
        shadowOf(app).setComponentNameAndServiceForBindServiceForIntent(old, name, service.get().onBind(old))
        var up = false; lateinit var car: android.media.browse.MediaBrowser
        car = android.media.browse.MediaBrowser(app, name, object : android.media.browse.MediaBrowser.ConnectionCallback() { override fun onConnected() { up = true } }, null)
        car.connect(); until("connected") { up }
        fun list(id: String): List<android.media.browse.MediaBrowser.MediaItem> { var got: List<android.media.browse.MediaBrowser.MediaItem>? = null; val follow = object : android.media.browse.MediaBrowser.SubscriptionCallback() { override fun onChildrenLoaded(p: String, c: MutableList<android.media.browse.MediaBrowser.MediaItem>) { got = c } }; car.subscribe(id, follow); until("list") { got != null }; car.unsubscribe(id, follow); return got!! }
        val tabs = list(car.root); assertEquals(listOf("Continue", "Audiobooks", "Chapters"), tabs.map { it.description.title.toString() })
        val book = list(tabs[0].mediaId!!).single(); assertEquals("Night Ferry", book.description.title.toString()); assertEquals("Ivy Lane · 1 min left", book.description.subtitle.toString())
        // The remote control of the older kind isn't simulated here.
        val asked = androidx.media3.session.MediaBrowser.Builder(app, androidx.media3.session.SessionToken(app, name)).buildAsync(); until("browser") { asked.isDone }; val remote = asked.get()
        fun play(id: String?, words: String? = null) { remote.setMediaItem(androidx.media3.common.MediaItem.Builder().setMediaId(id ?: "").setRequestMetadata(androidx.media3.common.MediaItem.RequestMetadata.Builder().setSearchQuery(words).build()).build()); remote.prepare(); remote.play() }
        listening.connect(); play(book.mediaId)
        until("goes on where you were") { listening.now.value.let { it.playing && it.book == id && it.speed == 1.5f } && listening.positionMs >= 65_000 }
        remote.pause(); until("paused") { !listening.now.value.playing }
        // The wheel's buttons skip a little, also into the file before.
        listening.seekTo(65_000); until("there") { listening.positionMs == 65_000L }
        remote.seekToPrevious(); until("a little back") { listening.positionMs == 35_000L }
        remote.seekToNext(); until("a little on") { listening.positionMs == 65_000L }
        val buttons = remote.mediaButtonPreferences; assertEquals(listOf("Back 30 seconds", "Forward 30 seconds"), buttons.map { it.displayName.toString() })
        remote.sendCustomCommand(buttons[0].sessionCommand!!, android.os.Bundle.EMPTY); until("back by its button") { listening.positionMs == 35_000L }; listening.seekTo(65_000); until("there") { listening.positionMs == 65_000L }
        val chapters = list(tabs[2].mediaId!!); assertTrue("You're here" in chapters[0].description.subtitle!!)
        play(chapters[1].mediaId); until("the chapter") { listening.now.value.playing && listening.positionMs >= 70_000 }
        listening.pause(); until("paused") { !listening.now.value.playing }
        listening.stop(); until("empty") { listening.now.value.book == null }
        play(null, "night ferry by ivy lane"); until("asked for") { listening.now.value.let { it.playing && it.book == id } }
        listening.stop(); until("empty") { listening.now.value.book == null }
        // It may have come to its end, as time flies here.
        var back = false; container.scope.launch { container.library.change(id) { it.copy(heardToMs = 65_000, shelf = ShelfKind.READING) }; back = true }; until("in the middle again") { back }
        // Play, with nothing there: the last book.
        remote.play(); until("the last book") { listening.now.value.let { it.playing && it.book == id } }
        listening.stop(); until("empty") { listening.now.value.book == null }
        assertTrue(askedByVoice(app, Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(android.app.SearchManager.QUERY, "night ferry"), ListeningService::class.java))
        until("asked on the phone") { listening.now.value.let { it.playing && it.book == id } }
        remote.release(); car.disconnect()
    }
}
