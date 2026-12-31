package app.materialbox.books

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import app.materialbox.books.ai.AiModel
import app.materialbox.common.Family
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** With MaterialBox and MB Music on the same phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class FamilyWalkTest : Pages() {
    abstract class Other(private val line: String, private val name: String?) : ContentProvider() {
        override fun call(method: String, arg: String?, extras: Bundle?) = when (method) {
            Family.ACCOUNT -> name?.let { Bundle().apply { putString("server", "http://127.0.0.1:1"); putString("profile", "me"); putString("name", it); putLong("color", 0xFF2563EB); putString("avatar", "fox"); putBoolean("aiKey", true) } }
            Family.TASTE -> Bundle().apply { putStringArrayList("lines", arrayListOf(line)) }
            Family.AI_KEY -> Bundle().apply { putString("key", "a-shared-one") }
            else -> null
        }
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }
    class Films : Other("Watched: Lantern Street (2020)", "Alex")
    class Music : Other("Listens to: Saltwind", null)

    private fun others() {
        for (id in listOf(app.packageName, "app.materialbox", "app.materialbox.music")) shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = id; applicationInfo = ApplicationInfo().apply { packageName = id }
            signingInfo = SigningInfo(1, listOf(Signature(byteArrayOf(7))), null, null); @Suppress("DEPRECATION") signatures = arrayOf(Signature(byteArrayOf(7)))
        })
        Robolectric.buildContentProvider(Films::class.java).create("app.materialbox.family"); Robolectric.buildContentProvider(Music::class.java).create("app.materialbox.music.family")
    }
    private fun there(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun continuesWithTheAccountAndLeadsToTheOthers() {
        others(); fill(); show(); until("the offer") { compose.mainClock.advanceTimeBy(500); there("Continue as Alex?") }; settle(20); shot("family-offer", true); assertTrue(there("MaterialBox is signed in on this phone"))
        press("Not now"); settle(20); tap("Settings"); settle(20); assertFalse("Only asked once", there("Continue as Alex?")); shot("family-settings")
        tap("Your apps"); until("the apps") { compose.mainClock.advanceTimeBy(500); there("You're here") }; settle(20); shot("family-apps", true); press("MB Music"); assertEquals("app.materialbox.music", shadowOf(app).nextStartedActivity.component?.packageName)
        see("Your library and places on all your devices"); press("Your library and places on all your devices"); until("the account") { compose.mainClock.advanceTimeBy(500); there("MaterialBox is signed in on this phone") }; settle(20); shot("family-sync", true)
    }

    @Test fun countsWhatYouWatchAndPlayOnceAllowed() {
        others(); fill(); run { container.prefs.update { it.copy(aiKey = "made-up", aiModel = AiModel("m/x", "Small")) } }; show(); until("suggestions") { asked.isNotEmpty() }; settle(20)
        assertTrue("Not without asking", asked.none { "Lantern Street" in it || "Saltwind" in it }); until("the offer") { compose.mainClock.advanceTimeBy(500); there("Continue as Alex?") }; press("Not now"); settle(20)
        tap("Settings"); settle(); see("What you watch and play"); settle(); shot("family-taste")
        compose.onNodeWithContentDescription("What you watch and play").assertExists(); tap("What you watch and play"); until("the switch") { container.prefs.value.value!!.aiFamily }
        val before = asked.size; container.picks.refresh(); until("new ones") { asked.size > before && !container.picks.work.value.busy }
        asked.last().let { assertTrue(it, "film app" in it && "Watched: Lantern Street (2020)" in it && "Listens to: Saltwind" in it) }
    }

    @Test fun opensTheBookOfAFilm() {
        others(); fill(); show(); until("the offer") { compose.mainClock.advanceTimeBy(500); there("Continue as Alex?") }; press("Not now"); settle(20)
        container.scope.launch { container.asked.emit("Paper Kites" to """{"id":"tt1","type":"movie","title":"Paper Kites"}""") }
        until("the book") { there("The book of Paper Kites") }; settle(20); compose.onAllNodesWithText("Kites").onFirst().assertIsDisplayed(); shot("family-book")
        container.scope.launch { container.asked.emit("Nowhere" to """{"id":"tt9","type":"movie","title":"Nowhere"}""") }
        until("a search") { there("No book is known for it") }
    }
}
