package app.materialbox.books

import android.content.Intent
import android.os.Looper
import androidx.media3.session.MediaSessionService
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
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
}
