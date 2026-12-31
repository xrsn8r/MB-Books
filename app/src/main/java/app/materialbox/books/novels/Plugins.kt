package app.materialbox.books.novels

import app.materialbox.books.addons.AddonException
import app.materialbox.books.addons.AddonRuntime
import app.materialbox.books.addons.AddonWeb
import app.materialbox.books.addons.FileMemory
import app.materialbox.books.addons.text
import app.materialbox.books.data.AppJson
import app.materialbox.books.data.Store
import app.materialbox.books.data.writeWhole
import app.materialbox.books.manga.Chapter
import app.materialbox.books.manga.Chapters
import app.materialbox.books.manga.SiteCover
import app.materialbox.common.attempt
import eu.kanade.tachiyomi.network.interceptor.ChallengeException
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class PluginList(val url: String, val name: String)

/** A plugin made for LNReader: a script that reads one site with novels. */
@Serializable
data class Plugin(val id: String, val name: String, val site: String, val lang: String, val version: String, /** Its script. */ val url: String, /** The list it's from. */ val list: String) {
    /** What followed series know it by, among extensions as well. */
    val number get() = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest("lnreader $id".toByteArray())).long
    val language get() = LANGUAGES[lang.filter { it.isLetter() || it == ' ' }.lowercase().substringBefore(',')] ?: LANGUAGES.entries.firstOrNull { lang.contains(it.key, true) }?.value ?: ""

    companion object {
        /** Lists give their own names of languages. */
        private val LANGUAGES = mapOf("english" to "en", "русский" to "ru", "español" to "es", "العربية" to "ar", "türkçe" to "tr", "français" to "fr", "bahasa indonesia" to "id", "中文" to "zh", "português" to "pt", "tiếng việt" to "vi", "ไทย" to "th", "日本語" to "ja", "한국어" to "ko", "українська" to "uk", "বাংলা" to "bn", "polski" to "pl", "deutsch" to "de", "italiano" to "it", "multi" to "all")
    }
}

/** One thing you can set for a plugin. */
data class PluginSetting(val key: String, val label: String, val type: String, val value: JsonElement?, val options: List<Pair<String, String>>)

/**
 * Plugins made for LNReader, for light novels only. Like addons, and unlike extensions, they're closed off: each runs in
 * an engine of its own that has nothing but the libraries plugins expect, and the internet. That goes the same way as
 * for extensions: through your server if you want, and with the passes of sites that check for humans.
 */
class Plugins(dir: File, private val http: OkHttpClient, sites: () -> OkHttpClient, /** What plugins expect to find: see plugins/libraries.js. */ private val libraries: () -> String, private val api: String = "https://api.github.com", private val raw: String = "https://raw.githubusercontent.com", /** For tests, whose sites are here. */ private val own: () -> Set<String> = { emptySet() }, private val before: suspend () -> Unit = {}) {
    @Serializable data class Kept(val lists: List<PluginList> = emptyList(), /** Best first. */ val installed: List<Plugin> = emptyList(), /** Turned off. */ val off: Set<String> = emptySet()) { fun on(p: Plugin) = p.id !in off }
    private val store = Store(File(dir, "plugins.json"), Kept.serializer(), Kept())
    val state: StateFlow<Kept?> get() = store.value
    suspend fun load() = store.get()
    private val home = File(dir, "plugins"); private val turn = Mutex(); private val memories = HashMap<String, FileMemory>()
    private val sites by lazy(sites)

    /** What's at a link: a list itself, or the page of a project at GitHub that has one. */
    suspend fun browse(link: String): Pair<PluginList, List<Plugin>> {
        val url = where(link); val all = read(url); if (all.isEmpty()) throw IOException("There are no LNReader plugins at that link")
        val list = PluginList("$url", name(url)); store.update { k -> k.copy(lists = k.lists.filter { it.url != list.url } + list) }
        return list to all.sortedBy { it.name.lowercase() }
    }
    suspend fun forgetList(url: String) { store.update { k -> k.copy(lists = k.lists.filter { it.url != url }) } }

    private suspend fun where(link: String): HttpUrl {
        val u = link.trim().let { if ("://" in it) it else "https://$it" }.toHttpUrlOrNull()?.takeIf { it.isHttps || it.host == "127.0.0.1" } ?: throw IOException("That isn't a link to a list of plugins")
        val at = u.pathSegments.filter { it.isNotEmpty() }
        if (u.host != "github.com" || at.size < 2) return u
        val (owner, repo) = at; val name = repo.removeSuffix(".git")
        if (at.size > 4 && at[2] in setOf("blob", "raw")) return "$raw/$owner/$name/${at.drop(3).joinToString("/")}".toHttpUrlOrNull()!!
        // Projects made like LNReader's keep what they built in a branch for each version.
        val branches = (AppJson.parseToJsonElement(bytes("$api/repos/$owner/$name/branches?per_page=100".toHttpUrlOrNull()!!).decodeToString()) as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.text("name") }
        val newest = branches.filter { BUILT.matches(it) }.maxWithOrNull { a, b -> compare(a.substringAfter("plugins/v"), b.substringAfter("plugins/v")) } ?: throw IOException("That project has no list of plugins. Paste the link of the list itself.")
        return "$raw/$owner/$name/$newest/.dist/plugins.min.json".toHttpUrlOrNull()!!
    }
    private fun name(u: HttpUrl) = u.pathSegments.takeIf { u.host == "raw.githubusercontent.com" && it.size > 2 }?.let { "${it[1]} by ${it[0]}" } ?: u.host

    private suspend fun read(url: HttpUrl): List<Plugin> {
        val all = runCatching { AppJson.parseToJsonElement(bytes(url).decodeToString()) as? JsonArray }.getOrElse { if (it is kotlinx.serialization.SerializationException) null else throw it } ?: throw IOException("That isn't a list of LNReader plugins")
        return all.mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val script = url.resolve(o.text("url") ?: return@mapNotNull null)?.takeIf { it.isHttps || it.host == "127.0.0.1" } ?: return@mapNotNull null
            Plugin(o.text("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null, o.text("name") ?: return@mapNotNull null, o.text("site").orEmpty(), o.text("lang").orEmpty().filter { !it.isISOControl() && it.category != CharCategory.FORMAT }, o.text("version") ?: "1", "$script", "$url")
        }.distinctBy { it.id }
    }

    /** Adds it, or puts a newer one in its place. It's only kept when it really is what the list says. */
    suspend fun install(p: Plugin) = turn.withLock {
        val script = bytes(p.url.toHttpUrlOrNull() ?: throw IOException("Its link doesn't work")).decodeToString()
        val said = info(p, script); if (said.text("id") != p.id) throw IOException("That's another plugin than the list says")
        withContext(Dispatchers.IO) { home.mkdirs(); file(p).writeWhole(script.toByteArray()) }
        store.update { k -> k.copy(installed = if (k.installed.any { it.id == p.id }) k.installed.map { if (it.id == p.id) p else it } else k.installed + p) }; Unit
    }
    /** How many got a newer version. */
    suspend fun update(): Int {
        val k = store.get(); val all = k.lists.flatMap { l -> attempt { read(l.url.toHttpUrlOrNull()!!) }.getOrDefault(emptyList()) }
        return k.installed.count { had -> all.filter { it.id == had.id }.maxWithOrNull { a, b -> compare(a.version, b.version) }?.takeIf { compare(it.version, had.version) > 0 }?.let { attempt { install(it) }.isSuccess } == true }
    }
    suspend fun switch(id: String, on: Boolean) { store.update { it.copy(off = if (on) it.off - id else it.off + id) } }
    suspend fun move(from: Int, to: Int) { store.update { it.copy(installed = it.installed.toMutableList().apply { if (from in indices) add(to.coerceIn(0, size - 1), removeAt(from)) }) } }
    suspend fun remove(p: Plugin) = turn.withLock { store.update { k -> k.copy(installed = k.installed.filter { it.id != p.id }, off = k.off - p.id) }; withContext(Dispatchers.IO) { file(p).delete(); File(home, "${key(p)}.json").delete() }; synchronized(memories) { memories -= p.id }; Unit }

    /** All that are on, best first. */
    suspend fun sources(): List<PluginSource> = store.get().let { k -> k.installed.filter(k::on).map(::source) }
    suspend fun source(number: Long): PluginSource? = sources().firstOrNull { it.id == number }
    fun source(p: Plugin) = PluginSource(p, sites, own) { function, args, wait -> before(); val script = withContext(Dispatchers.IO) { file(p).takeIf { it.exists() }?.readText() } ?: throw IOException("Its file is gone. Add it again."); call(p, script, function, args, wait) }

    suspend fun settings(p: Plugin): List<PluginSetting> {
        val script = withContext(Dispatchers.IO) { file(p).readText() }; val memory = memory(p)
        return (info(p, script)["settings"] as? JsonObject).orEmpty().mapNotNull { (key, v) ->
            val o = v as? JsonObject ?: return@mapNotNull null; val kept = memory.get("k:$key")?.let { (AppJson.parseToJsonElement(it) as? JsonObject)?.get("value") }
            PluginSetting(key, o.text("label") ?: key, o.text("type") ?: "Text", kept ?: o["value"], (o["options"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { x -> (x.text("value") ?: return@mapNotNull null) to (x.text("label") ?: x.text("value")!!) })
        }
    }
    fun set(p: Plugin, key: String, value: JsonElement) = memory(p).set("k:$key", JsonObject(mapOf("created" to JsonPrimitive(System.currentTimeMillis()), "value" to value)).toString())

    private suspend fun info(p: Plugin, script: String) = call(p, script, "info", emptyList(), 20_000) as? JsonObject ?: throw IOException("That isn't a plugin made for LNReader")
    private suspend fun call(p: Plugin, script: String, function: String, args: List<JsonElement>, wait: Long): JsonElement? {
        var wall: ChallengeException? = null
        val web = AddonWeb(sites, own, agent = null, patienceMs = 100_000) { e -> if (e is ChallengeException) wall = e }
        val answer = try { AddonRuntime(web, "plugin", libraries).call(script, memory(p), function, *args.toTypedArray(), patienceMs = wait) }
        catch (e: AddonException) { throw wall ?: if (WALLS.any { it in e.message.orEmpty() }) ChallengeException(p.site) else if ("webview" in e.message.orEmpty().lowercase()) IOException("The site can't be read right now", e) else e }
        // Many plugins say there's nothing when they weren't let in.
        wall?.let { w -> if (empty(answer)) throw w }
        return answer
    }
    private fun empty(a: JsonElement?): Boolean = when (a) { null, JsonNull -> true; is JsonObject -> (a["novels"] ?: a["chapters"] ?: a["html"]).let { v -> v is JsonArray && v.isEmpty() || v is JsonPrimitive && v.contentOrNull.isNullOrBlank() }; else -> false }

    private fun key(p: Plugin) = MessageDigest.getInstance("SHA-256").digest(p.id.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    private fun file(p: Plugin) = File(home, "${key(p)}.js")
    private fun memory(p: Plugin) = synchronized(memories) { memories.getOrPut(p.id) { FileMemory(File(home, "${key(p)}.json").also { home.mkdirs() }) } }
    private suspend fun bytes(url: HttpUrl): ByteArray = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (r.code == 404) throw IOException("There's nothing at that link"); if (!r.isSuccessful) throw IOException("${url.host} has a problem right now (${r.code}). Try again later.")
                if (r.body.source().request(MOST + 1)) throw IOException("That's too large for a plugin"); r.body.bytes()
            }
        } catch (e: java.net.UnknownHostException) { throw IOException("${url.host} can't be reached", e) }
    }

    companion object {
        private const val MOST = 8_000_000L; private val BUILT = Regex("""plugins/v\d+(\.\d+)*"""); private val WALLS = listOf("Captcha error", "Cloudflare is blocking")
        /** 2.10.0 is newer than 2.9.1. */
        internal fun compare(a: String, b: String): Int { val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }; val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }; for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrNull(i) ?: 0).compareTo(y.getOrNull(i) ?: 0); if (d != 0) return d }; return 0 }
    }
}

/** What a plugin gave for a chapter. */
class RawText(val html: String, val url: String, val headers: Map<String, String>)

/** A site with novels, in the shape the app knows from Mihon's extensions. */
class PluginSource(val plugin: Plugin, client: OkHttpClient, own: () -> Set<String>, private val call: suspend (String, List<JsonElement>, Long) -> JsonElement?) : Source {
    override val id = plugin.number
    override val name get() = plugin.name
    override val language get() = plugin.language.let { if (it == "all") "mul" else it.ifEmpty { "und" } }
    override val supportsLatest get() = false
    @Volatile private var headers = emptyMap<String, String>()

    override suspend fun getPopularManga(page: Int) = MangasPage(emptyList(), false)
    override suspend fun getLatestUpdates(page: Int) = MangasPage(emptyList(), false)
    override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean) = throw UnsupportedOperationException()
    override suspend fun getPageList(chapter: SChapter) = throw UnsupportedOperationException()
    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        val a = call("search", listOf(JsonPrimitive(query)), 60_000) as? JsonObject; headers = a?.get("headers").texts()
        return MangasPage((a?.get("novels") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { o -> SManga.create().apply { url = o.text("path").orEmpty(); title = o.text("name").orEmpty().trim(); thumbnail_url = o.text("cover") } }, false)
    }

    private val web = AddonWeb(client, own, agent = null, patienceMs = 30_000)
    fun cover(url: String) = SiteCover(id, url, web.client, AddonWeb.tidy(headers))

    /** In reading order. */
    suspend fun chapters(path: String): List<Chapter> {
        val a = call("chapters", listOf(JsonPrimitive(path)), 240_000) as? JsonObject; val paged = (a?.get("paged") as? JsonPrimitive)?.booleanOrNull == true
        return order((a?.get("chapters") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { !it.text("path").isNullOrEmpty() }.map { o ->
            val name = o.text("name").orEmpty().trim(); val part = o.text("part")?.trim()?.takeIf { p -> !paged && p.isNotEmpty() && p.any(Char::isLetter) && !name.contains(p, true) }
            Chapter("", o.text("path")!!, listOfNotNull(part, name.ifEmpty { null }).joinToString(" · ").ifEmpty { "Chapter" }, (o["number"] as? JsonPrimitive)?.doubleOrNull ?: Chapters.number(name), (o["out"] as? JsonPrimitive)?.longOrNull ?: 0, o.text("by")?.ifBlank { null })
        })
    }

    suspend fun read(path: String): RawText { val a = call("read", listOf(JsonPrimitive(path)), 120_000) as? JsonObject; return RawText(a?.text("html").orEmpty(), a?.text("url") ?: plugin.site, a?.get("headers").texts()) }

    /** A picture in a chapter. */
    suspend fun picture(url: String, headers: Map<String, String>): ByteArray? = attempt { web.load(url, headers) }.getOrNull()

    companion object {
        private fun JsonElement?.texts() = (this as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap()

        /** Plugins give the first chapter first, but not all of them. */
        internal fun order(given: List<Chapter>): List<Chapter> {
            val once = given.distinctBy { it.url }; val n = once.mapNotNull { it.number }.zipWithNext(); val up = if (n.count { it.first > it.second } > n.count { it.first < it.second }) once.reversed() else once
            val alone = up.groupingBy { it.number }.eachCount()
            return up.map { c -> c.copy(key = if (c.number == null) "#${c.url}" else if (alone[c.number] == 1) app.materialbox.books.details.numberText(c.number) else "${app.materialbox.books.details.numberText(c.number)}#${c.url}") }
        }
    }
}
