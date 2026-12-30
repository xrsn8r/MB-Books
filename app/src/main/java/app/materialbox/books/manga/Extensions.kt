package app.materialbox.books.manga

import kotlinx.coroutines.delay
import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import app.materialbox.books.BuildConfig
import app.materialbox.books.data.Store
import app.materialbox.common.attempt
import eu.kanade.tachiyomi.AppInfo
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.dalvik.DelegateLastClassLoaderCompat
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import nl.adaptivity.xmlutil.XmlDeclMode
import nl.adaptivity.xmlutil.core.XmlVersion
import nl.adaptivity.xmlutil.serialization.XML
import okhttp3.OkHttpClient
import okhttp3.Request
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addFactory

/** What a file says it is, before anything in it runs. */
class Inspected(val pkg: String, val code: Long, val lib: Double?, val key: String?, val classes: List<String>)

/** Opens extension files. */
interface ExtensionFiles {
    fun inspect(apk: File): Inspected?
    fun open(apk: File, what: Inspected): List<Source>
}

/** An extension that can't even start, with what somebody who could fix that needs to know. */
class NotWorking(e: Extension, cause: Throwable) : IOException("It can't start in this app", cause) {
    /** The first thing that went wrong, in Android's words. */
    val reason = generateSequence(cause) { it.cause }.last().let { "${it.javaClass.simpleName}: ${it.message.orEmpty().lineSequence().first()}" }.take(300)
    val report = "MB Books ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}\n${e.name} ${e.version} (${e.pkg})\n\n${cause.stackTraceToString().take(12_000)}"
}

/** Mihon extensions you added. They run with everything this app may do, so each maker has to be trusted first. */
class Extensions(private val app: Context, dir: File, private val http: OkHttpClient, private val files: ExtensionFiles = PhoneExtensions(app), /** Before anything of an extension runs. */ private val before: suspend () -> Unit = {}) {
    @Serializable data class Kept(val repos: List<ExtensionRepo> = emptyList(), /** Best first. */ val installed: List<Extension> = emptyList(), /** Turned off. */ val off: Set<String> = emptySet(), /** Whose extensions you said may run. */ val trusted: Set<String> = emptySet(), /** Sites of extensions with several that you don't want. */ val hidden: Set<Long> = emptySet()) {
        fun on(e: Extension) = e.pkg !in off
    }
    private val store = Store(File(dir, "extensions.json"), Kept.serializer(), Kept())
    val state: StateFlow<Kept?> get() = store.value
    suspend fun load() = store.get()
    private val home = File(dir, "extensions")
    private val turn = Mutex(); private val open = HashMap<String, Result<List<Source>>>()
    private val wrong = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Extensions that can't run, and why. */
    val problems: StateFlow<Map<String, String>> get() = wrong

    suspend fun browse(link: String): Pair<ExtensionRepo, List<Extension>> {
        val a = ExtensionLists.read(link, ::bytes); store.update { k -> k.copy(repos = k.repos.filter { it.url != a.repo.url } + a.repo) }
        return a.repo to a.all.sortedBy { it.name.lowercase() }
    }
    suspend fun forgetRepo(url: String) { store.update { k -> k.copy(repos = k.repos.filter { it.url != url }) } }
    suspend fun trust(key: String) { store.update { it.copy(trusted = it.trusted + key) } }

    /** Downloads it, and only keeps it if it's what the list said, signed by who made the list, and trusted. */
    suspend fun install(e: Extension) = turn.withLock {
        val k = store.get(); check(e.key in k.trusted) { "You haven't said that you trust it" }
        if (!e.fits) throw IOException("It was made for another version of Mihon")
        val had = k.installed.firstOrNull { it.pkg == e.pkg }
        if (had != null && had.key != e.key) throw IOException("The one you have is from somebody else. Remove it first.")
        val new = bytes(e.apk.toHttpUrl())
        withContext(Dispatchers.IO) {
            home.mkdirs(); val half = File(home, "new.apk"); half.delete(); half.writeBytes(new)
            try {
                val said = files.inspect(half) ?: throw IOException("That file isn't an extension")
                if (said.pkg != e.pkg || said.key != e.key) throw IOException("It isn't signed by who made the list, so it wasn't added")
                if (said.lib != Extension.LIB) throw IOException("It was made for another version of Mihon")
                if (had != null && said.code < had.code) throw IOException("The one you have is newer")
                // Android only runs code from files that can't be changed. The old one stays until the new one is there.
                half.setReadOnly(); if (!half.renameTo(file(e))) throw IOException("There's no room to add it")
            } finally { half.delete() }
        }
        open -= e.pkg; wrong.value -= e.pkg
        store.update { s -> s.copy(installed = if (had == null) s.installed + e else s.installed.map { if (it.pkg == e.pkg) e else it }) }
        run(e).getOrElse { throw it }
    }

    /** How many got a newer version. */
    suspend fun update(): Int {
        val k = store.get(); val all = k.repos.flatMap { r -> attempt { ExtensionLists.read(r.url, ::bytes).all }.getOrDefault(emptyList()) }
        return k.installed.count { e -> all.filter { it.pkg == e.pkg && it.key == e.key && it.fits }.maxByOrNull { it.code }?.takeIf { it.code > e.code }?.let { attempt { install(it) }.isSuccess } == true }
    }
    suspend fun switch(pkg: String, on: Boolean) { store.update { it.copy(off = if (on) it.off - pkg else it.off + pkg) } }
    suspend fun hide(source: Long, hide: Boolean) { store.update { it.copy(hidden = if (hide) it.hidden + source else it.hidden - source) } }
    suspend fun move(from: Int, to: Int) { store.update { it.copy(installed = it.installed.toMutableList().apply { if (from in indices) add(to.coerceIn(0, size - 1), removeAt(from)) }) } }
    suspend fun remove(pkg: String) = turn.withLock { store.update { k -> k.copy(installed = k.installed.filter { it.pkg != pkg }, off = k.off - pkg) }; open -= pkg; wrong.value -= pkg; withContext(Dispatchers.IO) { File(home, "$pkg.apk").delete() }; Unit }

    /** What an extension can read. */
    suspend fun sources(e: Extension): Result<List<Source>> = turn.withLock { run(e) }
    /** Each that's on, best first, with what it can read or why it can't. */
    suspend fun each(): List<Pair<Extension, Result<List<Source>>>> { val k = store.get(); return k.installed.filter(k::on).map { e -> e to sources(e).map { all -> all.filter { it.id !in k.hidden } } } }
    /** All that are on, best first. Those that don't run are left out. */
    suspend fun sources(): List<Source> = each().flatMap { it.second.getOrDefault(emptyList()) }
    suspend fun source(id: Long): Source? { val k = store.get(); return k.installed.filter(k::on).firstNotNullOfOrNull { e -> sources(e).getOrNull()?.firstOrNull { it.id == id } } }

    private suspend fun run(e: Extension): Result<List<Source>> {
        // This may well work the next time.
        if (e.pkg !in open) attempt { before() }.onFailure { return Result.failure(it) }
        return start(e)
    }
    private suspend fun start(e: Extension): Result<List<Source>> = open.getOrPut(e.pkg) {
        withContext(Dispatchers.IO) {
            attempt {
                val apk = file(e); val said = files.inspect(apk) ?: throw IOException("Its file is gone. Add it again.")
                // The file could have been changed since.
                if (said.key != e.key || e.key !in store.get().trusted) throw IOException("It isn't signed by who you trusted")
                files.open(apk, said).ifEmpty { throw IOException("It has nothing to read") }
            }.recoverCatching { throw if (it is IOException) it else NotWorking(e, it) }
        }
    }.also { r -> r.exceptionOrNull()?.let { x -> wrong.value += e.pkg to x.message.orEmpty() } }

    private fun file(e: Extension) = File(home, "${e.pkg}.apk")
    private suspend fun bytes(url: HttpUrl): ByteArray = withContext(Dispatchers.IO) {
        for (wait in WAITS) {
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (r.isSuccessful) { if (r.body.contentLength() > MOST) throw IOException("That's too large for an extension"); return@withContext r.body.bytes() }
                if (r.code == 404) throw IOException("There's nothing at that link")
                // Their side is often back a moment later.
                if (r.code < 500 && r.code != 429 || wait == null) throw IOException("${url.host} has a problem right now (${r.code}). Try again later.")
            }
            delay(wait ?: 0)
        }
        error("The last one always ends it")
    }

    companion object {
        private const val MOST = 60_000_000L; private val WAITS = listOf(700L, 2_000L, 4_000L, null)
        /** What extensions ask Mihon for. */
        fun prepare(app: Application, network: NetworkHelper) {
            AppInfo.version = BuildConfig.VERSION_CODE to BuildConfig.VERSION_NAME
            // Not addSingleton, which would keep the first one it ever got.
            val engine = JavaScriptEngine(app); val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
            Injekt.addFactory<Application> { app }; Injekt.addFactory<Context> { app }; Injekt.addFactory { network }; Injekt.addFactory { engine }
            Injekt.addFactory<Json> { json }; Injekt.addFactory<ProtoBuf> { ProtoBuf }
            val xml by lazy { XML.v1 { policy { ignoreUnknownChildren(); autoPolymorphic = true }; xmlDeclMode = XmlDeclMode.Charset; xmlVersion = XmlVersion.XML10; setIndent(2) } }
            Injekt.addFactory<XML> { xml }
        }
    }
}

/** They aren't installed: their files stay in the app's own folder, and their classes are looked up there. */
class PhoneExtensions(private val app: Context) : ExtensionFiles {
    override fun inspect(apk: File): Inspected? {
        val p = app.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA or PackageManager.GET_SIGNING_CERTIFICATES) ?: return null
        if (p.reqFeatures.orEmpty().none { it.name == "tachiyomi.extension" }) return null
        val m = p.applicationInfo?.metaData
        return Inspected(p.packageName, p.longVersionCode, m?.getFloat("tachiyomix.extensionLib")?.takeIf { it > 0 }?.toString()?.toDouble(), key(p),
            m?.getString("tachiyomi.extension.class").orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }.map { if (it.startsWith('.')) p.packageName + it else it })
    }
    /** Of who signed it last, when the key was changed. */
    private fun key(p: PackageInfo): String? { val s = p.signingInfo ?: return null; val c = if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory; return c?.lastOrNull()?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } } }

    override fun open(apk: File, what: Inspected): List<Source> {
        val loader = DelegateLastClassLoaderCompat(apk.path, null, app.classLoader)
        return what.classes.flatMap { when (val x = Class.forName(it, false, loader).getDeclaredConstructor().newInstance()) { is Source -> listOf(x); is SourceFactory -> x.createSources(); else -> throw IOException("It isn't a Mihon extension") } }
    }
}
