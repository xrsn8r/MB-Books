package app.materialbox.books.novels

import app.materialbox.books.data.AppJson
import app.materialbox.books.data.writeWhole
import app.materialbox.books.manga.Chapter
import app.materialbox.books.text.BookText
import app.materialbox.books.text.Epub
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.ByteString.Companion.decodeBase64

/** A chapter of a novel that comes from a site. Nothing in it is run, and only its pictures are loaded. */
class OnlineText private constructor(val text: BookText, private val dir: File) {
    fun picture(address: String): ByteArray? = if (address.startsWith("data:")) address.substringAfter(";base64,", "").decodeBase64()?.toByteArray() else file(dir, address).takeIf { it.exists() }?.readBytes()

    @Serializable private data class Kept(val html: String, val url: String, val headers: Map<String, String> = emptyMap())

    companion object {
        private const val PICTURES = 40
        private fun file(dir: File, address: String) = File(dir, MessageDigest.getInstance("SHA-256").digest(address.toByteArray()).take(12).joinToString("") { "%02x".format(it) })

        suspend fun load(s: PluginSource, c: Chapter, dir: File): OnlineText = withContext(Dispatchers.IO) {
            val f = File(dir, "text"); val had = runCatching { AppJson.decodeFromString(Kept.serializer(), f.readText()) }.getOrNull()
            val k = had ?: s.read(c.url).let { Kept(it.html, it.url, it.headers) }; val text = Epub.chapter(k.html, k.url, c.name)
            if (text.blocks.isEmpty()) throw IOException("There's no text in this chapter")
            if (had == null) f.writeWhole(AppJson.encodeToString(Kept.serializer(), k).toByteArray())
            // How large they are decides where the pages end, so they're here before the first one shows.
            val turns = Semaphore(4)
            coroutineScope { text.blocks.mapNotNull { it.image }.distinct().filter { !it.startsWith("data:") }.take(PICTURES).map { a -> async { val p = file(dir, a); if (!p.exists()) turns.withPermit { s.picture(a, k.headers)?.let(p::writeWhole) } } }.awaitAll() }
            OnlineText(text, dir)
        }
    }
}
