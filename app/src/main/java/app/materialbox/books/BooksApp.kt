package app.materialbox.books

import kotlinx.coroutines.withTimeoutOrNull
import app.materialbox.books.details.Origins
import app.materialbox.common.FamilyMember
import app.materialbox.common.FamilyApp
import app.materialbox.common.FamilyAccount
import app.materialbox.common.Family
import app.materialbox.common.PhoneVolume
import app.materialbox.books.manga.Trial
import kotlinx.coroutines.runBlocking
import app.materialbox.books.manga.SiteCover
import app.materialbox.books.novels.Plugins
import app.materialbox.books.manga.Passes
import app.materialbox.books.manga.Through
import kotlinx.coroutines.flow.first
import app.materialbox.common.attempt
import app.materialbox.books.data.PhoneLocker
import app.materialbox.books.data.AniList
import app.materialbox.books.sync.SyncedReads
import app.materialbox.books.data.Reads
import app.materialbox.books.details.Print
import app.materialbox.books.details.Works
import app.materialbox.books.details.SeriesFinder
import app.materialbox.books.data.SeriesShelf
import app.materialbox.books.sync.BooksSync
import app.materialbox.books.sync.SyncedAddons
import app.materialbox.books.sync.SyncedBooks
import app.materialbox.books.sync.SyncedDeclined
import app.materialbox.books.sync.SyncedSettings
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import okio.Path.Companion.toOkioPath
import kotlin.concurrent.thread
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.disk.DiskCache
import coil3.SingletonImageLoader
import coil3.PlatformContext
import coil3.ImageLoader
import app.materialbox.books.details.Covers
import app.materialbox.books.sync.KeySync
import app.materialbox.books.ai.Sorter
import android.app.Application
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import app.materialbox.books.addons.Addons
import app.materialbox.books.ai.OpenRouter
import app.materialbox.books.ai.Picks
import app.materialbox.books.data.AudioProbe
import app.materialbox.books.data.Book
import app.materialbox.books.data.Fetching
import app.materialbox.books.data.Library
import app.materialbox.books.data.Prefs
import app.materialbox.books.data.Store
import app.materialbox.books.data.TorBox
import app.materialbox.books.details.Details
import app.materialbox.books.details.Genres
import kotlinx.coroutines.flow.MutableSharedFlow
import app.materialbox.books.player.FetchingService
import app.materialbox.books.player.Listening
import app.materialbox.books.update.Updates
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.materialbox.books.manga.Chapters
import app.materialbox.books.manga.ExtensionFiles
import app.materialbox.books.manga.Extensions
import app.materialbox.books.manga.PhoneExtensions
import eu.kanade.tachiyomi.network.NetworkHelper
import okhttp3.OkHttpClient

open class BooksApp : Application(), SingletonImageLoader.Factory, FamilyMember {
    open val container by lazy { AppContainer(this) }

    override val family: Family get() = container.family
    override suspend fun account(): FamilyAccount? {
        // Read from storage first when the app was only just started for this.
        val s = withTimeoutOrNull(2_000) { container.sync.state.first { it.signedIn && it.profile != null } } ?: return null; val me = s.profile ?: return null
        return FamilyAccount(s.server ?: return null, me.id, me.name, me.color, me.avatar, me.locked, aiKey() != null)
    }
    override suspend fun signInCode(): Pair<String, String> {
        val code = container.sync.offerCode()
        // This one also has to let the device in, as for every new one.
        container.scope.launch { attempt { container.sync.awaitTyped(code)?.let { container.sync.approve(code.code, it) } } }
        return code.server to code.code
    }
    override suspend fun aiKey(): String? = container.prefs.get().aiKey
    override suspend fun bookOf(title: String, item: String?): String? = container.origins.name(title, item)

    override fun onCreate() { super.onCreate(); Crash.watch(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // Up to 0.4.0, pictures without a cover were kept here.
        thread { File(cacheDir, "coil3_disk_cache").deleteRecursively() }
        val http = container.coverHttp
        return ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory({ http })); add(SiteCover.Keys()); add(SiteCover.Fetching()) }
            .diskCache { DiskCache.Builder().directory(File(cacheDir, "covers").toOkioPath()).maxSizeBytes(150L * 1024 * 1024).build() }.build()
    }
}

/** Everything that lives as long as the app does. */
class AppContainer(app: Application, val details: Details? = null, torBoxBase: String = "https://api.torbox.app/v1/api", aiBase: String = "https://openrouter.ai/api/v1", wikidata: String = "https://query.wikidata.org", works: Works? = null, aniList: (AppContainer.() -> AniList)? = null, extensionFiles: ExtensionFiles? = null, /** For tests, whose sites are on this computer. */ pluginsAt: () -> Set<String> = { emptySet() }, trial: Trial? = null) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).apply { Through.system?.let(::proxySelector) }.build()
    val coverHttp by lazy { http.newBuilder().addInterceptor(Covers()).build() }
    private val dir: File = app.filesDir
    private val app: Context = app
    val prefs = Store(File(dir, "settings.json"), Prefs.serializer(), Prefs())
    val library = Library(dir, scope)
    val addons = Addons(dir, http)
    val find = details ?: Details(http)
    val genres = Genres(dir, find)
    private val seriesFinder = SeriesFinder(http, find, wikidata)
    val series = SeriesShelf(dir, seriesFinder, library, scope)
    val works = works ?: Works(http)
    val origins = Origins(this.works, seriesFinder, find)
    val family = Family(app, FamilyApp.BOOKS)
    val reads = Reads(dir, this.works, library, scope)
    val through: Through = Through(http, { (prefs.value.value ?: runBlocking { prefs.get() }).throughServer }, { sync.signIn }).also { it.guard() }
    val passes = Passes(dir, http, scope, through, { sync.signIn })
    val trial = trial ?: Trial(http, through, passes, { sync.signIn })
    private val network = NetworkHelper(app, checks = passes, way = through::wrap)
    val extensions = Extensions(app, dir, through.wrap(http), extensionFiles ?: PhoneExtensions(app), through::ready).also { Extensions.prepare(app, network) }
    val plugins = Plugins(dir, through.wrap(http), { network.client }, { app.assets.open("novels.js").use { it.readBytes().decodeToString() } }, own = pluginsAt, before = through::ready)
    val chapters = Chapters(dir, app.cacheDir, extensions, plugins, reads)
    val aniList = aniList?.invoke(this) ?: AniList(dir, this.works, reads, library, scope, PhoneLocker("anilist"))
    private val router = OpenRouter(http, aiBase)
    val picks = Picks(dir, router, find, library, prefs, scope, elsewhere = { family.taste(sync.state.value.profile?.id) })
    internal val volume by lazy { PhoneVolume(app).takeIf { !it.fixed } }
    val torBox = TorBox(http, torBoxBase) { prefs.value.value?.torBox }
    val fetching = Fetching(library, addons, torBox, http, AudioProbe(::look), scope, mayLoad = { prefs.value.value?.wifiOnly != true || !metered() }, onStart = { FetchingService.start(app) }, sorter = Sorter(router) { prefs.value.value }, number = reads::number)
    internal val addonParts = SyncedAddons(addons)
    internal val settingParts = SyncedSettings(prefs)
    internal val readParts = SyncedReads(reads)
    internal val declinedParts = SyncedDeclined(picks)
    internal val bookParts = SyncedBooks(library) { gone -> for (id in gone) listOf(true, false).forEach { fetching.forget(fetching.key(id, it)) } }
    val sync: BooksSync = BooksSync(http, File(dir, "account.json"), scope, "MB Books on ${android.os.Build.MODEL}", listOf(bookParts, readParts, addonParts, declinedParts, settingParts))
    val keySync = KeySync(http, File(dir, "sync.json"), prefs, scope, { sync.signIn }, { sync.signOut() })
    val listening = Listening(app, library, scope) { it.speed ?: prefs.value.value?.speed ?: 1f }
    val updates by lazy { Updates(app, http, scope) }

    init {
        scope.launch { prefs.get(); prefs.value.collect { p -> if (p != null) { find.key = p.googleKey; find.order = p.sources } } }
        scope.launch {
            prefs.get(); library.load(); addons.load(); picks.load(); reads.load(); extensions.load(); plugins.load(); chapters.load(); passes.load()
            withContext(Dispatchers.IO) { BooksSync.takeOver(File(dir, "sync.json"), File(dir, "account.json")) }
            sync.start(merge(library.books, reads.kept, addons.state, addons.changes, picks.kept.map { it?.declined }, prefs.value), prefs.damaged || library.damaged || addons.damaged || picks.damaged || reads.damaged)
            keySync.start(sync.state.map { it.signedIn }); sync.request()
            library.tidy()
            series.start(); reads.start(); this@AppContainer.aniList.start()
        }
    }

    /** Turns the way through the server on or off. It has to work before it's on. */
    suspend fun throughServer(on: Boolean) { if (on) { sync.signIn ?: throw IOException("Turn on Sync in Settings first"); through.test() }; prefs.update { it.copy(throughServer = on) }; passes.forgetAll(); through.changed() }

    /** Books opened from another app. */
    /** A film or show MaterialBox wants the book of: its title and how that app describes it. */
    val asked = MutableSharedFlow<Pair<String, String?>>(extraBufferCapacity = 4)
    val opened = MutableSharedFlow<Uri>(extraBufferCapacity = 4, replay = 0)

    /** Said at the bottom of the page. */
    val news = MutableSharedFlow<String>(extraBufferCapacity = 4)
    fun signedIn(address: String) { scope.launch { val said = attempt { aniList.finish(address) }.fold({ "Signed in to AniList as $it" }, { it.message ?: "AniList didn't sign you in" }); news.subscriptionCount.first { it > 0 }; news.emit(said) } }

    fun change(change: (Prefs) -> Prefs) { scope.launch { prefs.update(change) } }

    private fun metered(): Boolean { val c = app.getSystemService(ConnectivityManager::class.java); return c.getNetworkCapabilities(c.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false }

    private fun look(f: File): Pair<Long, String?>? = runCatching {
        val r = MediaMetadataRetriever()
        try { r.setDataSource(f.path); (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) to r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) } finally { r.release() }
    }.getOrNull()

    /** Adds files you chose. Several audio files at once are one audiobook. */
    suspend fun import(uris: List<Uri>, print: Print? = null): Book {
        val work = File(app.cacheDir, "import-${System.nanoTime()}").apply { mkdirs() }
        try {
            val files = withContext(Dispatchers.IO) {
                uris.mapIndexed { i, u ->
                    val name = app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Book"
                    name to File(work, "in$i").also { f -> (app.contentResolver.openInputStream(u) ?: throw IOException("That file can't be opened")).use { s -> f.outputStream().use(s::copyTo) } }
                }.sortedWith(compareBy(Fetching.InOrder) { it.first })
            }
            return fetching.import(files, print, reads::place) { t, a -> find.find(t, a) }
        } finally { withContext(Dispatchers.IO) { work.deleteRecursively() } }
    }
}
