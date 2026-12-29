package app.materialbox.books.text

import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** How the text of a book looks. */
data class Setting(val font: FontFamily, val size: Float, val spacing: Float, val ink: Color, val accent: Color, val width: Int, val height: Int)

/** A block with its lines, or a picture's size. [gap] is the room above it. */
class Piece(val block: Block, val text: TextLayoutResult?, val size: Size, val inset: Float, val gap: Float)

/** Some lines of a block, [y] from the top of its page. */
class Slice(val piece: Piece, val fromLine: Int, val toLine: Int, val y: Float) {
    /** Where the piece itself would start. */
    val top get() = y - (piece.text?.getLineTop(fromLine) ?: 0f)
    val height get() = piece.text?.let { it.getLineBottom(toLine) - it.getLineTop(fromLine) } ?: piece.size.height
    val from get() = piece.block.at + (piece.text?.getLineStart(fromLine) ?: 0)
    val to get() = piece.block.at + (piece.text?.getLineEnd(toLine) ?: piece.block.length)
}

/** One page: from the letter [from] up to [to] of the book. */
class Leaf(val slices: List<Slice>) {
    val from get() = slices.first().from
    val to get() = slices.last().to
}

/** Puts a book's blocks on pages. Slow for long chapters, so not on the main thread. */
class Typesetter(private val measurer: TextMeasurer, private val density: Density, private val picture: (String) -> ByteArray?) {
    fun piece(block: Block, before: Block?, s: Setting): Piece = with(density) {
        val line = (s.size * s.spacing).sp.toPx()
        val afterText = before?.kind == Block.Kind.TEXT
        when (block.kind) {
            Block.Kind.PICTURE -> {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                block.image?.let(picture)?.let { BitmapFactory.decodeByteArray(it, 0, it.size, o) }
                if (o.outWidth <= 0) return Piece(block, null, Size(0f, 0f), 0f, 0f)
                val scale = minOf(s.width / o.outWidth.toFloat(), s.height * 0.92f / o.outHeight, 2.5f * this.density)
                Piece(block, null, Size(o.outWidth * scale, o.outHeight * scale), (s.width - o.outWidth * scale) / 2, line * 0.5f)
            }
            else -> {
                val base = TextStyle(color = s.ink, fontFamily = s.font, fontSize = s.size.sp, lineHeight = (s.size * s.spacing).sp)
                val short = block.kind == Block.Kind.HEADING && block.text.length <= 4
                val style = when (block.kind) {
                    Block.Kind.HEADING -> base.copy(color = if (short) s.accent else s.ink, fontSize = (s.size * if (short) 2.7f else if (block.text.length < 40) 1.55f else 1.25f).sp, lineHeight = 1.25.em, fontWeight = if (short) FontWeight.Normal else FontWeight.Bold)
                    Block.Kind.QUOTE -> base.copy(fontStyle = FontStyle.Italic)
                    Block.Kind.BREAK -> base.copy(textAlign = TextAlign.Center, color = s.ink.copy(alpha = 0.6f))
                    // Only a paragraph that follows another starts further in.
                    else -> if (afterText) base.copy(textIndent = TextIndent(firstLine = (s.size * 1.7f).sp)) else base
                }
                val inset = if (block.kind == Block.Kind.QUOTE) line * 0.7f else 0f
                val spans = block.styles.mapNotNull { x -> val end = x.to.coerceAtMost(block.text.length); if (x.from >= end) null else AnnotatedString.Range(if (x.look == Look.BOLD) SpanStyle(fontWeight = FontWeight.Bold) else SpanStyle(fontStyle = FontStyle.Italic), x.from, end) }
                val text = AnnotatedString(if (block.kind == Block.Kind.BREAK) "•   •   •" else block.text, spans)
                val laid = measurer.measure(text, style, constraints = Constraints.fixedWidth((s.width - inset * 2).toInt().coerceAtLeast(1)), skipCache = true)
                val gap = when { before == null -> 0f; block.kind == Block.Kind.HEADING -> line * 1.2f; before.kind == Block.Kind.HEADING -> line * 0.8f; block.kind == Block.Kind.TEXT && afterText -> 0f; else -> line * 0.6f }
                Piece(block, laid, Size(laid.size.width.toFloat(), laid.size.height.toFloat()), inset, gap)
            }
        }
    }

    fun leaves(blocks: List<Block>, s: Setting): List<Leaf> {
        val out = ArrayList<Leaf>(); var page = ArrayList<Slice>(); var y = 0f
        fun turn() { if (page.isNotEmpty()) out += Leaf(page); page = ArrayList(); y = 0f }
        blocks.forEachIndexed { i, b ->
            val p = piece(b, blocks.getOrNull(i - 1), s)
            if (y > 0) y += p.gap
            val t = p.text
            if (t == null) { if (p.size.height <= 0f) return@forEachIndexed; if (y + p.size.height > s.height) turn(); page.add(Slice(p, 0, 0, y)); y += p.size.height; return@forEachIndexed }
            var line = 0
            while (line < t.lineCount) {
                var last = line - 1
                while (last + 1 < t.lineCount && y + t.getLineBottom(last + 1) - t.getLineTop(line) <= s.height) last++
                // A heading stays with what follows, and no line stands alone at the bottom of a page.
                if (b.kind == Block.Kind.HEADING && y > s.height * 0.8f) last = line - 1
                if (last == 0 && t.lineCount > 2 && page.isNotEmpty()) last = -1
                if (last < line) { if (page.isEmpty()) last = line else { turn(); continue } }
                page.add(Slice(p, line, last, y)); y += t.getLineBottom(last) - t.getLineTop(line); line = last + 1
                if (line < t.lineCount) turn()
            }
        }
        turn(); return out
    }
}
