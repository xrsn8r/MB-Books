package app.materialbox.books

import app.materialbox.books.novels.Plugin
import app.materialbox.books.novels.PluginSource
import app.materialbox.books.novels.Plugins
import com.sun.net.httpserver.HttpServer
import eu.kanade.tachiyomi.network.interceptor.ChallengeException
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.source.model.FilterList
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Plugins in the form LNReader has them, for a made-up site. */
class PluginsTest {
    private var version = "1.9.0"; private var wall = false; private val asked = ArrayList<Pair<String, String>>()
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val at = "${x.requestURI}"; val sent = x.requestBody.readBytes().decodeToString(); synchronized(asked) { asked += at to sent + "|" + x.requestHeaders.entries.joinToString(";") { "${it.key}=${it.value.first()}" } }
            fun entry(id: String) = """{"id":"$id","name":"$id novels","site":"$home/","lang":"English","version":"$version","url":"$home/$id.js","iconUrl":""}"""
            val body: ByteArray? = when {
                at == "/list.json" -> "[${entry("tide")},${entry("liar")},{\"id\":\"half\"}]".toByteArray()
                at == "/repos/ivy/plugins/branches?per_page=100" -> """[{"name":"main"},{"name":"plugins/v1.9.0"},{"name":"plugins/v1.10.0"}]""".toByteArray()
                at == "/ivy/plugins/plugins/v1.10.0/.dist/plugins.min.json" -> "[${entry("tide")}]".toByteArray()
                at == "/tide.js" -> tide(home, version).toByteArray(); at == "/liar.js" -> tide(home, version).toByteArray(); at == "/none.js" -> "exports.default={}".toByteArray()
                wall -> null
                at == "/search" -> """<div class="n"><a href="/novel/salt"> Saltwind </a><img src="/salt.png"></div><div class="n"><a href="/novel/ferry">The Night Ferry</a></div>""".toByteArray()
                at == "/novel/salt" -> """<h1>Saltwind</h1><b class="pages">3</b>""".toByteArray()
                at.startsWith("/novel/salt?page=") -> { val p = at.last().digitToInt(); (1..2).joinToString("") { "<li><a href=/c/${(p - 1) * 2 + it}>Chapter ${(p - 1) * 2 + it}: Rain</a><i>2026-03-0$it</i></li>" }.toByteArray() }
                at.startsWith("/c/") -> "<html><body><nav>Menu</nav><div id=text><p>Caf\u00e9 <i>rain</i> fell.</p><img src='/map.png'><p>She waited.</p></div></body></html>".toByteArray(Charsets.ISO_8859_1)
                at == "/map.png" -> byteArrayOf(1, 2, 3)
                else -> null
            }
            if (wall && body == null) x.responseHeaders.add("cf-mitigated", "challenge")
            x.responseHeaders.add("Content-Type", if (at.startsWith("/c/")) "text/html; charset=iso-8859-1" else "text/html")
            x.sendResponseHeaders(if (body == null) if (wall) 403 else 404 else 200, body?.size?.toLong() ?: -1); body?.let { b -> x.responseBody.use { it.write(b) } }; x.close()
        }
        executor = java.util.concurrent.Executors.newCachedThreadPool(); start()
    }
    private val home: String get() = "http://127.0.0.1:${server.address.port}"
    private val dir = Files.createTempDirectory("plugins").toFile()
    private val http = OkHttpClient()
    private val plugins = Plugins(dir, http, { http.newBuilder().addInterceptor(CloudflareInterceptor()).build() }, { File("src/main/assets/novels.js").readText() }, home, home, { setOf("127.0.0.1") })
    @After fun stop() = server.stop(0)

    private suspend fun tide(): Plugin { val (_, all) = plugins.browse("$home/list.json"); plugins.install(all.first { it.id == "tide" }); return plugins.load().installed.single() }

    @Test fun fromAListToAChapter() = runBlocking {
        val p = tide(); assertEquals("en", p.language); assertEquals("127.0.0.1", plugins.load().lists.single().name)
        val s = plugins.sources().single(); assertEquals(p.number, s.id)
        val found = s.getSearchManga(1, "salt wind", FilterList()).mangas
        assertEquals(listOf("Saltwind" to "/novel/salt", "The Night Ferry" to "/novel/ferry"), found.map { it.title to it.url }); assertEquals("$home/salt.png", found[0].thumbnail_url)
        val (_, form) = asked.last { it.first == "/search" }; assertTrue(form, "name=\"q\"\r\n\r\nsalt wind\r\n" in form && "Referer=$home/" in form && "boundary=" in form)

        // Three pages of two chapters, asked for at the same time.
        val all = s.chapters("/novel/salt"); assertEquals((1..6).map { "$it" }, all.map { it.key }); assertEquals("/c/4", all[3].url); assertEquals("Chapter 4: Rain", all[3].name)
        assertEquals(java.time.Instant.parse("2026-03-02T00:00:00Z").toEpochMilli(), all[3].out)

        val c = s.read("/c/4"); assertEquals("<p>Café <i>rain</i> fell.</p><img src=\"/map.png\"><p>She waited.</p>", c.html); assertEquals("$home/c/4", c.url)
        assertArrayEquals(byteArrayOf(1, 2, 3), s.picture("$home/map.png", c.headers))
        assertTrue("Referer=$home/" in asked.last { it.first == "/map.png" }.second)
    }

    @Test fun theProjectsOwnPageWorksToo() = runBlocking {
        val github = Plugins(dir, http.newBuilder().build(), { http }, { "" }, home, home, { setOf("127.0.0.1") })
        val (list, all) = github.browse("https://github.com/ivy/plugins"); assertEquals("tide", all.single().id); assertTrue(list.url.endsWith("/plugins/v1.10.0/.dist/plugins.min.json"))
        try { github.browse("not a link at all"); fail() } catch (_: IOException) {}
    }

    @Test fun onlyWhatTheListSays() = runBlocking {
        val (_, all) = plugins.browse("$home/list.json"); assertEquals(listOf("liar", "tide"), all.map { it.id })
        for (p in listOf(all[0], all[1].copy(url = "$home/none.js"), all[1].copy(url = "$home/gone.js"))) { try { plugins.install(p); fail(p.url) } catch (_: IOException) {} }
        assertTrue(plugins.load().installed.isEmpty())
    }

    @Test fun settingsNewerVersionsAndOrder() = runBlocking {
        val p = tide(); val s = plugins.settings(p).single { it.key == "loud" }; assertEquals("Shout" to JsonPrimitive(false), s.label to s.value)
        plugins.set(p, "loud", JsonPrimitive(true)); assertEquals("SALTWIND", plugins.sources().single().getSearchManga(1, "x", FilterList()).mangas[0].title); assertEquals(JsonPrimitive(true), plugins.settings(p).single { it.key == "loud" }.value)
        assertEquals(0, plugins.update()); version = "1.10.0"; assertEquals(1, plugins.update()); assertEquals("1.10.0", plugins.load().installed.single().version)
        plugins.switch("tide", false); assertTrue(plugins.sources().isEmpty() && plugins.source(p.number) == null); plugins.remove(p); assertFalse(File(dir, "plugins").listFiles()!!.any { it.length() > 0 })
    }

    @Test fun aCheckForHumansIsSaidSo() = runBlocking {
        val s = plugins.source(tide()); wall = true
        for (work in listOf<suspend () -> Any>({ s.getSearchManga(1, "x", FilterList()) }, { s.chapters("/novel/salt") }, { s.read("/c/1") })) try { work(); fail() } catch (e: ChallengeException) { assertTrue(e.page.startsWith(home)) }
    }

    @Test fun theAppAndItsServicesAreOutOfReach() = runBlocking {
        // Without the test's leave, a plugin can't get to an address at home.
        val shut = Plugins(dir, http, { http }, { File("src/main/assets/novels.js").readText() }, home, home)
        val p = tide(); shut.load(); try { shut.source(p).getSearchManga(1, "x", FilterList()); fail() } catch (e: IOException) { assertTrue(e.message!!, "home network" in e.message!!) }
    }

    @Test fun theFirstChapterComesFirst() {
        fun of(vararg n: Pair<String, Double?>) = PluginSource.order(n.map { app.materialbox.books.manga.Chapter("", "/${it.first}", it.first, it.second) })
        assertEquals(listOf("1", "2", "3"), of("Three" to 3.0, "Two" to 2.0, "One" to 1.0).map { it.key })
        // Volumes that count from one again stay as they were given.
        assertEquals(listOf("a1", "a2", "b1", "b2"), of("a1" to 1.0, "a2" to 2.0, "b1" to 1.0, "b2" to 2.0).map { it.name }); assertEquals(listOf("1#/a1", "2#/a2", "1#/b1", "2#/b2"), of("a1" to 1.0, "a2" to 2.0, "b1" to 1.0, "b2" to 2.0).map { it.key })
        assertEquals("#/Afterword", of("One" to 1.0, "Afterword" to null)[1].key)
    }

    companion object {
        /** What LNReader's own build makes of a plugin looks like this. */
        fun tide(home: String, version: String) = """
var e=this&&this.__awaiter||function(e,t,r,n){return new(r||(r=Promise))((function(a,i){function o(e){try{c(n.next(e))}catch(e){i(e)}}function s(e){try{c(n.throw(e))}catch(e){i(e)}}function c(e){e.done?a(e.value):new r((function(t){t(e.value)})).then(o,s)}c((n=n.apply(e,t||[])).next())}))};
Object.defineProperty(exports,"__esModule",{value:!0});
const cheerio=require("cheerio"),{fetchApi,fetchText}=require("@libs/fetch"),{storage}=require("@libs/storage"),{NovelStatus}=require("@libs/novelStatus"),{Parser}=require("htmlparser2"),dayjs=require("dayjs").default||require("dayjs"),{FilterTypes}=require("@libs/filterInputs"),{checkResponse,PluginError}=require("@libs/pluginError");
class Tide{constructor(){this.id="tide";this.name="tide novels";this.site="$home/";this.version="$version";this.filters={sort:{type:FilterTypes.Picker}};this.pluginSettings={loud:{value:false,label:"Shout",type:"Switch"}};this.imageRequestInit={headers:{Referer:"$home/"}}}
popularNovels(){return Promise.resolve([])}
searchNovels(q,page){return e(this,void 0,void 0,function*(){const f=new FormData();f.append("q",q);const r=checkResponse(yield fetchApi(this.site+"search",{method:"POST",body:f,headers:{Referer:this.site,"Accept-Encoding":"br"}}));const c=(0,cheerio.load)(yield r.text());const loud=storage.get("loud");return c(".n").map((i,x)=>{const t=c(x).find("a").text().trim();return{name:loud?t.toUpperCase():t,path:c(x).find("a").attr("href"),cover:c(x).find("img").attr("src")}}).get()})}
parseNovel(path){return e(this,void 0,void 0,function*(){const c=cheerio.load(yield(yield fetchApi(new URL(path,this.site).href)).text());return{path,name:c("h1").text(),status:NovelStatus.Ongoing,totalPages:Number(c(".pages").text()),chapters:[]}})}
parsePage(path,page){return e(this,void 0,void 0,function*(){const h=yield fetchText(new URL(path,this.site).href+"?page="+page);const all=[];let at=null,tag="";const p=new Parser({onopentag(n,a){tag=n;if(n==="a")at={path:a.href,name:""}},ontext(t){if(tag==="a")at.name+=t;else if(tag==="i")at.releaseTime=dayjs(t+"T00:00:00Z").valueOf()},onclosetag(n){tag="";if(n==="li")all.push(at)}});p.write(h);p.end();return{chapters:all}})}
parseChapter(path){return e(this,void 0,void 0,function*(){const c=cheerio.load(yield(yield fetchApi(new URL(path,this.site).href)).text());if(!c("#text").length)throw new Error("nothing");return c("#text").html()})}
resolveUrl(path){return new URL(path,this.site).href}}
exports.default=new Tide;"""
    }
}
