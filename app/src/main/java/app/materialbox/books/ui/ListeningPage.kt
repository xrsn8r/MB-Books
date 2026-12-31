package app.materialbox.books.ui

import app.materialbox.common.LocalLiquidGlass
import androidx.compose.foundation.shape.RoundedCornerShape
import app.materialbox.books.data.ShelfKind
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.data.Book
import app.materialbox.books.data.SamePlace
import app.materialbox.books.player.Heard
import app.materialbox.books.player.Sleep
import app.materialbox.common.LocalPowerSave
import kotlin.math.PI
import kotlin.math.absoluteValue
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Moves the page you listen on up over the app, and down again under the finger. */
class PlayerSheet(private val scope: CoroutineScope) {
    val open = Animatable(0f)
    val shown get() = open.value > 0f || open.targetValue > 0f
    fun open() { scope.launch { open.animateTo(1f, tween(380)) } }
    fun close() { scope.launch { open.animateTo(0f, tween(300)) } }
    fun drag(by: Float) { scope.launch { open.snapTo((open.value + by).coerceIn(0f, 1f)) } }
    /** [speed] is upwards, in screens per second. */
    fun settle(speed: Float) { if (if (speed.absoluteValue > 0.6f) speed > 0 else open.value > 0.5f) open() else close() }
}

@Composable
fun Modifier.dragsSheet(sheet: PlayerSheet, height: Float) = draggable(rememberDraggableState { sheet.drag(-it / height) }, Orientation.Vertical, onDragStopped = { sheet.settle(-it / height) })

/** Where the audiobook is, twice a second while [live]. */
@Composable
fun rememberPlace(now: Heard, live: Boolean = true): Long {
    val listening = LocalAppContainer.current.listening; var at by remember { mutableLongStateOf(listening.positionMs) }
    LaunchedEffect(now, live) { at = listening.positionMs; while (live && now.playing) { delay(500); at = listening.positionMs } }
    return at
}

@Composable
fun ListeningPage(book: Book, sheet: PlayerSheet, height: Float) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val listening = app.listening
    val now by listening.now.collectAsLive(); val sleep by listening.sleep.collectAsLive(); val audio = book.audio ?: return
    val live = now.book == book.id; LaunchedEffect(live) { if (!live) listening.ready(book) }
    val place = rememberPlace(now, sheet.shown); val at = if (live) place else book.heardToMs; val c = audio.chapterAt(at); val chapter = audio.chapters.getOrNull(c); val from = chapter?.startMs ?: 0; val to = chapter?.endMs ?: audio.lengthMs; val length = (to - from).coerceAtLeast(1)
    var held by remember { mutableStateOf<Float?>(null) }; var asked by remember { mutableStateOf<String?>(null) }
    val shownAt = held?.let { from + (it * length).toLong() } ?: at.coerceIn(from, to)
    val accent = rememberLook(book.cover)?.accent(LocalDarkTheme.current) ?: MaterialTheme.colorScheme.primary
    val next = rememberNext(book)?.takeIf { !now.playing && at >= audio.lengthMs - 20_000 }
    val does = PlayerDoes(
        { sheet.close() }, { if (now.book == book.id) listening.toggle() else listening.play(book) }, { listening.skip(it) },
        { listening.seekTo(if (at - from > 5_000 || c == 0) from else audio.chapters[c - 1].startMs) }, { audio.chapters.getOrNull(c + 1)?.let { listening.seekTo(it.startMs) } },
        { held = it }, { held?.let { listening.seekTo(from + (it * length).toLong()) }; held = null }, { asked = it },
        book.text?.let { text -> { val to = SamePlace.inText(at, text, audio); listening.pause(); sheet.close(); go.read(book.id, to) } },
    )
    if (LocalLiquidGlass.current) GlassPlayer(book, now, Spot(at, shownAt, chapter, from, to, audio.lengthMs - shownAt), sleep != null, sheet.shown, does, Modifier.dragsSheet(sheet, height), next?.let { n -> { NextUp(n, true, Modifier.frosted(null, RoundedCornerShape(26.dp))) { sheet.close() } } })
    else {
        Backdrop(book.cover, Modifier.dragsSheet(sheet, height), until = 0.75f)
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
            val head: @Composable () -> Unit = {
                Row(Modifier.padding(14.dp, 6.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { RoundButton(Icons.Rounded.KeyboardArrowDown, "Close", fill = Color.Transparent, size = 52.dp) { sheet.close() }; RoundButton(Icons.Rounded.MoreHoriz, "More for this audiobook", fill = Color.Transparent, size = 52.dp) { asked = "more" } }
            }
            val words: @Composable () -> Unit = {
                Column(Modifier.padding(horizontal = 28.dp)) {
                    Text(chapter?.let { chapterName(it.title) } ?: book.info.title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 27.sp), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(now.problem ?: listOfNotNull(book.info.title, book.info.author).joinToString(" · "), style = MaterialTheme.typography.bodyLarge, color = if (now.problem != null) MaterialTheme.colorScheme.error else quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(16.dp))
                    WaveBar((shownAt - from) / length.toFloat(), clock(shownAt - from), now.playing && sheet.shown, { held = it }, does.letGo)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val small = MaterialTheme.typography.bodyMedium
                        Text(clock(shownAt - from), style = small, color = quiet); Text("${spoken(((audio.lengthMs - shownAt) / now.speed).toLong())} left in book", style = small, color = accent); Text("−" + clock(to - shownAt), style = small, color = quiet)
                    }
                }
            }
            val controls: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    val clear = Color.Transparent
                    RoundButton(Icons.Rounded.SkipPrevious, "Previous chapter", size = 62.dp, fill = clear, onClick = does.before)
                    RoundButton(Icons.Rounded.Replay30, "Back 30 seconds", size = 66.dp, fill = clear) { listening.skip(-30_000) }
                    Box(Modifier.size(86.dp).clip(CircleShape).background(ink).clickable(onClickLabel = if (now.playing) "Pause" else "Play") { does.toggle() }, contentAlignment = Alignment.Center) { if (now.loading) CircularProgressIndicator(Modifier.size(34.dp), color = paper) else Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pause" else "Play", Modifier.size(44.dp), tint = paper) }
                    RoundButton(Icons.Rounded.Forward30, "Forward 30 seconds", size = 66.dp, fill = clear) { listening.skip(30_000) }
                    RoundButton(Icons.Rounded.SkipNext, "Next chapter", size = 62.dp, fill = clear, onClick = does.after)
                }
            }
            val more: @Composable () -> Unit = {
                if (next != null) NextUp(next, true, Modifier.padding(horizontal = 22.dp).frosted(null, RoundedCornerShape(26.dp))) { sheet.close() } else Row(Modifier.padding(horizontal = 22.dp).fillMaxWidth().frosted(null, CircleShape).padding(8.dp, 7.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clip(CircleShape).clickable(onClickLabel = "Speed") { asked = "speed" }.padding(16.dp, 13.dp)) { Text(speedText(now.speed), style = MaterialTheme.typography.titleMedium, color = ink) }
                    RoundButton(Icons.Rounded.Bedtime, if (sleep == null) "Sleep timer" else "Sleep timer is on", fill = if (sleep != null) ink else Color.Transparent, tint = if (sleep != null) paper else ink) { asked = "sleep" }
                    RoundButton(ListIcon, "Chapters", fill = Color.Transparent) { asked = "chapters" }
                    if (does.read != null) Row(Modifier.clip(CircleShape).clickable(onClick = does.read).padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(ReadIcon, null, Modifier.size(22.dp), tint = ink); Spacer(Modifier.width(9.dp)); Text("Read here", style = MaterialTheme.typography.titleMedium, color = ink) }
                }
            }
            if (maxHeight < 520.dp && maxWidth > maxHeight) Column(Modifier.widthIn(max = 1000.dp).fillMaxSize().padding(bottom = 10.dp)) {
                head()
                Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    BookCover(book.info, book.cover, Modifier.fillMaxHeight(0.92f).aspectRatio(BOOK_RATIO), lift = 20.dp)
                    Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.SpaceEvenly) { words(); controls(); more() }
                }
            } else Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(bottom = 14.dp)) {
                val cover = minOf(this@BoxWithConstraints.maxWidth * 0.66f, (this@BoxWithConstraints.maxHeight - 430.dp).coerceAtLeast(90.dp) * BOOK_RATIO)
                head(); Spacer(Modifier.weight(0.4f))
                BookCover(book.info, book.cover, Modifier.align(Alignment.CenterHorizontally).width(cover), lift = 26.dp)
                Spacer(Modifier.weight(1f)); words(); Spacer(Modifier.weight(0.7f)); controls(); Spacer(Modifier.weight(0.8f)); more()
            }
        }
    }
    when (asked) {
        "more" -> GlassSheet({ asked = null }) { close ->
            SheetTitle(book.info.title); val row = Modifier.padding(horizontal = 6.dp)
            Line("About this book", null, row, { close(); sheet.close(); go.book(book.info) })
            Line("Start over", "From the first chapter", row, { listening.seekTo(0); close() })
            Line("Mark as finished", "Stops it and takes it out of the bar", row, { close(); sheet.close(); app.scope.launch { app.library.change(book.id) { it.copy(shelf = ShelfKind.FINISHED) }; listening.stop() } })
            Spacer(Modifier.height(16.dp))
        }
        "speed" -> SpeedSheet(now.speed, { asked = null }) { s -> listening.speed(s); app.scope.launch { app.library.change(book.id) { it.copy(speed = s) } } }
        "sleep" -> SleepSheet(sleep, chapter?.endMs, { asked = null }) { listening.sleep(it) }
        "chapters" -> ChaptersSheet(audio.chapters.map { it.title to spoken(it.endMs - it.startMs) }, c, { asked = null }) { listening.seekTo(audio.chapters[it].startMs) }
    }
}

/** The family's wave: it moves while something plays, and straightens under the finger so you can aim. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaveBar(value: Float, said: String, playing: Boolean, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val touch = remember { MutableInteractionSource() }; val held by touch.collectIsDraggedAsState(); val ink = ink
    val tall by animateDpAsState(if (held) 28.dp else 18.dp, label = "tall"); val rise by animateFloatAsState(if (playing && !held) 1f else 0f, tween(500), label = "wave")
    var phase by remember { mutableFloatStateOf(0f) }; val moving = playing && !held && !LocalPowerSave.current
    LaunchedEffect(moving) { var before = 0L; while (moving) { withInfiniteAnimationFrameNanos { t -> if (before != 0L) phase = (phase + (t - before) / 2.4e9f) % 1f; before = t }; delay(25) } }
    val path = remember { Path() }; val slider = remember { SliderState() }; slider.value = value.coerceIn(0f, 1f)
    Slider(slider, onChange, Modifier.height(36.dp).semantics { contentDescription = "Place in the chapter"; stateDescription = said }, onValueChangeFinished = onDone, interactionSource = touch, thumb = { Spacer(Modifier.height(36.dp)) }, track = { s ->
        Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            val line = 4.dp.toPx(); val gap = 5.dp.toPx(); val middle = size.height / 2; val x = line / 2 + s.value * (size.width - line); val end = x - line - gap
            if (end > line) {
                path.rewind(); var at = line / 2; val length = 34.dp.toPx(); path.moveTo(at, middle)
                while (at < end) { at = (at + 2.dp.toPx()).coerceAtMost(end); val calm = (minOf(at, end - at) / (length / 2)).coerceIn(0f, 1f); path.lineTo(at, middle + sin((at / length - phase) * 2 * PI.toFloat()) * 4.dp.toPx() * rise * calm) }
                drawPath(path, ink, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            val rest = x + line + gap; if (size.width - rest > line) drawLine(ink.copy(alpha = 0.28f), Offset(rest, middle), Offset(size.width - line / 2, middle), line, StrokeCap.Round)
            drawRoundRect(ink, Offset(x - line / 2, middle - tall.toPx() / 2), Size(line, tall.toPx()), CornerRadius(line / 2))
        }
    })
}
