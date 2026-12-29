package app.materialbox.books

import app.materialbox.books.data.AudioChapter
import app.materialbox.books.data.AudioCopy
import app.materialbox.books.data.AudioPart
import app.materialbox.books.data.Library
import app.materialbox.books.data.SamePlace
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.TextCopy
import app.materialbox.books.details.BookInfo
import app.materialbox.books.player.M4bChapters
import app.materialbox.books.player.Mark
import app.materialbox.books.text.Chapter
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {
    private fun text(vararg names: String) = TextCopy("b.epub", "x", 1, names.mapIndexed { i, n -> Chapter(n, i * 1000, (i + 1) * 1000) })
    private fun audio(vararg names: String) = AudioCopy(names.map { AudioPart(it, it, 60_000) }, "x", 1, names.mapIndexed { i, n -> AudioChapter(n, i * 60_000L, (i + 1) * 60_000L) })

    @Test fun fromReadingToListening() {
        val t = text("Cover", "1. The pier", "2. Fog", "Afterword"); val a = audio("Opening credits", "Chapter One", "Chapter 2 - Fog")
        assertEquals(60_000L + 30_000, SamePlace.inAudio(1500, t, a)); assertEquals(120_000L + 15_000, SamePlace.inAudio(2250, t, a))
        assertEquals(1500, SamePlace.inText(90_000, t, a))
        // Nothing matches: as far into the whole book.
        assertEquals(157_500L, SamePlace.inAudio(3500, t, a))
        assertEquals(listOf(4, 12, 7, null, 1, null), listOf("IV", "Chapter XII. Home", "Seven", "Ivy", "1 The start", "I went home").map(SamePlace::number))
        assertNull(SamePlace.match(0, listOf("Chapter 1", "Chapter 1"), listOf("Chapter 1")))
    }

    @Test fun findsTheFile() {
        val a = audio("a", "b", "c")
        assertEquals(1 to 5_000L, a.find(65_000)); assertEquals(2 to 60_000L, a.find(999_000)); assertEquals(0 to 0L, a.find(-5)); assertEquals(120_000L, a.startOf(2))
    }

    @Test fun libraryKeepsPlaces() = runBlocking {
        val dir = Files.createTempDirectory("lib").toFile(); val scope = CoroutineScope(Dispatchers.Default); var clock = 5L
        val lib = Library(dir, scope) { clock++ }; val b = lib.add(BookInfo("Night Ferry", "Ivy Lane"))
        assertEquals(b, lib.add(BookInfo("The Night Ferry", "Ivy Lane"))); assertEquals(ShelfKind.WANT, b.shelf)
        lib.change(b.id) { it.copy(text = text("One", "Two"), audio = audio("One", "Two")) }
        lib.read(b.id, 500); lib.heard(b.id, 30_000)
        val again = Library(dir, scope).book(b.id)!!
        assertEquals(0.25f, again.readPart); assertEquals(0.25f, again.part); assertTrue(again.listenedLast); assertEquals(ShelfKind.READING, again.shelf)
        lib.read(b.id, 1990); assertEquals(ShelfKind.FINISHED, lib.book(b.id)!!.shelf)
        lib.file(b.id, true, "x").apply { parentFile!!.mkdirs(); writeText("x") }
        lib.removeFiles(b.id, true); assertNull(lib.book(b.id)!!.audio); assertEquals(30_000L, lib.book(b.id)!!.heardToMs); assertTrue(!lib.folder(b.id, true).exists())
        // A damaged list is set aside, never written over.
        File(dir, "library.json").writeText("{"); assertEquals(0, Library(dir, scope).load().size); assertEquals("{", File(dir, "library.json.broken").readText())
    }

    private fun box(type: String, vararg inside: ByteArray) = inside.fold(ByteArray(0)) { a, b -> a + b }.let { d -> bytes { writeInt(d.size + 8); writeBytes(type); write(d) } }
    private fun bytes(block: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).block() }.toByteArray()
    private fun ints(vararg n: Int) = bytes { n.forEach(::writeInt) }
    private fun file(vararg b: ByteArray) = File.createTempFile("audio", ".m4b").apply { deleteOnExit(); writeBytes(b.fold(ByteArray(0)) { x, y -> x + y }) }

    @Test fun chaptersInsideAudio() {
        val ftyp = box("ftyp", ByteArray(4)); val head = box("mvhd", ints(0, 0, 0, 1000, 90_000))
        val quick = box("udta", box("chpl", bytes { writeInt(0x01000000); writeInt(0); writeByte(2); writeLong(0); writeByte(3); writeBytes("One"); writeLong(300_000_000); writeByte(3); writeBytes("Two") }))
        assertEquals(M4bChapters.Found(90_000, listOf(Mark("One", 0), Mark("Two", 30_000))), M4bChapters.read(file(ftyp, box("moov", head, quick))))

        val names = bytes { writeShort(3); writeBytes("One"); writeShort(3); writeBytes("Two") }; val at = ftyp.size + 8
        val sound = box("trak", box("tkhd", ints(0, 0, 0, 1)), box("tref", box("chap", ints(2))))
        val table = box("stbl", box("stts", ints(0, 2, 1, 300, 1, 600)), box("stsz", ints(0, 5, 2)), box("stsc", ints(0, 1, 1, 2, 1)), box("stco", ints(0, 1, at)))
        val texts = box("trak", box("tkhd", ints(0, 0, 0, 2)), box("mdia", box("mdhd", ints(0, 0, 0, 10, 900)), box("minf", table)))
        assertEquals(listOf(Mark("One", 0), Mark("Two", 30_000)), M4bChapters.read(file(ftyp, box("mdat", names), box("moov", head, sound, texts)))!!.marks)
        assertNull(M4bChapters.read(file("ID3 not this kind".toByteArray())))
    }
}
