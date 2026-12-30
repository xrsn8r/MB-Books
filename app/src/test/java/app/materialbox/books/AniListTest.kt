package app.materialbox.books

import app.materialbox.books.data.AniList
import app.materialbox.books.data.Far
import app.materialbox.books.data.Library
import app.materialbox.books.data.Link
import app.materialbox.books.data.Linked
import app.materialbox.books.data.Locker
import app.materialbox.books.data.Reads
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.details.AniListSignedOut
import app.materialbox.books.details.Print
import app.materialbox.books.details.Tome
import app.materialbox.books.details.Work
import app.materialbox.books.details.Works
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AniListTest {
    private data class On(val title: String, val volumes: Int?, val ended: Boolean, val next: Int? = null, val format: String = "NOVEL")
    private val there = mapOf(1 to On("Tide Mage: Part 1", 3, true, 2), 2 to On("Tide Mage: Part 2", 4, true, 3), 3 to On("Tide Mage: Part 3", null, false), 10 to On("Lantern Street", 5, true, format = "MANGA"), 11 to On("Salt and Thunder", null, false, format = "MANGA"), 12 to On("Paper Dragons", 2, true, format = "MANGA"))
    /** What the account has: status and volumes. */
    private val list = ConcurrentHashMap<Int, Pair<String, Int>>(); private val chapters = ConcurrentHashMap<Int, Int>(); private val sent = CopyOnWriteArrayList<String>(); @Volatile private var good = "token" + "t".repeat(30); @Volatile private var down = false
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val q = x.requestBody.readBytes().decodeToString(); val key = x.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer "); fun n(k: String) = Regex("\"$k\":(\\d+)").find(q)!!.groupValues[1].toInt()
            fun media(id: Int, o: On, more: String = "") = """{"id":$id,"volumes":${o.volumes},"status":"${if (o.ended) "FINISHED" else "RELEASING"}","title":{"english":"${o.title}"}$more}"""
            val (code, data) = when {
                down -> 500 to "{}"; key != null && key != good -> 400 to """{"errors":[{"message":"Invalid token","status":400}]}"""
                "Viewer" in q -> 200 to """{"Viewer":{"name":"Alex"}}"""
                "SaveMediaListEntry" in q -> { val s = Regex("\"s\":\"(\\w+)\"").find(q)!!.groupValues[1]; list[n("m")] = s to n("v"); val c = if ("\"c\":" in q) n("c") else null; c?.let { chapters[n("m")] = it }; sent += "${n("m")} $s ${n("v")}" + (c?.let { " ch $it" } ?: ""); 200 to """{"SaveMediaListEntry":{"id":1}}""" }
                "mediaListEntry" in q -> 200 to """{"Page":{"media":[${Regex("\"ids\":\\[([\\d,]*)]").find(q)!!.groupValues[1].split(',').map(String::toInt).joinToString { i -> media(i, there[i]!!, ""","mediaListEntry":${list[i]?.let { """{"status":"${it.first}","progress":${chapters[i] ?: 0},"progressVolumes":${it.second}}""" }}${if (i == 12) ""","chapters":14""" else ""}""") }}]}}"""
                "relations" in q -> there[n("id")]!!.let { o -> 200 to """{"Media":${media(n("id"), o, ""","relations":{"edges":[{"relationType":"SIDE_STORY","node":{"id":99,"type":"MANGA","format":"NOVEL"}}${o.next?.let { """,{"relationType":"SEQUEL","node":{"id":$it,"type":"MANGA","format":"NOVEL"}}""" }.orEmpty()}]}""")}}""" }
                else -> { val s = Regex("\"q\":\"([^\"]*)\"").find(q)!!.groupValues[1]; 200 to """{"Page":{"media":[${there.filter { it.value.title.contains(s, true) && (it.value.format == "NOVEL") == ("format:NOVEL" in q) }.entries.joinToString { media(it.key, it.value) }}]}}""" }
            }
            val b = (if (code == 200) """{"data":$data}""" else data).toByteArray(); x.sendResponseHeaders(code, b.size.toLong()); x.responseBody.use { it.write(b) }
        }
        start()
    }
    private val dir = Files.createTempDirectory("ani").toFile(); private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); private var clock = 1_800_000_000_000L
    private val url = "http://127.0.0.1:${server.address.port}"; private val works = Works(OkHttpClient(), url, url, url); private val library = Library(dir, scope); private val reads = Reads(dir, works, library, scope) { clock }
    private val locker = object : Locker { override fun lock(text: String) = "locked:" + text.reversed(); override fun open(locked: String) = locked.takeIf { it.startsWith("locked:") }?.drop(7)?.reversed() }
    private val ani = AniList(dir, works, reads, library, scope, locker, pauseMs = 0) { clock }
    @After fun stop() { scope.cancel(); server.stop(0) }
    private suspend fun signIn() { val state = ani.begin().substringAfter("state="); assertEquals("Alex", ani.finish("mbbooks://anilist#access_token=$good&token_type=Bearer&expires_in=31536000&state=$state")) }
    private fun manga(id: Int, volumes: Int? = there[id]!!.volumes) = Work("manga|al:$id", Print.MANGA, there[id]!!.title, volumes = volumes, running = !there[id]!!.ended, anilist = id)
    /** Has its volumes already, so nobody has to look them up. */
    private suspend fun have(w: Work): Work { reads.add(w); return w }
    private suspend fun wrong(work: suspend () -> Unit): Throwable { try { work() } catch (e: Exception) { return e }; fail("It went well"); throw AssertionError() }

    @Test fun signsInOnlyWhenAsked() = runBlocking {
        val back = "mbbooks://anilist#access_token=$good&expires_in=100"
        assertTrue("wasn't started here" in wrong { ani.finish(back) }.message!!); val page = ani.begin(); assertTrue(page, page.startsWith("https://anilist.co/api/v2/oauth/authorize?client_id=62279&response_type=token&state="))
        assertTrue("wasn't started" in wrong { ani.finish("$back&state=other") }.message!!); clock += 3_700_000; assertTrue("wasn't started" in wrong { ani.finish(back) }.message!!); clock -= 3_700_000
        assertEquals("Alex", ani.finish(back)); assertTrue("Once is enough", "wasn't started" in wrong { ani.finish(back) }.message!!)
        val file = File(dir, "anilist.json").readText(); assertFalse(good in file); assertTrue("Alex" in file)
        ani.begin(); assertTrue("didn't sign you in" in wrong { ani.finish("mbbooks://anilist#error=access_denied") }.message!!)
        ani.signOut(); assertNull(ani.state.value!!.token); assertNull(ani.state.value!!.name)
    }

    @Test fun onlyEverGoesUp() = runBlocking {
        val l = have(manga(10)); val s = have(manga(11)); val p = have(manga(12)); reads.add(Work("manga|al:77", Print.MANGA, "Only wanted", anilist = 77)); signIn()
        reads.seen(l, 2.0, true); library.add(s.info(1.0), ShelfKind.READING); ani.send(); assertEquals(listOf("10 CURRENT 2", "11 CURRENT 0"), sent.sorted()); sent.clear()
        ani.send(); assertTrue("Nothing new", sent.isEmpty()); reads.seen(l, 5.0, true); ani.send(); assertEquals(listOf("10 COMPLETED 5"), sent.toList()); sent.clear()
        // Further there than here, and what's finished there stays that way.
        list[11] = "PAUSED" to 9; reads.seen(s, 4.0, true); list[12] = "COMPLETED" to 0; reads.seen(p, 1.0, true); ani.send(); assertTrue("$sent", sent.isEmpty())
        reads.seen(s, 10.0, true); ani.send(); assertEquals(listOf("11 CURRENT 10"), sent.toList()); sent.clear(); reads.seen(s, 3.0, false); ani.send(); assertTrue("Unread here changes nothing there", sent.isEmpty()); assertEquals(Far(10), ani.state.value!!.sent[11])
    }

    @Test fun chaptersCountToo() = runBlocking {
        val p = have(manga(12)); val s = have(manga(11)); signIn(); val at = { w: Work -> Linked(5, "Lighthouse", "/s/${w.anilist}", w.title) }; reads.link(p.id, at(p)); reads.link(s.id, at(s)); ani.send(); assertTrue("Only found so far", sent.isEmpty())
        reads.chapter(s.id, "1", 3); reads.chapters(p.id, listOf("1", "2", "3.5"), true); ani.send(); assertEquals(listOf("11 CURRENT 0", "12 CURRENT 0 ch 3"), sent.sorted()); sent.clear()
        chapters[11] = 40; reads.chapters(s.id, listOf("12"), true); ani.send(); assertTrue("Further there than here", sent.isEmpty()); reads.chapters(p.id, (4..14).map { "$it" }, true, last = true); ani.send(); assertEquals(listOf("12 COMPLETED 0 ch 14"), sent.toList())
        assertEquals(ShelfKind.FINISHED, reads.kept.value!!.works.first { it.work.id == p.id }.shelf)
    }

    @Test fun partsOfOneNovel() = runBlocking {
        val w = have(Work("novel|rn:9", Print.NOVEL, "The Tide Mage", volumes = 9, anilist = 1, tomes = (1..9).map { Tome(it.toDouble()) })); signIn()
        reads.seen(w, 5.0, true); ani.send(); assertEquals(listOf("1 COMPLETED 3", "2 CURRENT 2"), sent.toList()); assertEquals(listOf(1, 4, 8), ani.state.value!!.links[w.id]!!.entries.map { it.from }); sent.clear()
        reads.seen(w, 7.0, true); ani.send(); assertEquals("The next part starts when you do", listOf("2 COMPLETED 4"), sent.toList()); sent.clear(); reads.seen(w, 8.0, true); ani.send(); assertEquals(listOf("3 CURRENT 1"), sent.toList())
    }

    @Test fun asksWhichOneItIs() = runBlocking {
        val by = have(Work.mine(Print.MANGA, "Paper Dragons", null)); val odd = have(Work.mine(Print.MANGA, "Lamp Road", null)); signIn(); reads.seen(by, 1.0, true); reads.seen(odd, 2.0, true); ani.send()
        assertEquals("One of the same name needs no question", listOf("12 CURRENT 1"), sent.toList()); assertEquals(Link(asks = true, known = 0), ani.state.value!!.links[odd.id]); sent.clear()
        ani.choose(odd, ani.options(odd, "lantern").single()); ani.send(); assertEquals(listOf("10 CURRENT 2"), sent.toList()); sent.clear()
        ani.choose(odd, null); reads.seen(odd, 3.0, true); ani.send(); assertTrue(sent.isEmpty())
    }

    @Test fun troubleOnTheWay() = runBlocking {
        val l = have(manga(10)); signIn(); reads.seen(l, 1.0, true); down = true; assertTrue("500" in wrong { ani.send() }.message!!); assertTrue(ani.state.value!!.sent.isEmpty()); down = false; ani.send(); assertEquals(listOf("10 CURRENT 1"), sent.toList())
        good = "u".repeat(30); reads.seen(l, 2.0, true); assertTrue(wrong { ani.send() } is AniListSignedOut); assertTrue(ani.state.value!!.over); ani.send(); assertEquals(1, sent.size)
        signIn(); ani.send(); assertEquals("10 CURRENT 2", sent.last())
    }

    @Test fun sendsByItself() = runBlocking {
        val l = have(manga(10)); signIn(); ani.start(); delay(200); reads.seen(l, 3.0, true); withTimeout(12_000) { while (sent.isEmpty()) delay(50) }; assertEquals(listOf("10 CURRENT 3"), sent.toList())
    }
}
