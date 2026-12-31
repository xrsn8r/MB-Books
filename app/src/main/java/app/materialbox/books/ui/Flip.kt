package app.materialbox.books.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Bending a page takes a shader, which came with Android 13. Before that pages slide. */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
val canFlip get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** For a tap: about as long as a hand takes. */
internal val FlipByItself = tween<Float>(620, easing = FastOutSlowInEasing)
/** Once the finger lets go. */
internal val FlipOn = spring<Float>(Spring.DampingRatioNoBouncy, 170f)

/** Where the finger took hold of the page: 0 is the top and 1 the bottom. That corner comes up first. */
@Stable
class Grip { var y by mutableFloatStateOf(0.8f) }

fun Modifier.grips(grip: Grip) = pointerInput(grip) {
    awaitEachGesture { val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); grip.y = (down.position.y / size.height).coerceIn(0f, 1f) }
}

/**
 * Page [i] of a pager, made of [paper], that bends over as it's turned. The page below lies still. The pager goes on doing everything
 * else. [fromRight]: the book is read from right to left.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
fun FlippingPage(pager: PagerState, i: Int, paper: Color, grip: Grip, fromRight: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val shader = remember { RuntimeShader(CURL) }
    // Pages nearer the front of the book lie on top.
    Box(Modifier.zIndex(-(i % 1000).toFloat()).fillMaxSize().graphicsLayer {
        val turned = pager.currentPage + pager.currentPageOffsetFraction - i
        if (turned <= -1f || turned >= 1f || turned == 0f) return@graphicsLayer
        translationX = turned * size.width * if (fromRight) -1 else 1
        if (turned < 0) return@graphicsLayer
        val dark = paper.luminance() < 0.3f; val c = curl(turned, grip.y, size.width, size.height)
        shader.setFloatUniform("size", size.width, size.height); shader.setFloatUniform("dir", c.x, c.y)
        shader.setFloatUniform("fold", c.fold); shader.setFloatUniform("r", c.radius); shader.setFloatUniform("mirror", if (fromRight) 1f else 0f)
        shader.setFloatUniform("lift", (turned / 0.06f).coerceAtMost(1f)); shader.setFloatUniform("glow", if (dark) 1f else 0f)
        shader.setColorUniform("paper", paper.toArgb()); shader.setColorUniform("back", (if (dark) lerp(paper, Color.White, 0.23f) else lerp(paper, Color.Black, 0.04f)).toArgb())
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "page").asComposeRenderEffect()
    }, content = content)
}

/** The page is flat up to [fold], measured along ([x], [y]), and goes around a cylinder of [radius] after that. */
internal class Curl(val x: Float, val y: Float, val fold: Float, val radius: Float)

/** Follows the finger: the fold goes through the point where it is. Starts and ends upright, and leans over in between. */
internal fun curl(turned: Float, grip: Float, width: Float, height: Float): Curl {
    val lean = (grip - 0.5f) * 2 * MOST_LEAN * sin(PI.toFloat() * turned.pow(0.6f)); val x = cos(lean); val y = sin(lean); val r = width * 0.085f
    // With the top corner in hand the fold leans the other way.
    return Curl(x, y, width * (1 - turned) * x + height * grip * y - r * 1.4f * turned, r)
}
private const val MOST_LEAN = 0.42f

private const val CURL = """
uniform shader page;
uniform float2 size;
uniform float2 dir;
uniform float fold;
uniform float r;
uniform float mirror;
uniform float lift;
uniform float glow;
layout(color) uniform half4 paper;
layout(color) uniform half4 back;

const float PI = 3.14159265;

half3 front(float2 p) { half4 c = page.eval(mirror > 0.5 ? float2(size.x - p.x, p.y) : p); return c.rgb + paper.rgb * (1 - c.a); }
float beyond(float2 p) { return length(max(max(-p, p - size), 0.0)); }
// How much of a pixel the page covers, so its edges are smooth.
float covers(float2 p) { float2 d = max(-p, p - size); return clamp(0.5 - max(d.x, d.y), 0.0, 1.0); }
// What the part that has bent over takes away from the light, next to its edge.
float shade(float2 q) { return 1 - 0.42 * exp(-beyond(q) / (r * 0.8)) * lift; }
half4 over(half4 below, half3 c, float a) { return half4(c * a + below.rgb * (1 - a), a + below.a * (1 - a)); }

half4 main(float2 xy) {
    float2 p = mirror > 0.5 ? float2(size.x - xy.x, xy.y) : xy;
    float t = dot(p, dir) - fold;
    if (t >= r) {
        // The page below, in the shadow of the bend.
        float2 q = p + dir * (r * PI / 2 - t);
        float d = (t - r) / r;
        return half4(0, 0, 0, 0.5 * exp(-d * 1.3) * (1 - smoothstep(0.0, r, beyond(q))) * lift);
    }
    half4 c;
    float2 q;
    float up;
    if (t > 0) {
        up = asin(t / r);
        float2 f = p + dir * (r * up - t);
        c = half4(0, 0, 0, 0.5 * exp(-beyond(f) / r) * lift);
        q = p + dir * (r * (PI - up) - t);
        c = over(c, front(f) * (1 - 0.5 * (t / r) * (t / r)) * shade(q) + 0.05 * glow * sin(up), covers(f));
    } else {
        up = 0;
        q = p + dir * (PI * r - 2 * t);
        c = half4(front(p) * shade(q), 1);
    }
    // The back of the page, with a little of its print showing through.
    half3 b = mix(back.rgb, front(q), 0.13);
    float bend = t > 0 ? sin(up) : 0.0;
    b *= 1 - 0.38 * bend * bend - 0.10 * exp(min(t, 0.0) / (r * 1.5)) * (1 - bend);
    b += (glow > 0.5 ? 0.12 : 0.03) * pow(max(cos(up - 0.55), 0.0), 10.0) * step(0.0, t + r) * smoothstep(-r, 0.0, t);
    float2 e = min(q, size - q);
    b += glow * 0.2 * (1 - smoothstep(0.0, 2.5, min(e.x, e.y)));
    return over(c, clamp(b, 0.0, 1.0), covers(q));
}
"""
