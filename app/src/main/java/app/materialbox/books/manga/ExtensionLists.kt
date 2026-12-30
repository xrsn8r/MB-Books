@file:OptIn(ExperimentalSerializationApi::class)

package app.materialbox.books.manga

import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Somebody's list of Mihon extensions. Everything in it is signed with their [key]. */
@Serializable
data class ExtensionRepo(val url: String, val name: String, val key: String)

/** An app-like file for Mihon that knows how to read one or more sites. */
@Serializable
data class Extension(val pkg: String, val name: String, /** Like en, or all. */ val lang: String, val code: Long, val version: String, /** What it was made for. */ val lib: String, val apk: String, val adult: Boolean = false, val key: String, val repo: String, val sites: List<String> = emptyList()) {
    val fits get() = lib.toDoubleOrNull() == LIB
    companion object { const val LIB = 1.6 }
}

/** Reads such lists: the form Mihon has now, as JSON or packed, and the one before. */
internal object ExtensionLists {
    class Answer(val repo: ExtensionRepo, val all: List<Extension>)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    @Serializable private class Old(@SerialName("index_v2") val newer: String? = null, val meta: Meta)
    @Serializable private class Meta(val name: String, val signingKeyFingerprint: String)
    @Serializable private class OldExtension(val name: String, val pkg: String, val apk: String, val lang: String = "", val code: Long, val version: String, val nsfw: Int = 0, val sources: List<OldSite>? = null)
    @Serializable private class OldSite(val name: String = "")

    @Serializable private class New(@ProtoNumber(1) val name: String = "", @ProtoNumber(3) val signingKey: String = "", @ProtoNumber(101) val extensionList: Items? = null, @ProtoNumber(102) val extensionListUrl: String? = null)
    @Serializable private class Items(@ProtoNumber(1) val extensions: List<Item> = emptyList())
    @Serializable private class Item(@ProtoNumber(1) val name: String = "", @ProtoNumber(2) val packageName: String = "", @ProtoNumber(3) val resources: Files, @ProtoNumber(4) val extensionLib: String = "", @ProtoNumber(5) val versionCode: Long = 0, @ProtoNumber(6) val versionName: String = "", @ProtoNumber(7) val contentWarning: Warning = Warning.UNSPECIFIED, @ProtoNumber(8) val sources: List<Site> = emptyList())
    @Serializable private class Files(@ProtoNumber(1) val apkUrl: String = "")
    @Serializable private class Site(@ProtoNumber(2) val name: String = "", @ProtoNumber(3) val language: String = "")
    @Serializable private enum class Warning {
        @ProtoNumber(0) @JsonNames("CONTENT_WARNING_UNSPECIFIED") UNSPECIFIED, @ProtoNumber(1) @JsonNames("CONTENT_WARNING_SAFE") SAFE, @ProtoNumber(2) @JsonNames("CONTENT_WARNING_MIXED") MIXED, @ProtoNumber(3) @JsonNames("CONTENT_WARNING_NSFW") NSFW,
    }

    suspend fun read(link: String, load: suspend (HttpUrl) -> ByteArray): Answer {
        val url = (if ("://" in link) link else "https://$link").trim().toHttpUrlOrNull() ?: throw IOException("That isn't a link")
        try { return if (url.pathSegments.last() == "index.min.json" || url.pathSegments.last() == "repo.json") old(url, load) else new(url, load) }
        catch (e: IllegalArgumentException) { throw IOException("That link isn't a list of Mihon extensions", e) }
    }

    private suspend fun old(url: HttpUrl, load: suspend (HttpUrl) -> ByteArray): Answer {
        val about = json.decodeFromString<Old>(load(url.beside("repo.json")).decodeToString())
        about.newer?.let { n -> return new(url.resolve(n) ?: throw IOException("That link isn't a list of Mihon extensions"), load) }
        val repo = ExtensionRepo("${url.beside("repo.json")}", about.meta.name, key(about.meta.signingKeyFingerprint))
        return Answer(repo, json.decodeFromString<List<OldExtension>>(load(url.beside("index.min.json")).decodeToString()).map { e ->
            Extension(e.pkg, e.name.removePrefix("Tachiyomi: "), e.lang, e.code, e.version, e.version.substringBeforeLast('.'), "${url.beside("apk")}/${e.apk}", e.nsfw == 1, repo.key, repo.url, e.sources.orEmpty().map { it.name })
        })
    }

    private suspend fun new(url: HttpUrl, load: suspend (HttpUrl) -> ByteArray): Answer {
        val bytes = plain(load(url)); val told = if (bytes.isJson()) json.decodeFromString<New>(bytes.decodeToString()) else ProtoBuf.decodeFromByteArray<New>(bytes)
        if (told.name.isBlank() || told.signingKey.isBlank()) throw IllegalArgumentException("It doesn't say who signed them")
        val repo = ExtensionRepo("$url", told.name, key(told.signingKey))
        val items = told.extensionList ?: told.extensionListUrl?.let { l -> val b = plain(load(url.resolve(l) ?: throw IllegalArgumentException("No list"))); if (b.isJson()) json.decodeFromString<Items>(b.decodeToString()) else ProtoBuf.decodeFromByteArray<Items>(b) } ?: Items()
        return Answer(repo, items.extensions.mapNotNull { e ->
            val apk = url.resolve(e.resources.apkUrl) ?: return@mapNotNull null; val langs = e.sources.map { it.language }.distinct()
            Extension(e.packageName, e.name, langs.singleOrNull()?.let { if (it == "mul") "all" else it } ?: "all", e.versionCode, e.versionName, e.extensionLib, "$apk", e.contentWarning == Warning.NSFW, repo.key, repo.url, e.sources.map { it.name })
        })
    }

    private fun HttpUrl.beside(name: String) = newBuilder().setPathSegment(pathSize - 1, name).query(null).fragment(null).build()
    /** Some write it with colons or capitals. */
    internal fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun ByteArray.isJson() = firstOrNull { !it.toInt().toChar().isWhitespace() } == '{'.code.toByte()
    private fun plain(b: ByteArray) = if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) GZIPInputStream(b.inputStream()).use { it.readBytes() } else b
}
