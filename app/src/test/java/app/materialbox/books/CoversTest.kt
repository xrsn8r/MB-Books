package app.materialbox.books

import app.materialbox.books.details.Covers
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Test

class CoversTest {
    @Test fun theOneWayGoogleHasThem() {
        val asked = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                val q = x.requestURI.query.orEmpty(); asked += x.requestURI.path + "?" + q; val none = "id=none" in q
                x.responseHeaders.add("Content-Type", if (none || x.requestURI.path == "/other") "image/png" else "image/jpeg")
                val b = ByteArray(if (none || x.requestURI.path == "/other") 1269 else 50_000); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) }
            }
            start()
        }
        try {
            val http = OkHttpClient.Builder().addInterceptor(Covers { it.encodedPath == "/books/content" }).build()
            fun get(path: String) = http.newCall(Request.Builder().url("http://127.0.0.1:${server.address.port}$path").build()).execute().use { it.code to it.body.bytes().size }
            assertEquals(200 to 50_000, get("/books/content?id=some&zoom=2")); assertEquals("/books/content?id=some&zoom=1&fife=w640", asked.single())
            assertEquals(404, get("/books/content?id=none&zoom=2").first)
            // Small pictures of others are what they are.
            assertEquals(200 to 1269, get("/other?id=1"))
        } finally { server.stop(0) }
    }
}
