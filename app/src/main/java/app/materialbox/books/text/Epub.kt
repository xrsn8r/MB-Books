package app.materialbox.books.text

import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.zip.ZipFile
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

enum class Look { ITALIC, BOLD }
data class Styled(val from: Int, val to: Int, val look: Look)

/** One paragraph, heading or picture. [at] is where it begins, counted in letters from the start of the book. */
data class Block(val at: Int, val kind: Kind, val text: String, val styles: List<Styled> = emptyList(), /** A picture's place inside the file. */ val image: String? = null) {
    enum class Kind { TEXT, HEADING, QUOTE, PICTURE, BREAK }
    /** Every block takes at least one letter, so each place in the book belongs to exactly one. */
    val length get() = maxOf(text.length, 1)
}

/** A chapter, from letter [from] up to [to]. */
@Serializable
data class Chapter(val title: String, val from: Int, val to: Int)

class BookText(val title: String?, val author: String?, val cover: String?, val chapters: List<Chapter>, val blocks: List<Block>) {
    val length = blocks.lastOrNull()?.let { it.at + it.length } ?: 0
    fun chapterAt(place: Int) = chapters.indexOfLast { it.from <= place }.coerceAtLeast(0)
    fun blockAt(place: Int): Int = blocks.binarySearchBy(place) { it.at }.let { if (it >= 0) it else -it - 2 }.coerceIn(0, maxOf(blocks.lastIndex, 0))
    fun blocks(chapter: Chapter): List<Block> = blocks.subList(blockAt(chapter.from), blocks.binarySearchBy(chapter.to) { it.at }.let { if (it >= 0) it else -it - 1 })
}

class BookException(message: String) : IOException(message)

/**
 * Reads EPUB files. The book is only ever read as text: nothing in it is run, and nothing it points to on the internet
 * is loaded.
 */
class Epub(private val file: File) {
    fun read(): BookText = open { zip ->
        val opfPath = xml(zip, "META-INF/container.xml")?.selectFirst("rootfile[full-path]")?.attr("full-path") ?: throw BookException("This file isn't a book the app can read")
        // Fonts are often scrambled, and that's fine; scrambled text means copy protection.
        val locked = xml(zip, "META-INF/encryption.xml")?.select("*")?.filter { it.normalName().substringAfter(':') == "cipherreference" }?.any { !it.attr("URI").substringBefore('?').lowercase().let { u -> FONTS.any(u::endsWith) } } == true
        if (locked) throw BookException("This book is copy protected, so only the store's own app can open it")
        val opf = xml(zip, opfPath) ?: throw BookException("This book is damaged")
        val items = opf.select("manifest > item").associateBy { it.id() }
        val order = opf.select("spine > itemref").mapNotNull { items[it.attr("idref")] }.filter { "html" in it.attr("media-type") }.map { join(opfPath, it.attr("href")) }.distinct()
        if (order.isEmpty()) throw BookException("There's no text in this book")

        val blocks = ArrayList<Block>(); val marks = HashMap<String, Int>()
        for (path in order) {
            val page = text(zip, path)?.let { Jsoup.parse(it) } ?: continue
            marks[path] = blocks.lastOrNull()?.let { it.at + it.length } ?: 0
            Collector(blocks, path, marks).walk(page.body())
        }
        if (blocks.isEmpty()) throw BookException("There's no text in this book")
        val end = blocks.last().let { it.at + it.length }
        val nav = items.values.firstOrNull { "nav" in it.attr("properties").split(' ') }?.let { join(opfPath, it.attr("href")) }
        val ncx = (items[opf.selectFirst("spine")?.attr("toc").orEmpty()] ?: items.values.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" })?.let { join(opfPath, it.attr("href")) }
        val listed = nav?.let { p -> text(zip, p)?.let(Jsoup::parse)?.let { d -> (d.select("nav").firstOrNull { "toc" in it.attr("epub:type").split(' ') } ?: d.selectFirst("nav"))?.select("a[href]")?.map { it.text().trim() to join(p, it.attr("href"), true) } } }?.ifEmpty { null }
            ?: ncx?.let { p -> xml(zip, p)?.select("navPoint")?.mapNotNull { n -> (n.selectFirst("> navLabel > text")?.text()?.trim() ?: return@mapNotNull null) to join(p, n.selectFirst("> content")?.attr("src") ?: return@mapNotNull null, true) } }.orEmpty()
        val starts = listed.orEmpty().mapNotNull { (t, at) -> (marks[at] ?: marks[at.substringBefore('#')])?.let { t to it } }.filter { it.first.isNotEmpty() && it.second < end }.sortedBy { it.second }
            // Several entries for one place are a part and its first chapter: the more exact name is the last.
            .groupBy { it.second }.map { (at, all) -> all.last().first to at }
            .ifEmpty { order.mapNotNull { marks[it] }.distinct().filter { it < end }.mapIndexed { i, at -> (blocks.firstOrNull { it.at == at && it.kind == Block.Kind.HEADING }?.text ?: "Part ${i + 1}") to at } }
        val whole = if (starts.first().second > 0) listOf("Beginning" to 0) + starts else starts
        val chapters = whole.mapIndexed { i, (t, at) -> Chapter(t, at, whole.getOrNull(i + 1)?.second ?: end) }
        val cover = (items.values.firstOrNull { "cover-image" in it.attr("properties").split(' ') } ?: items[opf.select("meta[name=cover]").attr("content")])?.takeIf { it.attr("media-type").startsWith("image/") }?.let { join(opfPath, it.attr("href")) }
        fun meta(name: String) = opf.selectFirst("metadata")?.children()?.firstOrNull { it.tagName().substringAfter(':') == name }?.text()?.trim()?.ifEmpty { null }
        BookText(meta("title"), meta("creator"), cover, chapters, blocks)
    }

    /** A picture inside the book. */
    fun picture(path: String): ByteArray? = runCatching { open { bytes(it, path, 20_000_000) } }.getOrNull()

    private inline fun <T> open(block: (ZipFile) -> T): T = try { ZipFile(file).use(block) } catch (e: java.util.zip.ZipException) { throw BookException("This file isn't a book the app can read") }
    /** Never more than [most], whatever the file claims: a small file can unpack to an enormous one. */
    private fun bytes(zip: ZipFile, path: String, most: Int): ByteArray? = zip.getEntry(path)?.let { e -> zip.getInputStream(e).use { it.readNBytesOf(most + 1) }.also { if (it.size > most) throw BookException("This book is too large to open") } }
    private fun text(zip: ZipFile, path: String) = bytes(zip, path, 25_000_000)?.let { b -> if (b.size > 1 && (b[0].toInt() and 0xff) + (b[1].toInt() and 0xff) == 0xff + 0xfe) b.toString(Charsets.UTF_16) else b.toString(Charsets.UTF_8).removePrefix("\uFEFF") }
    private fun xml(zip: ZipFile, path: String): Document? = text(zip, path)?.let { Jsoup.parse(it, "", Parser.xmlParser()) }

    /** Turns a page into blocks. */
    private class Collector(private val out: MutableList<Block>, private val path: String, private val marks: MutableMap<String, Int>, /** Finds a picture's place. Null for those that aren't in the book. */ private val find: (Element) -> String? = { n -> (n.attr("src").ifEmpty { n.attr("xlink:href") }.ifEmpty { n.attr("href") }).takeIf { it.isNotEmpty() && ':' !in it }?.let { join(path, it) } }) {
        private val line = StringBuilder(); private val styles = ArrayList<Styled>()
        private var kind = Block.Kind.TEXT
        private val end get() = out.lastOrNull()?.let { it.at + it.length } ?: 0

        fun walk(body: Element) { children(body, false); flush() }

        private fun children(e: Element, pre: Boolean) = e.childNodes().forEach { node(it, pre) }

        private fun node(n: Node, pre: Boolean) {
            if (n is TextNode) return append(n.wholeText, pre)
            if (n !is Element) return
            val tag = n.normalName().substringAfter(':')
            if (tag in SKIP || n.hasAttr("hidden")) return
            val own = tag in OWN_LINE
            if (own) flush()
            // Halfway a paragraph it points to that paragraph.
            if (n.id().isNotEmpty()) marks.putIfAbsent("$path#${n.id()}", end)
            when {
                tag == "br" -> { trimEnd(); if (line.isNotEmpty()) line.append('\n') }
                tag == "hr" -> add(Block(end, Block.Kind.BREAK, ""))
                tag == "img" || tag == "image" -> { flush(); find(n)?.let { add(Block(end, Block.Kind.PICTURE, n.attr("alt").trim(), image = it)) } }
                own -> {
                    val before = kind
                    if (tag.length == 2 && tag[0] == 'h') kind = Block.Kind.HEADING else if (tag == "blockquote") kind = Block.Kind.QUOTE
                    if (tag == "li") line.append("•  ")
                    children(n, pre || tag == "pre"); flush(); kind = before
                }
                else -> {
                    val look = when (tag) { "i", "em", "cite", "dfn" -> Look.ITALIC; "b", "strong" -> Look.BOLD; else -> null }
                    val from = line.length
                    children(n, pre)
                    if (look != null && line.length > from) styles += Styled(from, line.length, look)
                }
            }
        }

        private fun append(s: String, pre: Boolean) {
            if (pre) { line.append(s); return }
            for (c in s) if (c == ' ' || c == '\n' || c == '\t' || c == '\r') { if (line.isNotEmpty() && line.last() != ' ' && line.last() != '\n') line.append(' ') } else if (c != '\u00AD') line.append(c)
        }
        private fun trimEnd() { while (line.isNotEmpty() && line.last() == ' ') line.setLength(line.length - 1) }

        private fun flush() {
            trimEnd()
            val text = line.toString(); line.setLength(0)
            val kept = styles.map { it.copy(to = minOf(it.to, text.length)) }.filter { it.from < it.to }; styles.clear()
            if (text.isNotBlank() && text != "•") add(Block(end, kind, text, kept))
        }
        /** Some books put a whole chapter in one paragraph. In pieces it stays quick, and fits in what Android can draw. No letter moves. */
        private fun add(b: Block) {
            var from = 0
            while (b.text.length - from > MOST) {
                val space = b.text.lastIndexOfAny(charArrayOf(' ', '\n'), from + MOST - 1); val to = if (space > from) space + 1 else from + MOST
                out += b.piece(from, to); from = to
            }
            out += if (from == 0) b else b.piece(from, b.text.length)
        }
        private fun Block.piece(from: Int, to: Int) = Block(at + from, kind, text.substring(from, to).let { if (it.endsWith('\n')) it.dropLast(1) + ' ' else it }, styles.mapNotNull { x -> Styled(maxOf(x.from, from) - from, minOf(x.to, to) - from, x.look).takeIf { it.from < it.to } })
    }

    companion object {
        /** A chapter as a site has it, at [address]. Its pictures keep their whole address, or are in the text themselves. */
        fun chapter(html: String, address: String, title: String): BookText {
            val out = ArrayList<Block>(); val page = Jsoup.parse(html, address)
            Collector(out, address, HashMap()) { n ->
                // Many sites load pictures late, and have the real address somewhere else.
                listOf("data-src", "data-lazy-src", "data-original", "src").firstNotNullOfOrNull { a -> n.attr(a).trim().takeIf { it.startsWith("data:image/") && a == "src" } ?: n.absUrl(a).takeIf { it.startsWith("http") } }
            }.walk(page.body())
            fun bare(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
            val named = bare(title); val head = out.take(3).filter { it.image == null }.joinToString("") { bare(it.text) }
            val all = if (named.isEmpty() || out.isEmpty() || named in head || out.first().kind == Block.Kind.HEADING) out else ArrayList<Block>().also { l -> val h = Block(0, Block.Kind.HEADING, title); l += h; out.mapTo(l) { it.copy(at = it.at + h.length) } }
            return BookText(title, null, null, if (all.isEmpty()) emptyList() else listOf(Chapter(title, 0, all.last().let { it.at + it.length })), all)
        }

        private const val MOST = 4000
        private val FONTS = listOf(".ttf", ".otf", ".woff", ".woff2")
        private val SKIP = setOf("script", "style", "head", "template", "audio", "video", "iframe", "object", "rp", "rt", "math")
        private val OWN_LINE = setOf("p", "div", "section", "article", "header", "footer", "aside", "main", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "ul", "ol", "li", "dl", "dt", "dd", "table", "tr", "figure", "figcaption", "pre", "nav", "address", "center")

        /** Where [href] leads, seen from the file at [from]. */
        private fun join(from: String, href: String, mark: Boolean = false): String {
            val path = runCatching { URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8") }.getOrDefault(href.substringBefore('#'))
            val out = ArrayList(from.split('/').dropLast(1))
            if (path.isEmpty()) out += from.substringAfterLast('/')
            for (p in path.split('/')) when (p) { "", "." -> Unit; ".." -> out.removeLastOrNull(); else -> out += p }
            return out.joinToString("/") + if (mark && '#' in href) "#" + href.substringAfter('#') else ""
        }
        private fun java.io.InputStream.readNBytesOf(most: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(64 * 1024)
            while (out.size() < most) { val n = read(buffer, 0, minOf(buffer.size, most - out.size())); if (n < 0) break; out.write(buffer, 0, n) }
            return out.toByteArray()
        }
    }
}
