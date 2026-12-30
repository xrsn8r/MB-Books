@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package app.materialbox.testext

import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import uy.kohesive.injekt.injectLazy

/** Reads a made-up site, and on purpose uses many of the things real extensions do: old and new calls, HTML, JSON, scripts and settings. */
class Lighthouse : HttpSource(), ConfigurableSource {
    override val name = "Lighthouse"
    override val lang = "en"
    override val supportsLatest = false
    override val baseUrl get() = getSourcePreferences().getString("address", null) ?: "http://127.0.0.1:8099"
    private val json: Json by injectLazy()
    private val engine: JavaScriptEngine by injectLazy()

    init { Everything.check(this) }

    override fun headersBuilder() = super.headersBuilder().add("Referer", "$baseUrl/")

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = GET("$baseUrl/find".toHttpUrl().newBuilder().addQueryParameter("q", query).build(), headers)
    override fun searchMangaParse(response: Response) = MangasPage(response.asJsoup().select("a.series").map { a -> SManga.create().apply { setUrlWithoutDomain(a.absUrl("href")); title = a.text(); thumbnail_url = a.selectFirst("img")?.absUrl("src") } }, false)
    override fun popularMangaRequest(page: Int) = searchMangaRequest(page, "", FilterList())
    override fun popularMangaParse(response: Response) = searchMangaParse(response)

    @Serializable private class Told(val number: Float, val title: String, val group: String? = null)
    override fun chapterListRequest(manga: SManga) = GET("$baseUrl${manga.url}/chapters", headers)
    override fun chapterListParse(response: Response): List<SChapter> = json.decodeFromString<List<Told>>(response.body.string()).map { t -> SChapter.create().apply { url = "/chapter/${t.number}"; name = t.title; chapter_number = t.number; scanlator = t.group; date_upload = 1_600_000_000_000 } }

    /** The site hides how many pages there are in a script. */
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val html = client.newCall(GET(baseUrl + chapter.url, headers)).awaitSuccess().asJsoup()
        val pages = engine.evaluate<Int>(html.selectFirst("script")!!.data())
        return (1..pages).map { Page(it - 1, "$baseUrl${chapter.url}/$it") }
    }
    override fun imageUrlParse(response: Response) = response.asJsoup().selectFirst("img")!!.absUrl("src")

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply { key = "address"; title = "Address"; summary = "Where the site is"; setDefaultValue("http://127.0.0.1:8099") }.let(screen::addPreference)
        SwitchPreferenceCompat(screen.context).apply { key = "small"; title = "Smaller pictures"; setDefaultValue(false) }.let(screen::addPreference)
        ListPreference(screen.context).apply { key = "order"; title = "Order"; entries = arrayOf("Newest", "Oldest"); entryValues = arrayOf("new", "old"); setDefaultValue("new") }.let(screen::addPreference)
    }
}
