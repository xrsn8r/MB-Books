package app.materialbox.books.ui

import app.materialbox.common.LocalLiquidGlass
import app.materialbox.common.LocalGlassTop
import app.materialbox.common.seenThroughGlass
import app.materialbox.common.pane
import app.materialbox.common.clearGlass
import app.materialbox.common.GlassSwitch
import app.materialbox.common.largeTitle
import app.materialbox.common.Holds
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.details.BookInfo
import app.materialbox.common.LocalPowerSave
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials

/** The shape of a book: straighter at its spine. */
val BookShape = RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp, topEnd = 12.dp, bottomEnd = 12.dp)
const val BOOK_RATIO = 1f / 1.48f

/** The cover, blurred until only its light is left, melting into the app's own background. */
@Composable
fun Backdrop(cover: String?, modifier: Modifier = Modifier, strength: Float = 1f, /** Where it's gone, as a part of the page. */ until: Float = 0.62f) {
    val page = MaterialTheme.colorScheme.background
    // In the Liquid glass style only the page of a book is lit by its cover, and Home by the one in front.
    if (LocalLiquidGlass.current && strength < 1f) return
    val look = rememberLook(cover); val dark = LocalDarkTheme.current
    Box(modifier.fillMaxSize().seenThroughGlass().background(page)) {
        Crossfade(look, animationSpec = tween(500), label = "backdrop") { l ->
            if (l != null) Image(l.soft, null, Modifier.fillMaxSize().drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to page.copy(alpha = 1f - (if (dark) 0.78f else 0.6f) * strength), until * 0.45f to page.copy(alpha = 1f - 0.62f * strength), until to page.copy(alpha = 0.94f), (until + 0.12f).coerceAtMost(1f) to page))
            }, contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        }
    }
}

/** A book standing up: its cover, with light along the spine. Without a cover it says what it is. */
@Composable
fun BookCover(info: BookInfo, /** An address or a SiteCover. */ cover: Any?, modifier: Modifier = Modifier, shape: Shape = BookShape, lift: Dp = 0.dp, spine: Boolean = true) = Box(
    modifier.aspectRatio(BOOK_RATIO).then(if (lift > 0.dp) Modifier.shadow(lift, shape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier).clip(shape).background(blank(info.title)),
) {
    var there by remember(cover) { mutableStateOf(false) }
    if (!there) Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Text(info.title, style = MaterialTheme.typography.titleSmall.copy(fontFamily = BookFont, lineHeight = 17.sp), color = Color.White, maxLines = 5, overflow = TextOverflow.Ellipsis)
        info.author?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
    if (cover != null) AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { there = true })
    if (spine) Box(Modifier.fillMaxSize().drawWithContent {
        val w = minOf(size.width * 0.055f, 12.dp.toPx())
        drawRect(Brush.horizontalGradient(0f to Color.White.copy(alpha = 0.18f), 0.35f to Color.Black.copy(alpha = 0.22f), 0.6f to Color.White.copy(alpha = 0.12f), 1f to Color.Transparent, endX = w), size = Size(w, size.height))
    })
}

private val blanks = listOf(0xFF2B4A6B, 0xFF6B3B2B, 0xFF3B5B45, 0xFF5B3B66, 0xFF6B5A2B, 0xFF2B5B5E).map(::Color)
private fun blank(title: String) = blanks[title.sumOf { it.code } % blanks.size]

/** What a card or chip on a coloured page is filled with. */
val veil: Color @Composable get() = if (LocalDarkTheme.current) Color(0xFF9A9AA6).copy(alpha = 0.2f) else Color.White.copy(alpha = 0.66f)

/** Live blur is only quick enough on Android 16 and later. */
private val canBlur get() = android.os.Build.VERSION.SDK_INT >= 36

val barGlass: Color @Composable get() = if (LocalPureBlack.current) Color(0xFF141417) else if (LocalDarkTheme.current) Color(0xFF1B1B1F) else Color(0xFFFAFAFC)

@Composable
fun Modifier.frosted(haze: HazeState?, shape: Shape, tint: Color = barGlass): Modifier {
    if (LocalLiquidGlass.current) return pane(shape)
    val base = clip(shape)
    return (if (haze != null && canBlur && !LocalPowerSave.current) base.hazeBlur(HazeInput.Sources(haze), HazeMaterials.thick(tint)) else base.background(tint.copy(alpha = 0.97f))).border(1.dp, ink.copy(alpha = 0.16f), shape)
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(30.dp), content: @Composable ColumnScope.() -> Unit) =
    if (LocalLiquidGlass.current) Column(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), content = content)
    else Column(modifier.fillMaxWidth().clip(shape).background(if (LocalDarkTheme.current) Color.White.copy(alpha = 0.085f) else Color.White.copy(alpha = 0.7f)).border(1.dp, ink.copy(alpha = 0.1f), shape), content = content)

@Composable
fun CardLine(inset: Dp = 18.dp) = HorizontalDivider(Modifier.padding(horizontal = inset), color = ink.copy(alpha = 0.09f))

/** Keeps what scrolls away under the status bar and the buttons there out of their way. */
@Composable
fun TopVeil(shown: Boolean) {
    // The top of a glass page has its own.
    if (LocalLiquidGlass.current) return
    val page = MaterialTheme.colorScheme.background; val seen by animateFloatAsState(if (shown) 1f else 0f, label = "veil")
    Box(Modifier.fillMaxWidth().height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 92.dp).graphicsLayer { alpha = seen }.background(Brush.verticalGradient(0f to page, 0.72f to page.copy(alpha = 0.92f), 1f to Color.Transparent)))
}

val ButtonHeight = 52.dp

/** The one bright button on a page, or a quieter one beside it. */
@Composable
fun PillButton(text: String, icon: ImageVector?, modifier: Modifier = Modifier, bright: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val on = if (bright) paper else ink
    Row(
        modifier.height(ButtonHeight).then(if (!bright && LocalLiquidGlass.current) Modifier.clearGlass().clip(CircleShape) else Modifier.clip(CircleShape).background(if (bright) ink.copy(alpha = if (enabled) 1f else 0.4f) else veil)).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) { if (icon != null) { Icon(icon, null, Modifier.size(22.dp), tint = on); Spacer(Modifier.width(9.dp)) }; Text(text, style = MaterialTheme.typography.titleMedium, color = on, maxLines = 1) }
}

@Composable
fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, fill: Color = veil, tint: Color = ink, onClick: () -> Unit) = Box(
    modifier.size(size).then(if (LocalLiquidGlass.current && fill != Color.Transparent && fill != ink) Modifier.clearGlass().clip(CircleShape) else Modifier.clip(CircleShape).background(fill)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center,
) { Icon(icon, null, Modifier.size(size * 0.48f), tint = tint) }

/** Pills to choose one of a few things. The chosen one is bright. */
@Composable
fun <T> Pills(all: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, inset: Dp = 24.dp, onChoose: (T) -> Unit) = Row(
    modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(9.dp),
) {
    all.forEach { (it, label) ->
        val on = it == chosen; val fill by animateColorAsState(if (on) ink else veil, label = "fill")
        Box(Modifier.height(42.dp).clip(CircleShape).background(fill).selectable(on, role = Role.Tab) { onChoose(it) }.padding(horizontal = 17.dp), contentAlignment = Alignment.Center) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) paper else ink, maxLines = 1) }
    }
}

/** A row with something in front, two lines, and something at the end. */
@Composable
fun Line(title: String, about: String?, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, start: (@Composable () -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) = Row(
    modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 68.dp).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (start != null) { start(); Spacer(Modifier.width(15.dp)) }
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (about != null) Text(about, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    end()
}

/** A switch in the app's own black and white. */
@Composable
fun Toggle(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    if (LocalLiquidGlass.current) return Box(Modifier.size(62.dp, 48.dp).toggleable(on, role = Role.Switch, onValueChange = onChange).semantics { contentDescription = label }, contentAlignment = Alignment.Center) { GlassSwitch(on) }
    val at by animateDpAsState(if (on) 23.dp else 3.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "at"); val fill by animateColorAsState(if (on) ink else veil, label = "fill")
    Box(Modifier.size(50.dp, 48.dp).toggleable(on, role = Role.Switch, onValueChange = onChange).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(50.dp, 30.dp).clip(CircleShape).background(fill)) { Box(Modifier.offset(at, 3.dp).size(24.dp).background(if (on) paper else ink.copy(alpha = 0.7f), CircleShape)) }
    }
}

/** From the clock to a page's title, which glass buttons stand beside. */
@Composable internal fun pageTop() = if (LocalLiquidGlass.current) 10.dp else 18.dp

@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier, end: (@Composable RowScope.() -> Unit)? = null) {
    val top = LocalGlassTop.current
    // There, the buttons stay at the top of the page, and a small title joins them once this one is gone.
    if (top != null && end != null) SideEffect { top.action = { Row { end() } } }
    Row(modifier.fillMaxWidth().heightIn(min = if (top != null) 48.dp else 0.dp).padding(start = 24.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).largeTitle(text), style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp), color = ink); if (top == null) end?.invoke(this) else if (end != null) Spacer(Modifier.width(48.dp))
    }
}

/** What stays at the top of a page further in: the way back, and maybe a menu. [veil] when something slides below it. */
@Composable
fun TopButtons(veil: Boolean, onBack: () -> Unit, /** On the page's own colours. */ dim: Boolean = false, onMore: (() -> Unit)? = null) {
    val top = LocalGlassTop.current; val more: (@Composable () -> Unit)? = onMore?.let { { RoundButton(Icons.Rounded.MoreHoriz, "More", onClick = it) } }
    if (top != null) return top.Holds(onBack, more)
    TopVeil(veil); val fill = if (dim) Color.Black.copy(alpha = if (LocalDarkTheme.current) 0.35f else 0.12f) else veil()
    Row(Modifier.statusBarsPadding().padding(18.dp, 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { RoundButton(BackIcon, "Back", fill = fill, onClick = onBack); if (onMore != null) RoundButton(Icons.Rounded.MoreHoriz, "More", fill = fill, onClick = onMore) }
}
@Composable private fun veil() = veil
@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp), color = ink)
@Composable
fun SmallHeading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(horizontal = 28.dp), style = MaterialTheme.typography.titleSmall, color = quiet)

/** A thin line of which the first [part] is bright. */
@Composable
fun ProgressLine(part: Float, modifier: Modifier = Modifier, thick: Dp = 4.dp, on: Color = ink, off: Color = ink.copy(alpha = 0.25f)) = Spacer(modifier.height(thick).drawWithContent {
    val r = size.height; drawRoundRect(off, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r)); drawRoundRect(on, Offset.Zero, Size((size.width * part.coerceIn(0f, 1f)).coerceAtLeast(if (part > 0f) r else 0f), r), androidx.compose.ui.geometry.CornerRadius(r))
})

/** Nothing here yet, and what to do about it. */
@Composable
fun Nothing(title: String, about: String, modifier: Modifier = Modifier, actions: @Composable ColumnScope.() -> Unit = {}) = Column(modifier.fillMaxWidth().padding(horizontal = 36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.titleLarge, color = ink, textAlign = TextAlign.Center); Text(about, style = MaterialTheme.typography.bodyLarge, color = quiet, textAlign = TextAlign.Center); Spacer(Modifier.height(6.dp)); actions()
}

/** "42 min", or "3 h 02 min". */
fun spoken(ms: Long): String { val m = (ms + 30_000) / 60_000; return if (m < 60) "${maxOf(m, 1)} min" else "${m / 60} h %02d min".format(m % 60) }
/** "10:04", or "1:02:10". */
fun clock(ms: Long): String { val s = ms.coerceAtLeast(0) / 1000; return if (s < 3600) "%d:%02d".format(s / 60, s % 60) else "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) }
fun size(bytes: Long): String = if (bytes < 1_000_000) "${maxOf(bytes / 1000, 1)} KB" else if (bytes < 10_000_000) "%.1f MB".format(bytes / 1e6) else if (bytes < 1_000_000_000) "${bytes / 1_000_000} MB" else "%.1f GB".format(bytes / 1e9)
fun percent(part: Float) = "${(part * 100).toInt()}%"
/** "Chapter 3" for a chapter that's only called "3". */
fun chapterName(title: String) = if (title.trim().trimEnd('.').let { it.isNotEmpty() && it.length <= 6 && it.all { c -> c.isDigit() || c in "IVXL" } }) "Chapter ${title.trim().trimEnd('.')}" else title
