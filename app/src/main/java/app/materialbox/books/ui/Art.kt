package app.materialbox.books.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import app.materialbox.common.attempt
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What a cover gives its page: a heavily blurred copy, made once from a tiny picture so it costs nothing to draw, and
 * its colour as a [hue] for small accents (null for a grey one).
 */
class Look(val soft: ImageBitmap, private val hue: Hct?) {
    /** Light enough to read on black, or dark enough on white. */
    fun accent(dark: Boolean): Color? = hue?.let { Color(Hct.from(it.hue, it.chroma.coerceIn(20.0, 48.0), if (dark) 82.0 else 38.0).toInt()) }
    /** The page of a book in the colours of its cover. */
    fun paper(dark: Boolean): Color? = hue?.let { Color(Hct.from(it.hue, it.chroma.coerceAtMost(22.0), if (dark) 9.0 else 95.0).toInt()) }
    fun mark(dark: Boolean): Color? = hue?.let { Color(Hct.from(it.hue, it.chroma.coerceIn(20.0, 40.0), if (dark) 26.0 else 84.0).toInt()) }
}

object Looks {
    private const val SIZE = 72
    private val known = LruCache<String, Look>(40)
    fun known(url: String?): Look? = url?.let { known[it] }

    suspend fun load(context: Context, url: String): Look? {
        known(url)?.let { return it }
        val request = ImageRequest.Builder(context).data(url).size(SIZE * 2).allowHardware(false).build()
        val from = (SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null).image.toBitmap()
        return withContext(Dispatchers.Default) {
            val h = (SIZE * from.height / from.width.coerceAtLeast(1)).coerceIn(1, SIZE * 3)
            val small = Bitmap.createScaledBitmap(from, SIZE, h, true); val pixels = IntArray(SIZE * h).also { small.getPixels(it, 0, SIZE, 0, 0, SIZE, h) }
            val seed = Score.score(QuantizerCelebi.quantize(pixels, 96), 1, 0, true).firstOrNull()?.takeIf { it != 0 }
            Look(Bitmap.createBitmap(blur(pixels, SIZE, h, 9), SIZE, h, Bitmap.Config.ARGB_8888).asImageBitmap(), seed?.let(Hct::fromInt))
        }.also { known.put(url, it) }
    }

    /** Three box blurs each way, which is close to a gaussian. Edges repeat. */
    internal fun blur(pixels: IntArray, w: Int, h: Int, radius: Int): IntArray {
        var a = pixels
        repeat(3) { a = pass(pass(a, w, h, radius, 1, w), h, w, radius, w, 1) }
        return a
    }

    private fun pass(src: IntArray, length: Int, lines: Int, radius: Int, step: Int, stride: Int): IntArray {
        val out = IntArray(src.size); val n = radius * 2 + 1
        for (line in 0 until lines) {
            val start = line * stride; var r = 0; var g = 0; var b = 0
            for (i in -radius..radius) { val p = src[start + i.coerceIn(0, length - 1) * step]; r += p shr 16 and 0xFF; g += p shr 8 and 0xFF; b += p and 0xFF }
            for (i in 0 until length) {
                out[start + i * step] = (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
                val add = src[start + (i + radius + 1).coerceAtMost(length - 1) * step]; val sub = src[start + (i - radius).coerceAtLeast(0) * step]
                r += (add shr 16 and 0xFF) - (sub shr 16 and 0xFF); g += (add shr 8 and 0xFF) - (sub shr 8 and 0xFF); b += (add and 0xFF) - (sub and 0xFF)
            }
        }
        return out
    }
}

/** Null until it's there. One that was seen before is there from the first frame. */
@Composable
fun rememberLook(url: String?): Look? {
    val context = LocalContext.current
    val look by produceState(Looks.known(url), url) { value = Looks.known(url); if (value == null && url != null) value = attempt { Looks.load(context, url) }.getOrNull() }
    return look
}
