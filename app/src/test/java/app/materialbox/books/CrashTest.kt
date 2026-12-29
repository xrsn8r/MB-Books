package app.materialbox.books

import android.content.Context
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CrashTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = File(context.filesDir, "last_crash.txt")
    private fun tell(thread: Thread, e: Throwable) = runCatching { Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(thread, e) }
    @After fun clean() { file.delete() }

    @Test fun keepsWhatEndedTheApp() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, _ -> }; Crash.watch(context)
            tell(Thread("worker"), IllegalStateException("https://example.com/a?key=secret and " + "k".repeat(60)))
        } finally { Thread.setDefaultUncaughtExceptionHandler(before) }
        val report = Crash.pending(context)!!
        assertTrue(report, "IllegalStateException" in report && "CrashTest.kt" in report && "worker" in report && BuildConfig.VERSION_NAME in report)
        assertFalse(report, "secret" in report || "kkkk" in report)
    }

    @Test fun showsItInsteadOfTheApp() {
        file.writeText("What happened")
        val main = Robolectric.buildActivity(MainActivity::class.java).create().get()
        assertTrue(main.isFinishing); assertEquals(CrashActivity::class.java.name, shadowOf(main).nextStartedActivity.component?.className)
        ActivityScenario.launch(CrashActivity::class.java).onActivity { a ->
            val found = ArrayList<android.view.View>(); a.window.decorView.findViewsWithText(found, "What happened", android.view.View.FIND_VIEWS_WITH_TEXT); assertTrue(found.any { it is TextView })
            found.clear(); a.window.decorView.findViewsWithText(found, "Open MB Books", android.view.View.FIND_VIEWS_WITH_TEXT); assertNotNull(found.firstOrNull())
        }
    }

    @Test fun findsTheWordsInABinaryReport() = assertEquals("signal 11 (SIGSEGV)\nlibquickjs.so", Crash.words(byteArrayOf(1, 2) + "signal 11 (SIGSEGV)".toByteArray() + byteArrayOf(0, 7) + "libquickjs.so".toByteArray() + byteArrayOf(3)))
}
