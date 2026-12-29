package app.materialbox.books

import app.materialbox.books.text.Block
import app.materialbox.books.text.BookException
import app.materialbox.books.text.Epub
import app.materialbox.books.text.Look
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Makes small books for tests. */
object Books {
    fun zip(vararg files: Pair<String, Any>): File = File.createTempFile("book", ".epub").apply {
        deleteOnExit()
        ZipOutputStream(outputStream()).use { z -> files.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c as? ByteArray ?: (c as String).toByteArray()); z.closeEntry() } }
    }
    const val CONTAINER = """<?xml version="1.0"?><container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
    fun opf(items: String, spine: String) = """<?xml version="1.0"?><package xmlns:dc="http://purl.org/dc/elements/1.1/"><metadata><dc:title>Night Ferry</dc:title><dc:creator>Ivy Lane</dc:creator><meta name="cover" content="c"/></metadata><manifest>$items</manifest><spine toc="ncx">$spine</spine></package>"""
    val simple get() = zip(
        "META-INF/container.xml" to CONTAINER,
        "OEBPS/book.opf" to opf("""<item id="one" href="t/one%20a.xhtml" media-type="application/xhtml+xml"/><item id="two" href="t/two.xhtml" media-type="application/xhtml+xml"/><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/><item id="c" href="img/c.png" media-type="image/png"/>""", """<itemref idref="one"/><itemref idref="two"/>"""),
        "OEBPS/toc.ncx" to """<ncx><navMap><navPoint id="a"><navLabel><text>Part One</text></navLabel><content src="t/one%20a.xhtml"/><navPoint id="b"><navLabel><text>1. The pier</text></navLabel><content src="t/one%20a.xhtml#s"/></navPoint></navPoint><navPoint id="d"><navLabel><text>2. Fog</text></navLabel><content src="t/two.xhtml#here"/></navPoint></navMap></ncx>""",
        "OEBPS/t/one a.xhtml" to """<html><head><title>x</title><style>p{}</style></head><body><h1 id="s">The pier</h1><p>It was <i>very</i>
            late,&nbsp;and   <b>cold</b>.<br/>Then rain.</p><script>alert(1)</script><p> </p><img src="../img/c.png" alt="Map"/><hr/></body></html>""",
        "OEBPS/t/two.xhtml" to """<html><body><p>Before.</p><div id="here"><blockquote><p>Fog came.</p></blockquote><ul><li>One</li><li>Two</li></ul></div></body></html>""",
        "OEBPS/img/c.png" to byteArrayOf(1, 2, 3),
    )
}

class EpubTest {
    @Test fun readsABook() {
        val file = Books.simple; val b = Epub(file).read()
        assertEquals("Night Ferry" to "Ivy Lane", b.title to b.author)
        assertEquals(listOf("The pier", "It was very late,\u00A0and cold.\nThen rain.", "Map", "", "Before.", "Fog came.", "•  One", "•  Two"), b.blocks.map { it.text })
        assertEquals(listOf(Block.Kind.HEADING, Block.Kind.TEXT, Block.Kind.PICTURE, Block.Kind.BREAK, Block.Kind.TEXT, Block.Kind.QUOTE, Block.Kind.TEXT, Block.Kind.TEXT), b.blocks.map { it.kind })
        assertEquals(listOf("very" to Look.ITALIC, "cold" to Look.BOLD), b.blocks[1].styles.map { b.blocks[1].text.substring(it.from, it.to) to it.look })
        assertEquals("OEBPS/img/c.png", b.cover); assertArrayEquals(byteArrayOf(1, 2, 3), Epub(file).picture(b.blocks[2].image!!)); assertNull(Epub(file).picture("../../etc/passwd"))
        assertEquals(listOf("1. The pier", "2. Fog"), b.chapters.map { it.title })
        assertEquals(b.length, b.chapters.last().to); assertEquals(5, b.blocks(b.chapters[0]).size); assertEquals("Fog came.", b.blocks(b.chapters[1]).first().text)
        // Every letter belongs to one block and one chapter.
        for (p in 0 until b.length) { val k = b.blocks[b.blockAt(p)]; assertTrue(p in k.at until k.at + k.length); assertTrue(p in b.chapters[b.chapterAt(p)].let { it.from until it.to }) }
    }

    @Test fun aChapterInOneParagraph() {
        val words = (1..9000).joinToString(" ") { if (it % 100 == 0) "line$it<br/>" else "word$it" }
        val items = """<item id="a" href="a.xhtml" media-type="application/xhtml+xml"/>"""
        val b = Epub(Books.zip("META-INF/container.xml" to Books.CONTAINER, "OEBPS/book.opf" to Books.opf(items, """<itemref idref="a"/>"""), "OEBPS/a.xhtml" to "<body><p>$words <b>the end</b></p></body>")).read()
        assertTrue(b.blocks.size > 10 && b.blocks.all { it.text.length <= 4000 }); b.blocks.zipWithNext { x, y -> assertEquals(x.at + x.length, y.at) }
        assertEquals((1..9000).map { if (it % 100 == 0) "line$it" else "word$it" } + listOf("the", "end"), b.blocks.joinToString("") { it.text }.split(Regex("\\s+")).filter { it.isNotEmpty() })
        b.blocks.last().let { l -> assertEquals("the end", l.styles.single().let { l.text.substring(it.from, it.to) }) }
    }

    @Test fun newerTableAndNone() {
        val items = """<item id="n" href="n.xhtml" properties="nav" media-type="application/xhtml+xml"/><item id="a" href="a.xhtml" media-type="application/xhtml+xml"/><item id="b" href="b.xhtml" media-type="application/xhtml+xml"/>"""
        val pages = arrayOf<Pair<String, Any>>("META-INF/container.xml" to Books.CONTAINER, "OEBPS/book.opf" to Books.opf(items, """<itemref idref="a"/><itemref idref="b"/>"""), "OEBPS/a.xhtml" to "<p>Title page</p>", "OEBPS/b.xhtml" to "<h2>Home</h2><p>Text</p>")
        assertEquals(listOf("Beginning", "Home again"), Epub(Books.zip(*pages, "OEBPS/n.xhtml" to """<nav epub:type="landmarks"><a href="a.xhtml">No</a></nav><nav epub:type="toc"><ol><li><a href="b.xhtml">Home again</a></li></ol></nav>""")).read().chapters.map { it.title })
        assertEquals(listOf("Part 1", "Home"), Epub(Books.zip(*pages)).read().chapters.map { it.title })
    }

    @Test fun saysWhatsWrong() {
        fun problem(f: File) = try { Epub(f).read(); fail(); "" } catch (e: BookException) { e.message!! }
        assertTrue("copy protected" in problem(Books.zip("META-INF/container.xml" to Books.CONTAINER, "META-INF/encryption.xml" to """<encryption><enc:EncryptedData xmlns:enc="x"><enc:CipherData><enc:CipherReference URI="OEBPS/a.xhtml"/></enc:CipherData></enc:EncryptedData></encryption>""")))
        assertTrue("damaged" in problem(Books.zip("META-INF/container.xml" to Books.CONTAINER, "META-INF/encryption.xml" to """<encryption><enc:CipherReference URI="f/a.otf"/></encryption>""")))
        assertTrue("isn't a book" in problem(File.createTempFile("xxx", ".epub").apply { writeText("hello") })); assertTrue("isn't a book" in problem(Books.zip("a" to "b")))
    }
}
