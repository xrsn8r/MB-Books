package app.materialbox.books.text

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import app.materialbox.books.data.Fetching
import java.io.Closeable
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

/** The pages of a manga: a zip file of pictures, sorted by name, or an EPUB that's made of them. */
class Comic(private val file: File) : Closeable {
    /** A page, and how large its picture is. */
    data class Page(val name: String, val width: Int, val height: Int) { val wide get() = width > height; val ratio get() = width.toFloat() / height }

    private val zip = try { ZipFile(file) } catch (_: java.util.zip.ZipException) { throw BookException("This file isn't a manga the app can read") }

    /** Pictures that can't be read are left out. */
    val pages: List<Page> by lazy {
        val names = if (zip.getEntry("META-INF/container.xml") != null) Epub(file).read().blocks.mapNotNull { it.image }.distinct() else pictures(zip).map { it.name }
        names.mapNotNull { n ->
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; val e = zip.getEntry(n) ?: return@mapNotNull null
            runCatching { zip.getInputStream(e).use { BitmapFactory.decodeStream(it, null, o) } }; if (o.outWidth > 0 && o.outHeight > 0) Page(n, o.outWidth, o.outHeight) else null
        }
    }

    /**
     * The picture of page [i], not much larger than [width] by [height] needs. Long strips come in pieces from top to
     * bottom, as a phone can't draw very tall pictures.
     */
    fun picture(i: Int, width: Int, height: Int): List<Bitmap> {
        val p = pages[i]; val most = zip.getEntry(p.name); if (most.size > MOST) throw BookException("This page is too large")
        return picture(zip.getInputStream(most).use { it.readBytes() }, p, width, height)
    }

    override fun close() = zip.close()

    /** What some files say about themselves. */
    data class About(val series: String?, val number: Double?, val author: String?)

    companion object {
        /** See the other one: [bytes] are the picture of [p]. */
        fun picture(bytes: ByteArray, p: Page, width: Int, height: Int): List<Bitmap> {
            var by = 1
            val long = p.height > p.width * 3
            while (p.width / (by * 2) >= width && (long || p.height / (by * 2) >= height) || p.width / by > TALL || !long && p.height / by > TALL) by *= 2
            val o = BitmapFactory.Options().apply { inSampleSize = by }
            if (p.height / by <= TALL) return listOf(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) ?: throw BookException("This page can't be shown"))
            @Suppress("DEPRECATION") val d = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false) ?: throw BookException("This page can't be shown")
            try { val step = PIECE * by; return (0 until p.height step step).map { y -> d.decodeRegion(Rect(0, y, p.width, minOf(y + step, p.height)), o) } } finally { d.recycle() }
        }

        private const val TALL = 4096; private const val PIECE = 2048; private const val MOST = 60_000_000L
        private val PICTURES = setOf("jpg", "jpeg", "png", "webp", "avif", "gif", "bmp", "heif", "heic")

        private fun hidden(name: String) = name.startsWith("__MACOSX") || name.substringAfterLast('/').startsWith(".")
        fun pictures(zip: ZipFile): List<ZipEntry> = zip.entries().asSequence().filter { !it.isDirectory && !hidden(it.name) && it.name.substringAfterLast('.').lowercase() in PICTURES }.sortedWith(compareBy(Fetching.InOrder) { it.name }).toList()
        /** Whole volumes inside another zip file. */
        fun volumes(zip: ZipFile): List<ZipEntry> = zip.entries().asSequence().filter { !it.isDirectory && !hidden(it.name) && it.name.substringAfterLast('.').lowercase() in setOf("cbz", "zip") }.sortedWith(compareBy(Fetching.InOrder) { it.name }).toList()

        fun about(file: File): About? = runCatching {
            ZipFile(file).use { z ->
                val e = z.entries().asSequence().firstOrNull { it.name.substringAfterLast('/').equals("ComicInfo.xml", true) && it.size < 2_000_000 } ?: return null
                val x = Jsoup.parse(z.getInputStream(e).use { it.readBytes() }.decodeToString(), "", Parser.xmlParser())
                fun said(tag: String) = x.getElementsByTag(tag).firstOrNull()?.text()?.trim()?.ifEmpty { null }
                About(said("Series"), said("Volume")?.toDoubleOrNull()?.takeIf { it in 0.5..500.0 }, said("Writer")?.substringBefore(','))
            }
        }.getOrNull()
    }
}
