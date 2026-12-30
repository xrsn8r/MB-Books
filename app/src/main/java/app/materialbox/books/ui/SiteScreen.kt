package app.materialbox.books.ui

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import app.materialbox.common.attempt
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import android.webkit.WebResourceResponse
import android.webkit.WebResourceError
import android.webkit.HttpAuthHandler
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
fun SiteScreen(url: String, /** Only to be let in: it closes by itself then. */ check: Boolean = false, onBack: () -> Unit) {
    val app = LocalAppContainer.current; var ready by remember { mutableStateOf<Result<Unit>?>(null) }; var inside by remember { mutableStateOf(false) }; val back by rememberUpdatedState(onBack)
    // What another browser was given doesn't count for this one.
    LaunchedEffect(url) { url.toHttpUrlOrNull()?.let { app.passes.forget(it) }; ready = attempt { app.through.ready() } }
    if (check) LaunchedEffect(ready) {
        if (ready?.isSuccess != true) return@LaunchedEffect; val had = withContext(Dispatchers.IO) { app.passes.pass(url) }
        while (!inside) { delay(400); val has = withContext(Dispatchers.IO) { app.passes.pass(url) }; if (has != null && has != had) inside = true }
        withContext(Dispatchers.IO) { app.passes.keep() }; delay(300); back()
    }
    var web by remember { mutableStateOf<WebView?>(null) }; var older by remember { mutableStateOf(false) }
    BackHandler(older) { web?.goBack() }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(18.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(BackIcon, "Back", onClick = onBack); Spacer(Modifier.width(14.dp)); Column { Text(url.toUri().host.orEmpty(), style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (!check) "Go back once the site lets you in" else if (inside) "You're in" else "This closes by itself once the site lets you in", style = MaterialTheme.typography.bodyMedium, color = quiet) } }
        val r = ready ?: return@Column
        r.exceptionOrNull()?.let { Nothing("The site can't be opened", it.message.orEmpty(), Modifier.padding(top = 60.dp)); return@Column }
        AndroidView({ c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    // Android may tell of an error before it tells that the page started, so what failed is known by its address.
                    private val failed = HashSet<String>()
                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) { if (request.isForMainFrame) failed += "${request.url}" }
                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) { if (request.isForMainFrame) failed += "${request.url}" }
                    // Without a check there's nothing to wait for. With one, it's the site's pass that counts.
                    override fun onPageFinished(view: WebView, url: String?) { if (url != null && url !in failed) inside = true }
                    override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String?, realm: String?) { if (realm == app.through.realm) app.through.signIn.let { (n, p) -> handler.proceed(n, p) } else super.onReceivedHttpAuthRequest(view, handler, host, realm) }
                    // Stays on the web: a site can't open other apps from here.
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme !in setOf("http", "https")
                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { older = view.canGoBack() }
                }
                loadUrl(url); web = this
            }
        }, Modifier.fillMaxSize(), onRelease = { it.destroy() })
    }
}
