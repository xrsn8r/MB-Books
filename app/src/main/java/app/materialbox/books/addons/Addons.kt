package app.materialbox.books.addons

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import app.materialbox.books.data.AppJson
import app.materialbox.books.data.Language
import app.materialbox.books.data.Store
import app.materialbox.books.data.writeWhole
import app.materialbox.common.attempt
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** An addon as its repository lists it. */
@Serializable
data class Listed(
    val id: String, val name: String, val version: String, val description: String, val books: Boolean, val audio: Boolean,
    /** It finds things that a service such as TorBox has to fetch. */ val needsDebrid: Boolean, val script: String, val language: String? = null,
)

/** One you've installed. The order of the list is the order they're asked in. */
@Serializable
data class Installed(val repo: String, val addon: Listed, val on: Boolean = true)

@Serializable
data class Repository(val url: String, val name: String)

@Serializable
data class AddonBook(val books: List<Installed> = emptyList(), val repos: List<Repository> = emptyList())

/** A setting an addon asks for. */
data class AddonSetting(val id: String, val label: String, val kind: Kind, val default: String, val hint: String?, val options: List<Pair<String, String>>, val about: String? = null) {
    enum class Kind { TEXT, SECRET, SWITCH, CHOICE, /** Only something to read. */ NOTE, /** Something this app can't do. */ OTHER }
}

/** Something an addon found. [raw] goes back to it unchanged when you choose this one. */
data class Copy(
    val addon: String, val addonName: String, val id: String, val title: String, val author: String?, val cover: String?, val about: String?,
    val format: String?, val size: String?, val audio: Boolean, val raw: JsonObject, /** Empty when it can't be told. */ val languages: Set<Language> = emptySet(),
)

/** What there is to download: the parts of an audiobook in order, or one book. */
data class Resolved(val files: List<RemotePart>, /** For a service such as TorBox. */ val debrid: List<String> = emptyList())
data class RemotePart(val url: String, val name: String, val title: String?, val headers: Map<String, String>)

/**
 * Addons in the format of the Cinder reader. Nothing is installed until you do it yourself, from a repository you add.
 */
class Addons(private val dir: File, private val http: OkHttpClient) {
    private val store = Store(File(dir, "addons.json"), AddonBook.serializer(), AddonBook())
    val state get() = store.value
    private val scripts = File(dir, "scripts"); private val kept = File(dir, "kept")
    private val memories = ConcurrentHashMap<String, FileMemory>()

    suspend fun load() = store.get()
    val damaged get() = store.damaged
    private val touched = MutableStateFlow(0)
    /** Goes up when one of an addon's settings changes. */
    val changes: StateFlow<Int> = touched

    /** What's in the repository at [link], and remembers it. Only addons for books and audiobooks are listed. */
    suspend fun browse(link: String): Pair<Repository, List<Listed>> {
        val url = tidy(link) ?: throw IOException("That isn't a link to a repository")
        val answer = runCatching { AppJson.parseToJsonElement(text(url)).jsonObject }.getOrElse { if (it is IOException) throw it else throw IOException("There's no addon list at that link") }
        val entries = answer["extensions"] as? JsonArray ?: throw IOException("There's no addon list at that link")
        val repo = Repository(url, answer.text("name")?.take(60) ?: url.toHttpUrlOrNull()!!.host)
        val found = entries.mapNotNull { listed(it as? JsonObject ?: return@mapNotNull null, url) }.distinctBy { it.id }
        store.update { b -> b.copy(repos = b.repos.filter { it.url != url } + repo) }
        return repo to found
    }

    suspend fun forgetRepo(url: String) { store.update { b -> b.copy(repos = b.repos.filter { it.url != url }) } }

    suspend fun install(repo: String, addon: Listed) {
        val script = text(addon.script)
        // It has to run before it's kept, so a broken one never ends up in the list.
        val about = runtime(addon.id).call(script, memory(addon.id), "about") as? JsonObject ?: throw AddonException("This addon doesn't work here")
        if (about.text("id") != null && about.text("id") != addon.id) throw AddonException("This file belongs to another addon")
        withContext(Dispatchers.IO) { file(addon.id).writeWhole(script.toByteArray()) }
        store.update { b -> val had = b.books.any { it.addon.id == addon.id }; b.copy(books = if (had) b.books.map { if (it.addon.id == addon.id) it.copy(repo = repo, addon = addon) else it } else b.books + Installed(repo, addon)) }
    }

    suspend fun remove(id: String) {
        store.update { b -> b.copy(books = b.books.filter { it.addon.id != id }) }
        withContext(Dispatchers.IO) { file(id).delete(); memories.remove(id); File(kept, name(id)).delete() }
    }

    suspend fun switch(id: String, on: Boolean) { store.update { b -> b.copy(books = b.books.map { if (it.addon.id == id) it.copy(on = on) else it }) } }
    suspend fun move(from: Int, to: Int) { store.update { b -> b.copy(books = b.books.toMutableList().apply { if (from in indices && to in indices) add(to, removeAt(from)) }) } }

    /** Takes over newer versions from the repositories. A repository that can't be reached now is left for next time. */
    suspend fun updateAll(): Int {
        var updated = 0
        for ((repo, mine) in store.get().books.groupBy { it.repo }) attempt {
            val there = browse(repo).second.associateBy { it.id }
            for (m in mine) there[m.addon.id]?.takeIf { it != m.addon }?.let { attempt { install(repo, it) }.onSuccess { updated++ } }
        }
        return updated
    }

    suspend fun settings(id: String): List<AddonSetting> = (ask(id, "getSettings") as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val kind = when (o.text("type")) { "password" -> AddonSetting.Kind.SECRET; "toggle", "switch", "boolean" -> AddonSetting.Kind.SWITCH; "select" -> AddonSetting.Kind.CHOICE; "text", "number", null -> AddonSetting.Kind.TEXT; "label" -> AddonSetting.Kind.NOTE; else -> AddonSetting.Kind.OTHER }
        val options = (o["options"] as? JsonArray).orEmpty().mapNotNull { x -> (x as? JsonObject)?.let { (it.text("value") ?: return@mapNotNull null) to (it.text("label") ?: it.text("value")!!) } ?: (x as? JsonPrimitive)?.contentOrNull?.let { it to it } }
        AddonSetting(o.text("id") ?: return@mapNotNull null, o.text("label") ?: o.text("id")!!, kind, o.text("defaultValue").orEmpty(), o.text("placeholder"), options, o.text("subtitle") ?: o.text("description"))
    }
    fun setting(id: String, setting: AddonSetting): String = memory(id).get("s:${setting.id}")?.let { runCatching { AppJson.parseToJsonElement(it) as JsonPrimitive }.getOrNull()?.contentOrNull } ?: setting.default
    suspend fun set(id: String, setting: AddonSetting, value: String) = withContext(Dispatchers.IO) { memory(id).set("s:${setting.id}", JsonPrimitive(value).toString()) }.also { touched.update { it + 1 } }
    /** What you filled in, for another device. */
    suspend fun filledIn(id: String): Map<String, String> = withContext(Dispatchers.IO) { memory(id).all().filterKeys { it.startsWith("s:") } }
    /** Takes over addons from another device. Their scripts are fetched when they're first needed. */
    suspend fun merge(new: List<Pair<Installed, Map<String, String>?>>, gone: Set<String>) {
        for (id in gone) remove(id)
        store.update { b ->
            for ((a, _) in new) if (b.books.any { it.addon.id == a.addon.id && it.addon != a.addon }) stale += a.addon.id
            val by = new.associate { it.first.addon.id to it.first }
            b.copy(books = b.books.map { by[it.addon.id] ?: it } + by.values.filter { n -> b.books.none { it.addon.id == n.addon.id } })
        }
        withContext(Dispatchers.IO) {
            stale.toList().forEach { file(it).delete(); stale -= it }
            for ((a, settings) in new) if (settings != null) memory(a.addon.id).let { m -> (m.all().keys.filter { it.startsWith("s:") } - settings.keys).forEach { m.set(it, null) }; settings.forEach { (k, v) -> if (k.startsWith("s:")) m.set(k, v) } }
        }
    }
    private val stale = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    suspend fun mergeRepos(new: List<Repository>, gone: Set<String>) { store.update { b -> b.copy(repos = b.repos.filter { it.url !in gone && new.none { n -> n.url == it.url } } + new) } }

    /** Asks every addon that's on, at once. Each answer arrives when it's there: the addon, and what it found or why not. */
    fun search(query: String, audio: Boolean? = null): Flow<Pair<Installed, Result<List<Copy>>>> = channelFlow {
        for (a in store.get().books.filter { it.on && (audio == null || (if (audio) it.addon.audio else it.addon.books)) }) launch {
            send(a to attempt { copies(a.addon, ask(a.addon.id, "search", JsonPrimitive(query), JsonPrimitive(0))) })
        }
    }

    /** The shelves addons fill by themselves, such as new or popular books. */
    suspend fun shelves(): List<Shelf> = coroutineScope {
        store.get().books.filter { it.on }.map { a -> async { attempt { (ask(a.addon.id, "getDiscoverSections") as? JsonArray).orEmpty().mapNotNull { s -> (s as? JsonObject)?.let { Shelf(a.addon, it.text("id") ?: return@mapNotNull null, it.text("title") ?: return@mapNotNull null) } } }.getOrDefault(emptyList()) } }.awaitAll().flatten()
    }
    data class Shelf(val addon: Listed, val id: String, val title: String)
    suspend fun open(shelf: Shelf, page: Int = 0): List<Copy> = copies(shelf.addon, ask(shelf.addon.id, "getDiscoverItems", JsonPrimitive(shelf.id), JsonPrimitive(page)))

    /** Where the files of [copy] are right now. */
    suspend fun resolve(copy: Copy): Resolved {
        val answer = ask(copy.addon, "resolve", copy.raw) as? JsonObject ?: copy.raw
        val headers = headers(answer["headers"])
        val parts = (answer["audioFiles"] as? JsonArray)?.mapIndexedNotNull { i, e ->
            val o = e as? JsonObject ?: return@mapIndexedNotNull null
            RemotePart(web(o.text("url")) ?: return@mapIndexedNotNull null, o.text("name") ?: o.text("fileName") ?: "Part ${i + 1}", o.text("title"), headers + headers(o["headers"]))
        }
        if (!parts.isNullOrEmpty()) return Resolved(parts)
        val debrid = listOfNotNull(answer.text("debridLink")) + (answer["debridLinks"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        if (debrid.isNotEmpty()) return Resolved(emptyList(), debrid)
        val url = web(answer.text("url")) ?: throw AddonException("${copy.addonName} didn't give a file for this copy")
        return Resolved(listOf(RemotePart(url, answer.text("fileName") ?: copy.title, null, headers)))
    }

    /** What an addon says about one of its own books. */
    suspend fun about(copy: Copy): JsonObject? = attempt { ask(copy.addon, "getBookDetails", JsonPrimitive(copy.id)) as? JsonObject }.getOrNull()

    private suspend fun ask(id: String, function: String, vararg args: JsonElement): JsonElement? {
        val script = withContext(Dispatchers.IO) { file(id).takeIf { it.exists() }?.readText() } ?: fetched(id)
        return runtime(id).call(script, memory(id), function, *args)
    }

    /** One that came from another device. */
    private suspend fun fetched(id: String): String {
        val mine = store.get().books.firstOrNull { it.addon.id == id } ?: throw AddonException("This addon has to be installed again")
        install(mine.repo, mine.addon)
        return withContext(Dispatchers.IO) { file(id).readText() }
    }

    private fun copies(addon: Listed, answer: JsonElement?): List<Copy> = (answer as? JsonArray).orEmpty().take(200).mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val format = o.text("format")
        val audio = addon.audio && (!addon.books || format?.contains("audio", true) == true || format?.lowercase() in SOUND)
        Copy(addon.id, addon.name, o.text("id") ?: return@mapNotNull null, o.text("title")?.trim()?.ifEmpty { null } ?: return@mapNotNull null, o.text("author")?.trim()?.ifEmpty { null }, web(o.text("cover")),
            o.text("description") ?: (o["extra"] as? JsonObject)?.text("description"), format, o.text("size") ?: o.text("fileSize"), audio, o,
            Language.of(o.text("language") ?: (o["extra"] as? JsonObject)?.text("language"), o.text("title").orEmpty(), o.text("description") ?: (o["extra"] as? JsonObject)?.text("description"), addon.language))
    }

    private fun headers(e: JsonElement?) = (e as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap()
    private fun web(url: String?) = url?.takeIf { it.toHttpUrlOrNull() != null }

    /** Its own servers: whatever you typed into its settings that is an address. */
    private fun runtime(id: String) = AddonRuntime(AddonWeb(http, { memory(id).values().mapNotNull { v -> (runCatching { AppJson.parseToJsonElement(v) }.getOrNull() as? JsonPrimitive)?.contentOrNull?.toHttpUrlOrNull()?.host?.lowercase() }.toSet() }))
    private fun memory(id: String) = memories.getOrPut(id) { FileMemory(File(kept, name(id))) }
    private fun file(id: String) = File(scripts, "${name(id)}.js")
    /** An id is somebody else's text, so it never becomes a file name as it is. */
    private fun name(id: String) = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

    private suspend fun text(url: String): String = runInterruptible(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("The repository answered with an error (${r.code})")
            if (r.body.source().request(MOST + 1)) throw IOException("That file is too large for an addon")
            r.body.string()
        }
    }

    companion object {
        private const val MOST = 3L * 1024 * 1024
        private val SOUND = setOf("mp3", "m4b", "m4a", "opus", "ogg", "flac")

        /** A repository's address: secure, and for a project page on GitHub the list inside it. */
        fun tidy(link: String): String? {
            val t = link.trim().let { if ("://" in it || it.isEmpty()) it else "https://$it" }
            val u = t.toHttpUrlOrNull()?.takeIf { it.isHttps || it.host == "localhost" || it.host == "127.0.0.1" } ?: return null
            val at = u.pathSegments.filter { it.isNotEmpty() }
            return if (u.host == "github.com" && at.size >= 2) "https://raw.githubusercontent.com/${at[0]}/${at[1].removeSuffix(".git")}/${if (at.size > 4 && at[2] in setOf("blob", "raw")) at.drop(3).joinToString("/") else "HEAD/repo.json"}"
            else if (u.encodedPath.endsWith(".json")) u.toString() else u.newBuilder().addPathSegment("repo.json").build().toString().replace("//repo.json", "/repo.json")
        }

        internal fun listed(o: JsonObject, repo: String): Listed? {
            val kinds = ((o["contentTypes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull } + listOfNotNull(o.text("contentType"))).map { it.lowercase() }
            val books = kinds.any { it == "ebook" || it == "books" && "audiobook" !in kinds && kinds.size == 1 }; val audio = kinds.any { it.startsWith("audiobook") }
            if (!books && !audio) return null
            val script = repo.toHttpUrlOrNull()?.resolve(o.text("scriptUrl") ?: return null) ?: return null
            if (!script.isHttps && script.host != "127.0.0.1") return null
            return Listed(o.text("id") ?: return null, o.text("name") ?: return null, o.text("version") ?: "1", o.text("description").orEmpty(), books, audio, o.text("debridSupport") == "required", script.toString(), o.text("language"))
        }
    }
}

private val MAP = kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), kotlinx.serialization.serializer<String>())
internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

internal class FileMemory(private val file: File) : AddonMemory {
    private val all by lazy { HashMap(runCatching { AppJson.decodeFromString(MAP, file.readText()) }.getOrDefault(emptyMap())) }
    @Synchronized override fun get(key: String) = all[key]
    @Synchronized override fun set(key: String, value: String?) {
        if (value == null) all.remove(key) else { if (value.length > 500_000) return; all[key] = value }
        try { file.writeWhole(AppJson.encodeToString(MAP, all).toByteArray()) } catch (_: IOException) {}
    }
    @Synchronized override fun keys() = all.keys.toList()
    @Synchronized fun values() = all.values.toList()
    @Synchronized fun all() = all.toMap()
}
