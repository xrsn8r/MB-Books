package app.materialbox.books

import app.materialbox.books.ai.AiModel
import app.materialbox.books.data.Prefs
import app.materialbox.books.data.Store
import app.materialbox.books.sync.BooksSync
import app.materialbox.books.sync.KeySync
import org.junit.Assert.assertFalse
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** With MB_SYNC_SERVER set to the start script of a built MaterialBox server, it runs against a fresh one instead of a stand-in. */
class KeySyncTest {
    private val script: String? = System.getenv("MB_SYNC_SERVER")
    private val dir: File = Files.createTempDirectory("keysync").toFile(); private val http = OkHttpClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val records = linkedMapOf<String, JsonObject>(); private var seq = 0; private val tokens = mutableSetOf("box")
    private val fake = if (script != null) null else HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { x ->
            val sent = x.requestBody.readBytes().decodeToString(); val token = x.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ")
            val (code, text) = synchronized(records) { answer(x.requestURI.path, sent, token) }
            val b = text.toByteArray(); x.sendResponseHeaders(code, if (b.isEmpty()) -1 else b.size.toLong()); x.responseBody.use { if (b.isNotEmpty()) it.write(b) }
        }
        start()
    }
    private fun answer(path: String, sent: String, token: String?): Pair<Int, String> = when {
        path == "/api/pair/claim" -> if ("ABCD-2345" in sent) 200 to """{"code":"X","secret":"s","expiresInSeconds":60,"intervalSeconds":0}""" else 400 to """{"error":"That code is wrong or has expired"}"""
        path == "/api/pair/poll" -> { tokens += "books"; 200 to """{"token":"books","profiles":[]}""" }
        token !in tokens -> 401 to ""
        path == "/api/logout" -> { tokens -= token!!; 204 to "" }
        path == "/api/sync" -> {
            val o = Json.parseToJsonElement(sent).jsonObject; assertEquals("_account", o["profile"]!!.jsonPrimitive.content)
            for (c in o["changes"]!!.jsonArray.map { it.jsonObject }) { val k = c["key"]!!.jsonPrimitive.content; if ((records[k]?.get("updatedAt")?.jsonPrimitive?.long ?: 0) < c["updatedAt"]!!.jsonPrimitive.long) { records[k] = c; seq++ } }
            200 to """{"seq":$seq,"changes":[${records.values.joinToString(",")}],"more":false}"""
        }
        else -> 404 to ""
    }
    private val port = fake?.address?.port ?: 18793
    private val real = script?.let { ProcessBuilder(it).redirectErrorStream(true).redirectOutput(File(dir, "log")).apply { environment() += mapOf("MB_PORT" to "$port", "MB_DATA" to dir.path) }.start() }
    private val home = "http://127.0.0.1:$port"

    private fun ask(path: String, body: String, token: String? = null): String =
        http.newCall(Request.Builder().url(home + path).post(body.toRequestBody("application/json".toMediaType())).apply { token?.let { header("Authorization", "Bearer $it") } }.build()).execute().use { check(it.isSuccessful) { "$path ${it.code}" }; it.body.string() }
    private fun field(json: String, name: String) = Json.parseToJsonElement(json).jsonObject[name]!!.jsonPrimitive.content
    /** MaterialBox on another device. */
    private val box: String by lazy {
        if (script == null) return@lazy "box"
        repeat(100) { if (runCatching { http.newCall(Request.Builder().url("$home/api/health").build()).execute().close() }.isSuccess) return@repeat; Thread.sleep(100) }
        val once = ProcessBuilder(script, "code").redirectError(File(dir, "code.log")).apply { environment() += mapOf("MB_DATA" to dir.path) }.start().inputStream.reader().readText().trim().lines().last()
        field(ask("/api/recovery", """{"code":"$once","deviceName":"MaterialBox"}"""), "token")
    }
    private fun code() = if (script == null) "ABCD-2345" else field(ask("/api/pair/offer", """{"direct":true}""", box), "code")
    private fun boxHas(): Map<String, String?> = Json.parseToJsonElement(ask("/api/sync", """{"profile":"_account","since":0,"changes":[]}""", box)).jsonObject["changes"]!!.jsonArray.map { it.jsonObject }.associate { it["key"]!!.jsonPrimitive.content to it["value"]?.jsonPrimitive?.contentOrNull }
    private fun boxSets(name: String, value: String) { Thread.sleep(3); ask("/api/sync", """{"profile":"_account","since":0,"changes":[{"kind":"setting","key":"$name","value":${JsonPrimitive(value)},"updatedAt":${System.currentTimeMillis()}}]}""", box) }

    private class Phone(val prefs: Store<Prefs>, val account: BooksSync, val sync: KeySync) {
        suspend fun signIn(at: String, code: String) { account.awaitCode(account.claimCode(at, code)); sync.sync() }
        suspend fun signOut() { account.signOut(); sync.sync() }
        val signedIn get() = account.state.value.signedIn
    }
    private fun phone(name: String, start: Prefs = Prefs()): Phone {
        val prefs = Store(File(dir, "$name.json"), Prefs.serializer(), start); val account = BooksSync(http, File(dir, "$name-account.json"), scope, name, emptyList())
        return Phone(prefs, account, KeySync(http, File(dir, "$name-sync.json"), prefs, scope, { account.signIn }, { account.signOut() }))
    }
    private val model = """{"id":"m/small","name":"Small","promptPrice":1.0E-7,"completionPrice":4.0E-7,"structured":true,"lowEffort":true,"limitsTokens":true,"maxAnswer":8000,"canSkipThinking":true,"later":1}"""

    @After fun stop() { scope.cancel(); fake?.stop(0); real?.destroy(); real?.waitFor() }

    @Test fun takesTheKeyFromMaterialBoxAndGivesItBack() = runBlocking {
        boxSets("openrouter_key", "sk-one"); boxSets("openrouter_model", model); boxSets("tmdb_key", "other")
        val p = phone("a", Prefs(aiKey = "sk-old"))
        try { p.signIn(home, "WRNG-2222"); fail() } catch (e: IOException) { assertEquals("That code is wrong or has expired", e.message) }
        p.signIn(home, code())
        // What the account has comes first.
        assertEquals("sk-one", p.prefs.get().aiKey); assertEquals(AiModel("m/small", "Small", 1e-7, 4e-7, structured = true, lowEffort = true, canSkipThinking = true, maxAnswer = 8000), p.prefs.get().aiModel); assertNull(p.sync.state.value!!.problem)
        // Taking it over isn't a change of its own: nothing goes back.
        p.sync.sync(); assertEquals(model, boxHas()["openrouter_model"])

        p.prefs.update { it.copy(aiKey = "sk-two") }; Thread.sleep(3); p.sync.sync(); assertEquals("sk-two", boxHas()["openrouter_key"]); assertEquals("other", boxHas()["tmdb_key"])
        boxSets("openrouter_key", "sk-three"); p.sync.sync(); assertEquals("sk-three", p.prefs.get().aiKey)
        // Removed there, then here.
        boxSets("openrouter_key", ""); p.sync.sync(); assertNull(p.prefs.get().aiKey); assertNotNull(p.prefs.get().aiModel)
        p.prefs.update { it.copy(aiKey = "sk-four") }; p.sync.sync(); p.prefs.update { it.copy(aiKey = null) }; Thread.sleep(3); p.sync.sync(); assertEquals("", boxHas()["openrouter_key"])
        // A model this version can't read isn't touched.
        boxSets("openrouter_model", "later"); p.sync.sync(); assertEquals("m/small", p.prefs.get().aiModel!!.id); assertEquals("later", boxHas()["openrouter_model"])

        p.prefs.update { it.copy(aiKey = "sk-five") }; p.signOut(); p.sync.sync(); assertEquals("sk-five", p.prefs.get().aiKey); assertEquals("", boxHas()["openrouter_key"]); assertFalse(p.signedIn)
    }

    @Test fun theKeyCanStayOutOfIt() = runBlocking {
        boxSets("openrouter_key", "sk-one"); val p = phone("a", Prefs(aiKey = "sk-mine", shareKey = false)); p.signIn(home, code())
        assertEquals("sk-mine", p.prefs.get().aiKey); assertEquals("sk-one", boxHas()["openrouter_key"])
        p.prefs.update { it.copy(shareKey = true) }; p.sync.sync(); assertEquals("sk-one", p.prefs.get().aiKey)
    }

    @Test fun bringsAlongAKeyTheAccountDoesntHave() = runBlocking {
        val p = phone("a", Prefs(aiKey = "sk-mine", aiModel = AiModel("m/small", "Small", 1e-7, 4e-7, structured = true, maxAnswer = 16_000)))
        p.signIn(home, code()); assertEquals("sk-mine", boxHas()["openrouter_key"])
        val m = Json.parseToJsonElement(boxHas()["openrouter_model"]!!).jsonObject; assertEquals("4.0E-7", m["completionPrice"]!!.jsonPrimitive.content); assertEquals("true", m["limitsTokens"]!!.jsonPrimitive.content)
        // A second phone gets both.
        val q = phone("b"); q.signIn(home, code()); assertEquals("sk-mine", q.prefs.get().aiKey); assertEquals(p.prefs.get().aiModel, q.prefs.get().aiModel)
    }

    @Test fun signedOutByTheServer() = runBlocking {
        val p = phone("a", Prefs(aiKey = "sk-mine")); p.signIn(home, code())
        if (script != null) return@runBlocking
        synchronized(records) { tokens -= "books" }; p.sync.sync()
        assertFalse(p.signedIn); assertEquals("sk-mine", p.prefs.get().aiKey)
    }
}
