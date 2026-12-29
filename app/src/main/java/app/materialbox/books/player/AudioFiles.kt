package app.materialbox.books.player

import java.io.File
import java.io.RandomAccessFile

/** A chapter as an audio file names it. */
data class Mark(val title: String, val startMs: Long)

/** Reads the chapters out of M4B and M4A files, in both ways they're written. Null when it isn't such a file. */
object M4bChapters {
    data class Found(val lengthMs: Long, val marks: List<Mark>)

    fun read(file: File): Found? = runCatching { RandomAccessFile(file, "r").use { Reader(it).read() } }.getOrNull()

    private class Box(val type: String, val from: Long, val to: Long)

    private class Reader(private val f: RandomAccessFile) {
        fun read(): Found? {
            val top = boxes(0, f.length()); if (top.none { it.type == "ftyp" }) return null
            val moov = top.firstOrNull { it.type == "moov" } ?: return null
            val inside = boxes(moov)
            val head = inside.first { it.type == "mvhd" }
            val length = time(head)
            val quick = child(moov, "udta", "chpl")?.let(::chpl).orEmpty()
            val marks = quick.ifEmpty { track(inside.filter { it.type == "trak" }) }
            return Found(length, marks.sortedBy { it.startMs }.distinctBy { it.startMs })
        }

        /** The duration in a header box, in milliseconds. */
        private fun time(b: Box): Long { val (scale, length) = clock(b); return length * 1000 / scale }
        private fun clock(b: Box): Pair<Long, Long> {
            f.seek(b.from); val wide = f.read() == 1; f.skipBytes(3 + if (wide) 16 else 8)
            val scale = u32().coerceAtLeast(1)
            return scale to if (wide) f.readLong() else u32()
        }

        private fun chpl(b: Box): List<Mark> {
            f.seek(b.from); val version = f.read(); f.skipBytes(3); if (version == 1) f.skipBytes(4)
            val count = if (version == 1) f.read() else u32().toInt()
            return (0 until count.coerceIn(0, 5000)).mapNotNull { val at = f.readLong() / 10_000; val name = ByteArray(f.read()).also(f::readFully).decodeToString().trim(); if (f.filePointer > b.to) null else Mark(name, at) }
        }

        /** A second track of texts, each shown from the start of its chapter. */
        private fun track(tracks: List<Box>): List<Mark> {
            val wanted = tracks.firstNotNullOfOrNull { t -> child(t, "tref", "chap")?.let { f.seek(it.from); u32() } } ?: return emptyList()
            val t = tracks.firstOrNull { child(it, "tkhd")?.let { h -> f.seek(h.from); val wide = f.read() == 1; f.skipBytes(3 + if (wide) 16 else 8); u32() } == wanted } ?: return emptyList()
            val scale = clock(child(t, "mdia", "mdhd")!!).first
            val table = boxes(child(t, "mdia", "minf", "stbl")!!).associateBy { it.type }
            val times = ArrayList<Long>(); var at = 0L
            rows(table["stts"]!!) { val n = u32().toInt(); val each = u32(); repeat(n.coerceAtMost(MOST - times.size)) { times += at * 1000 / scale; at += each } }
            val sizes = ArrayList<Int>()
            table["stsz"]!!.let { b -> f.seek(b.from + 4); val same = u32().toInt(); val n = u32().toInt().coerceIn(0, MOST); repeat(n) { sizes += if (same != 0) same else u32().toInt() } }
            val chunks = ArrayList<Long>()
            table["stco"]?.let { b -> rows(b) { chunks += u32() } } ?: table["co64"]?.let { b -> rows(b) { chunks += f.readLong() } }
            val runs = ArrayList<Pair<Int, Int>>(); rows(table["stsc"]!!) { runs += u32().toInt() to u32().toInt(); f.skipBytes(4) }
            val out = ArrayList<Mark>(); var sample = 0
            for ((i, chunk) in chunks.withIndex()) {
                var from = chunk
                repeat(runs.lastOrNull { it.first <= i + 1 }?.second ?: 1) {
                    if (sample >= sizes.size || sample >= times.size) return out
                    f.seek(from); val n = f.readUnsignedShort(); val bytes = ByteArray(minOf(n, sizes[sample], 2000)).also(f::readFully)
                    val wide = bytes.size > 1 && (bytes[0].toInt() and 0xff) + (bytes[1].toInt() and 0xff) == 0xff + 0xfe
                    out += Mark((if (wide) bytes.toString(Charsets.UTF_16) else bytes.decodeToString()).trim(), times[sample]); from += sizes[sample]; sample++
                }
            }
            return out
        }

        private inline fun rows(b: Box, row: () -> Unit) { f.seek(b.from + 4); val n = u32().coerceAtMost(MOST.toLong()); for (i in 0 until n) row() }
        private fun child(b: Box, vararg path: String): Box? = path.fold(b as Box?) { at, type -> at?.let { boxes(it).firstOrNull { c -> c.type == type } } }
        private fun boxes(b: Box) = boxes(b.from, b.to)
        private fun boxes(from: Long, to: Long): List<Box> = buildList {
            var at = from
            while (at + 8 <= to) {
                f.seek(at); var size = u32(); val type = ByteArray(4).also(f::readFully).toString(Charsets.ISO_8859_1); var head = 8L
                if (size == 1L) { size = f.readLong(); head = 16 } else if (size == 0L) size = to - at
                if (size < head || at + size > to) break
                add(Box(type, at + head, at + size)); at += size
            }
        }
        private fun u32() = f.readInt().toLong() and 0xffffffffL
    }
    private const val MOST = 20_000
}
