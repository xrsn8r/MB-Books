package app.materialbox.books.manga

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okio.Buffer
import java.io.IOException

/** A cover at the site of an extension or plugin. It's asked for like everything else there: the same way, and as the same browser. */
class SiteCover(val source: Long, val url: String, private val client: OkHttpClient, private val headers: Headers) {
    constructor(s: HttpSource, url: String) : this(s.id, url, s.client, s.headers)
    class Keys : Keyer<SiteCover> { override fun key(data: SiteCover, options: Options) = "${data.source} ${data.url}" }
    class Fetching : Fetcher.Factory<SiteCover> {
        override fun create(data: SiteCover, options: Options, imageLoader: ImageLoader) = object : Fetcher {
            override suspend fun fetch(): FetchResult = runInterruptible(Dispatchers.IO) {
                data.client.newCall(Request.Builder().url(data.url).headers(data.headers).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("No cover (${r.code})")
                    val b = Buffer().apply { writeAll(r.body.source()) }
                    SourceFetchResult(ImageSource(b, options.fileSystem), r.body.contentType()?.toString(), DataSource.NETWORK)
                }
            }
        }
    }
}
