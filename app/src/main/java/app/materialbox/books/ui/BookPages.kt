package app.materialbox.books.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.Highlight
import app.materialbox.books.text.Leaf
import app.materialbox.books.text.Slice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Words being chosen with a finger, in letters of the whole book. */
data class Chosen(val from: Int, val to: Int)

/** Finds the word around a letter, or null where there's no text. */
private fun wordAt(slices: List<Slice>, at: Offset): IntRange? {
    val s = slices.lastOrNull { it.y <= at.y } ?: return null; val t = s.piece.text ?: return null
    val word = t.getWordBoundary(t.getOffsetForPosition(Offset(at.x - s.piece.inset, at.y - s.top)))
    return s.piece.block.at + word.start..s.piece.block.at + maxOf(word.end, word.start)
}

/** Some lines of the book, with what's marked in them. Long press and drag to choose words. */
@Composable
fun BookLines(
    leaf: Leaf, marks: List<Highlight>, chosen: Chosen?, markColour: Color, picture: (String) -> ByteArray?, modifier: Modifier = Modifier, wraps: Boolean = false, /** Where the text starts. The margins can be tapped too. */ start: Offset = Offset.Zero,
    onChoose: (Chosen, done: Boolean) -> Unit, onTap: (Offset, IntSize, place: Int?) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val choose by rememberUpdatedState(onChoose); val tap by rememberUpdatedState(onTap)
    val pictures by produceState(emptyMap<String, ImageBitmap>(), leaf) {
        val names = leaf.slices.mapNotNull { it.piece.block.image }; if (names.isEmpty()) return@produceState
        value = withContext(Dispatchers.IO) { names.mapNotNull { n -> val s = leaf.slices.first { it.piece.block.image == n }.piece.size; picture(n)?.let { small(it, s.width.toInt()) }?.let { n to it } }.toMap() }
    }
    val words = leaf.slices.joinToString("\n") { s -> val t = s.piece.text; if (t == null) "Picture" else t.layoutInput.text.text.substring(t.getLineStart(s.fromLine), t.getLineEnd(s.toLine)) }
    val tall = with(LocalDensity.current) { leaf.slices.last().let { it.y + it.height }.toDp() + 1.dp }
    Canvas(
        modifier.fillMaxWidth().then(if (wraps) Modifier.height(tall) else Modifier).semantics { text = AnnotatedString(words) }
            .pointerInput(leaf, start) { detectTapGestures { at -> tap(at, size, wordAt(leaf.slices, at - start)?.first) } }
            .pointerInput(leaf, start) {
                var first: IntRange? = null; var now: Chosen? = null
                detectDragGesturesAfterLongPress(
                    { at -> first = wordAt(leaf.slices, at - start)?.takeIf { !it.isEmpty() }; first?.let { haptics.performHapticFeedback(HapticFeedbackType.LongPress); now = Chosen(it.first, it.last).also { c -> choose(c, false) } } },
                    { now?.let { choose(it, true) } }, { now?.let { choose(it, true) } },
                ) { change, _ ->
                    change.consume(); val a = first ?: return@detectDragGesturesAfterLongPress; val b = wordAt(leaf.slices, change.position - start) ?: return@detectDragGesturesAfterLongPress
                    val next = Chosen(minOf(a.first, b.first), maxOf(a.last, b.last))
                    if (next != now) { now = next; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); choose(next, false) }
                }
            },
    ) { translate(start.x, start.y) {
        leaf.slices.forEach { s ->
            val t = s.piece.text
            if (t == null) { pictures[s.piece.block.image]?.let { drawImage(it, dstOffset = IntOffset(s.piece.inset.toInt(), s.y.toInt()), dstSize = IntSize(s.piece.size.width.toInt(), s.piece.size.height.toInt())) }; return@forEach }
            val first = t.getLineTop(s.fromLine); val last = t.getLineBottom(s.toLine)
            translate(s.piece.inset, s.top) {
                // A little room, so tall letters at the edge aren't cut.
                clipRect(-size.width, first - if (s.fromLine == 0) 40f else 0f, size.width * 2, last + if (s.toLine == t.lineCount - 1) 40f else 0f) {
                    fun mark(from: Int, to: Int, colour: Color) {
                        val at = s.piece.block.at; val length = t.layoutInput.text.length; val a = (from - at).coerceIn(0, length); val b = (to - at).coerceIn(0, length)
                        if (a < b) drawPath(t.getPathForRange(a, b), colour)
                    }
                    marks.forEach { mark(it.from, it.to, markColour) }
                    chosen?.let { mark(it.from, it.to, markColour.copy(alpha = 0.75f)) }
                    drawText(t)
                }
            }
        }
    } }
}

private fun small(bytes: ByteArray, width: Int): ImageBitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((o.outWidth / width.coerceAtLeast(1)).coerceAtLeast(1)) })?.asImageBitmap()
}.getOrNull()
