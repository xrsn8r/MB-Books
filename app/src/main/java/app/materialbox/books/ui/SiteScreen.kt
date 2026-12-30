package app.materialbox.books.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri

/** The site of an extension itself, to show it that you're human or to sign in. What it remembers counts for the extension too. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SiteScreen(url: String, onBack: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }; var older by remember { mutableStateOf(false) }
    BackHandler(older) { web?.goBack() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(18.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(BackIcon, "Back", onClick = onBack); Spacer(Modifier.width(14.dp)); Column { Text(url.toUri().host.orEmpty(), style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Go back once the site lets you in", style = MaterialTheme.typography.bodyMedium, color = quiet) } }
        AndroidView({ c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    // Stays on the web: a site can't open other apps from here.
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme !in setOf("http", "https")
                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { older = view.canGoBack() }
                }
                loadUrl(url); web = this
            }
        }, Modifier.fillMaxSize(), onRelease = { it.destroy() })
    }
}
