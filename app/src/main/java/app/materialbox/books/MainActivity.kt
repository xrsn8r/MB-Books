package app.materialbox.books

import app.materialbox.common.Family
import app.materialbox.books.data.AppStyle
import app.materialbox.books.data.AniList
import android.content.Intent
import app.materialbox.common.askedByVoice
import app.materialbox.books.player.ListeningService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.ui.AppRoot
import app.materialbox.books.ui.BooksTheme
import app.materialbox.books.ui.LocalAppContainer
import app.materialbox.books.ui.collectAsLive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = (application as BooksApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Crash.shown(this)) return
        enableEdgeToEdge()
        if (savedInstanceState == null) open(intent)
        setContent {
            // One frame at most: the settings are a small file.
            val prefs by app.prefs.value.collectAsLive(); val p = prefs ?: return@setContent
            val glass = p.style == AppStyle.GLASS
            val dark = glass || when (p.theme) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
            LaunchedEffect(dark) { val none = android.graphics.Color.TRANSPARENT; val style = if (dark) SystemBarStyle.dark(none) else SystemBarStyle.light(none, none); enableEdgeToEdge(style, style) }
            CompositionLocalProvider(LocalAppContainer provides app) { BooksTheme(p.theme, p.pureBlack, glass) { AppRoot() } }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); open(intent) }
    override fun onResume() { super.onResume(); if (!isFinishing) { app.updates.appOpened(); app.keySync.appOpened(); app.aniList.request(); app.sync.request(500) } }
    override fun onStop() { super.onStop(); if (Crash.pending(this) == null) app.sync.flush() }

    private fun open(intent: Intent) {
        if (askedByVoice(this, intent, ListeningService::class.java)) return
        if (intent.action == Family.OPEN) {
            val title = Family.text(intent, Family.TITLE) ?: return; val item = Family.text(intent, Family.ITEM, 20_000)
            lifecycleScope.launch { app.asked.subscriptionCount.first { it > 0 }; app.asked.emit(title to item) }; return
        }
        val uri = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW } ?: return
        // Back from AniList. The address holds the sign-in, so it doesn't stay with the page.
        if (uri.scheme == AniList.BACK) { val said = uri.toString(); intent.data = null; app.signedIn(said); return }
        // The pages have to be there to hear about it.
        lifecycleScope.launch { app.opened.subscriptionCount.first { it > 0 }; app.opened.emit(uri) }
    }
}
