@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package app.materialbox.books

import android.app.Application
import app.materialbox.books.manga.Chapters
import app.materialbox.books.manga.ExtensionFiles
import app.materialbox.books.manga.Extensions
import app.materialbox.books.manga.Inspected
import app.materialbox.testext.Lighthouse
import com.sun.net.httpserver.HttpServer
import eu.kanade.tachiyomi.source.model.SChapter
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ExtensionsTest {
    private val key = "ab".repeat(32); private var code = 3; private var signed = key; private var pkg = "x.light"; private var lib = 1.6; private var opened = 0; private var down = 0; private var broken: Throwable? = null
    private fun item(p: String, name: String, version: String = "1.6.$code", nsfw: Int = 0) = """{"name":"Tachiyomi: $name","pkg":"$p","apk":"$p.apk","lang":"en","code":$code,"version":"$version","nsfw":$nsfw,"sources":[{"id":"1","lang":"en","name":"$name","baseUrl":"https://a.example"}]}"""
    private fun packed(): ByteArray {
        fun part(n: Int, b: ByteArray): ByteArray { val o = ByteArrayOutputStream(); fun v(x: Int) { var i = x; while (i > 127) { o.write((i and 127) or 128); i = i shr 7 }; o.write(i) }; v((n shl 3) or 2); v(b.size); o.write(b); return o.toByteArray() }
        fun part(n: Int, s: String) = part(n, s.toByteArray())
        fun n(n: Int, x: Int) = byteArrayOf((n shl 3).toByte(), x.toByte())
        val site = n(1, 7) + part(2, "Lighthouse") + part(3, "en") + part(4, "https://a.example")
        val e = part(1, "Lighthouse") + part(2, "x.light") + part(3, part(1, "../files/light.apk") + part(2, "i.png")) + part(4, "1.6") + n(5, 3) + part(6, "1.6.3") + n(7, 3) + part(8, site)
        return part(1, "Packed") + part(2, "P") + part(3, "AB:".repeat(32).trimEnd(':')) + part(101, part(1, e))
    }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            if (down > 0 && x.requestURI.path.endsWith(".apk")) { down--; x.sendResponseHeaders(500, -1); x.close(); return@createContext }
            val b: ByteArray? = when (x.requestURI.path) {
                "/old/repo.json" -> """{"meta":{"name":"Old shelf","shortName":"O","website":"https://a.example","signingKeyFingerprint":"$key"}}""".toByteArray()
                "/old/index.min.json" -> "[${item("x.light", "Lighthouse")},${item("x.dark", "Dark", "1.4.9", 1)}]".toByteArray()
                "/moved/repo.json" -> """{"index_v2":"new.pb","meta":{"name":"Old shelf","shortName":"O","website":"https://a.example","signingKeyFingerprint":"$key"}}""".toByteArray()
                "/moved/new.pb" -> ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(packed()) } }.toByteArray()
                "/new/index.json" -> """{"name":"New shelf","badgeLabel":"N","signingKey":"$key","contact":{"website":"https://a.example"},"extensionList":{"extensions":[{"name":"Lighthouse","packageName":"x.light","resources":{"apkUrl":"light.apk","iconUrl":"i.png"},"extensionLib":"1.6","versionCode":"3","versionName":"1.6.3","contentWarning":"CONTENT_WARNING_SAFE","sources":[{"id":"7","name":"Lighthouse","language":"en","homeUrl":"https://a.example"},{"id":"8","name":"Phare","language":"fr","homeUrl":"https://a.example"}]}]}}""".toByteArray()
                "/old/apk/x.light.apk" -> "not really an app".toByteArray()
                "/page" -> "<html>".toByteArray(); else -> null
            }
            x.sendResponseHeaders(if (b == null) 404 else 200, b?.size?.toLong() ?: -1); x.responseBody.use { o -> b?.let(o::write) }
        }; start()
    }
    private val home = "http://127.0.0.1:${server.address.port}"; private val dir = Files.createTempDirectory("ext").toFile()
    private val files = object : ExtensionFiles { override fun inspect(apk: File) = if (apk.exists()) Inspected(pkg, code.toLong(), lib, signed, listOf(".A")) else null; override fun open(apk: File, what: Inspected) = listOf(broken?.let { throw it } ?: Lighthouse()).also { opened++ } }
    private fun fresh() = Extensions(RuntimeEnvironment.getApplication(), dir, OkHttpClient(), files); private val all = fresh()
    /** The app does this as it starts. */
    @org.junit.Before fun start() = RuntimeEnvironment.getApplication().let { Extensions.prepare(it, eu.kanade.tachiyomi.network.NetworkHelper(it)) }
    @After fun stop() { server.stop(0); dir.deleteRecursively() }
    private suspend fun wrong(work: suspend () -> Unit): String { try { work() } catch (e: Exception) { return e.message.orEmpty() }; fail("It went well"); throw AssertionError() }

    @Test fun everyKindOfList() = runBlocking {
        val (r, old) = all.browse("$home/old/index.min.json"); assertEquals("Old shelf", r.name); assertEquals(listOf("Dark", "Lighthouse"), old.map { it.name }); assertTrue(old[0].adult); assertFalse("Made for an older one", old[0].fits); assertTrue(old[1].fits); assertEquals("$home/old/apk/x.light.apk", old[1].apk)
        assertEquals("The same again", 2, all.browse(r.url).second.size); assertEquals(1, all.state.value!!.repos.size)
        val new = all.browse("$home/new/index.json").second.single(); assertEquals("$home/new/light.apk", new.apk); assertEquals("Two languages", "all", new.lang); assertTrue(new.fits); assertFalse(new.adult)
        val (m, moved) = all.browse("$home/moved/index.min.json"); assertEquals("Packed", m.name); assertEquals(key, m.key); assertEquals("$home/files/light.apk", moved.single().apk); assertTrue(moved.single().adult); assertEquals(3L, moved.single().code)
        assertTrue("isn't a list" in wrong { all.browse("$home/page") }); assertTrue("nothing at that link" in wrong { all.browse("$home/none") }); assertTrue(wrong { all.browse("hello there") }.isNotEmpty()); assertEquals(3, all.state.value!!.repos.size)
    }

    @Test fun onlyWhatYouTrust() = runBlocking {
        val e = all.browse("$home/old/index.min.json").second.last(); assertTrue("trust" in wrong { all.install(e) }); assertEquals(0, opened); all.trust(e.key)
        signed = "cd".repeat(32); assertTrue("isn't signed" in wrong { all.install(e) }); signed = key; pkg = "x.other"; assertTrue("isn't signed" in wrong { all.install(e) }); pkg = "x.light"; lib = 1.5; assertTrue("another version" in wrong { all.install(e) }); lib = 1.6
        assertEquals("Nothing ran and nothing stayed", 0, opened); assertTrue(all.state.value!!.installed.isEmpty()); assertTrue(File(dir, "extensions").listFiles()!!.isEmpty())
        assertEquals("Lighthouse", all.install(e).single().name); val f = File(dir, "extensions/x.light.apk"); assertTrue(f.exists()); assertFalse("Android wants it that way", f.canWrite() && System.getProperty("user.name") != "root")
        // Somebody swapped the file while the app was closed.
        val again = fresh(); signed = "cd".repeat(32); assertTrue(again.sources().isEmpty()); assertTrue("who you trusted" in again.problems.value["x.light"]!!); signed = key; assertEquals(1, fresh().sources().size)
    }

    @Test fun oneThatCannotStartSaysWhy() = runBlocking {
        val e = all.browse("$home/old/index.min.json").second.last(); all.trust(e.key); down = 2; all.install(e); assertEquals("It tried again by itself", 0, down); down = 9; assertTrue("127.0.0.1 has a problem right now (500)" in wrong { all.install(e) }); down = 0
        broken = ExceptionInInitializerError(NoClassDefFoundError("Lx/y/Missing;")); val again = fresh(); assertTrue("The others go on", again.sources().isEmpty()); assertTrue("can't start" in again.problems.value["x.light"]!!); again.each().single().let { (x, r) -> assertEquals("Lighthouse", x.name); assertTrue("can't start" in r.exceptionOrNull()!!.message!!) }
        val x = again.sources(e).exceptionOrNull() as app.materialbox.books.manga.NotWorking
        assertEquals("NoClassDefFoundError: Lx/y/Missing;", x.reason); assertTrue("Lighthouse 1.6.3 (x.light)" in x.report); assertFalse("Your repositories stay out of it", home in x.report)
    }

    @Test fun updatesSwitchesAndRemoves() = runBlocking {
        val e = all.browse("$home/old/index.min.json").second.last(); all.trust(e.key); val id = all.install(e).single().id; assertEquals(0, all.update()); code = 4; assertEquals(1, all.update()); assertEquals(4L, all.state.value!!.installed.single().code)
        code = 2; assertEquals("Never an older one", 0, all.update()); assertTrue("newer" in wrong { all.install(e.copy(code = 2)) })
        all.hide(id, true); assertTrue(all.sources().isEmpty()); all.hide(id, false); all.switch(e.pkg, false); assertTrue(all.sources().isEmpty()); assertEquals(null, all.source(id)); all.switch(e.pkg, true); assertEquals(id, all.source(id)!!.id)
        all.remove(e.pkg); assertTrue(all.sources().isEmpty()); assertFalse(File(dir, "extensions/x.light.apk").exists())
    }

    @Suppress("DEPRECATION")
    private fun ch(n: Float, by: String? = null, title: String = "Chapter $n") = SChapter.create().apply { url = "/$n/$by/$title"; name = title; chapter_number = n; scanlator = by }
    @Test fun chaptersInOrder() {
        assertEquals("Newest first there", listOf("1", "2", "2.5", "3"), Chapters.order(listOf(ch(3f), ch(2.5f), ch(2f), ch(1f))).map { it.key })
        assertEquals("Two groups, once", listOf("1" to "A", "2" to "B"), Chapters.order(listOf(ch(2f, "A"), ch(2f, "B"), ch(1f, "A"))).map { it.key to it.by })
        assertEquals("A new season starts over", listOf(1.0, 2.0, 1.0, 2.0), Chapters.order(listOf(ch(2f, "A", "S2 2"), ch(1f, "A", "S2 1"), ch(2f, "A", "S1 2"), ch(1f, "A", "S1 1"))).map { it.number }); assertEquals(4, Chapters.order(listOf(ch(2f, "A", "S2 2"), ch(1f, "A", "S2 1"), ch(2f, "A", "S1 2"), ch(1f, "A", "S1 1"))).map { it.key }.toSet().size)
        assertEquals(listOf("Prologue", "Ch. 1", "Notice"), Chapters.order(listOf(ch(-1f, title = "Notice"), ch(-1f, title = "Ch. 1"), ch(-1f, title = "Prologue"))).map { it.name })
        for ((name, n) in listOf("Vol.1 Ch. 4: Lamps" to 4.0, "Chapter 12.5" to 12.5, "Season 2 - 31" to 31.0, "Episode 7" to 7.0, "#10 The sea" to 10.0, "Night 567: Down" to 567.0, "Afterword" to null, "Volume 3" to null)) assertEquals(name, n, Chapters.number(name))
    }
}
