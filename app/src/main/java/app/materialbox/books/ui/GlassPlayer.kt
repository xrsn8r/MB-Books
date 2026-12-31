package app.materialbox.books.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.AudioChapter
import app.materialbox.books.data.Book
import app.materialbox.books.player.Heard
import app.materialbox.common.CapsuleBar
import app.materialbox.common.DriftingCover
import app.materialbox.common.PhoneVolume
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

private val Soft = Color.White.copy(alpha = 0.66f)

/** Where an audiobook is. [shown] is under the finger while that's on the line. */
internal class Spot(val at: Long, val shown: Long, val chapter: AudioChapter?, val from: Long, val to: Long, /** Left of the whole book. */ val left: Long) {
    val part get() = (shown - from) / (to - from).coerceAtLeast(1).toFloat()
}

/** What the buttons of the player do. */
internal class PlayerDoes(val close: () -> Unit, val toggle: () -> Unit, val skip: (Long) -> Unit, val before: () -> Unit, val after: () -> Unit, val hold: (Float) -> Unit, val letGo: () -> Unit, val ask: (String) -> Unit, /** Null without a book to read. */ val read: (() -> Unit)?)

/** The player of the Liquid glass style, after the one of Apple Music: no glass at all, only the cover, its colours and white signs. */
@Composable
internal fun GlassPlayer(book: Book, now: Heard, spot: Spot, sleeping: Boolean, seen: Boolean, does: PlayerDoes, modifier: Modifier, /** Takes the place of the last row. */ next: (@Composable () -> Unit)?) {
    DriftingCover(rememberLook(book.info.square ?: book.cover)?.soft, now.playing && seen, modifier)
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), Alignment.TopCenter) {
        val wide = maxHeight < 520.dp && maxWidth > maxHeight; val low = maxHeight < 640.dp; val volume = LocalAppContainer.current.volume
        @Composable fun low() = Column(Modifier.fillMaxWidth()) {
            Words(book, now, spot, does)
            Line(spot, now.speed, does)
            Spacer(Modifier.height(if (wide || low) 2.dp else 12.dp)); Buttons(now, does, if (wide || low) 68.dp else 84.dp)
            if (volume != null && !wide && !low) { Spacer(Modifier.height(16.dp)); Volume(volume) }
            Spacer(Modifier.height(if (wide || low) 2.dp else 12.dp))
            if (next != null) next() else Last(now.speed, sleeping, does)
        }
        if (wide) Row(Modifier.widthIn(max = 1000.dp).fillMaxSize().padding(horizontal = 28.dp, vertical = 14.dp), Arrangement.spacedBy(34.dp), Alignment.CenterVertically) {
            Cover(book, now.playing, Modifier.fillMaxHeight())
            Column(Modifier.weight(1f)) { Handle(Modifier.align(Alignment.CenterHorizontally), does.close); low() }
        } else Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(start = 28.dp, end = 28.dp, bottom = 10.dp)) {
            Handle(Modifier.align(Alignment.CenterHorizontally), does.close)
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 14.dp, bottom = 26.dp), Alignment.Center) { Cover(book, now.playing, Modifier) }
            low()
        }
    }
}

/** Pulls or taps the page away. */
@Composable
private fun Handle(modifier: Modifier, onClose: () -> Unit) = Box(modifier.size(120.dp, 34.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Close" }, Alignment.Center) { Box(Modifier.size(38.dp, 5.dp).background(Color.White.copy(alpha = 0.55f), CircleShape)) }

/** It rests a little smaller while nothing plays. Audiobooks mostly come with a square cover, otherwise it's the book's own. */
@Composable
private fun Cover(book: Book, playing: Boolean, modifier: Modifier) {
    val big by animateFloatAsState(if (playing) 1f else 0.8f, spring(0.8f, Spring.StiffnessLow), label = "cover"); val shape = RoundedCornerShape(12.dp); val square = book.info.square
    val look = modifier.graphicsLayer { scaleX = big; scaleY = big }.aspectRatio(if (square != null) 1f else BOOK_RATIO).dropShadow(shape, Shadow(radius = 30.dp, color = Color.Black, alpha = 0.42f, offset = DpOffset(0.dp, 12.dp)))
    if (square == null) BookCover(book.info, book.cover, look, shape, spine = false)
    else AsyncImage(square, null, look.clip(shape).background(Color.White.copy(alpha = 0.08f)), contentScale = ContentScale.Crop)
}

@Composable
private fun Words(book: Book, now: Heard, spot: Spot, does: PlayerDoes) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(spot.chapter?.let { chapterName(it.title) } ?: book.info.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(now.problem ?: listOfNotNull(book.info.title, book.info.author).joinToString(" · "), Modifier.padding(top = 1.dp), style = MaterialTheme.typography.bodyLarge, color = if (now.problem != null) MaterialTheme.colorScheme.error else Soft, maxLines = if (now.problem != null) 2 else 1, overflow = TextOverflow.Ellipsis)
    }
    // Its sign ends where the line below it does.
    Spacer(Modifier.width(8.dp)); Sign(Icons.Rounded.MoreHoriz, "More for this audiobook", 26.dp, Modifier.size(48.dp).graphicsLayer { translationX = 11.dp.toPx() }) { does.ask("more") }
}

@Composable
private fun Line(spot: Spot, speed: Float, does: PlayerDoes) = Column(Modifier.padding(top = 10.dp)) {
    CapsuleBar(spot.part, "Place in the chapter", clock(spot.shown - spot.from), onDone = does.letGo, onChange = does.hold)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        val small = MaterialTheme.typography.bodySmall
        Text(clock(spot.shown - spot.from), style = small, color = Soft); Text("${spoken((spot.left / speed).toLong())} left in book", style = small, color = Soft); Text("−" + clock(spot.to - spot.shown), style = small, color = Soft)
    }
}

/** All five always fit: on a narrow phone they're a little smaller. */
@Composable
private fun Buttons(now: Heard, does: PlayerDoes, height: Dp) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val k = (maxWidth / 316.dp).coerceAtMost(1f)
    Row(Modifier.fillMaxWidth().height(height), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Sign(Icons.Rounded.SkipPrevious, "Previous chapter", 34.dp * k, Modifier.size(52.dp * k), Soft, does.before)
        Sign(Icons.Rounded.Replay30, "Back 30 seconds", 44.dp * k, Modifier.size(64.dp * k)) { does.skip(-30_000) }
        if (now.loading) Box(Modifier.size(84.dp * k).clip(CircleShape).clickable(role = Role.Button, onClick = does.toggle), Alignment.Center) { CircularProgressIndicator(Modifier.size(38.dp).semantics { contentDescription = "Loading" }, color = Color.White) }
        else Sign(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pause" else "Play", 72.dp * k, Modifier.size(84.dp * k), onClick = does.toggle)
        Sign(Icons.Rounded.Forward30, "Forward 30 seconds", 44.dp * k, Modifier.size(64.dp * k)) { does.skip(30_000) }
        Sign(Icons.Rounded.SkipNext, "Next chapter", 34.dp * k, Modifier.size(52.dp * k), Soft, does.after)
    }
}

@Composable
private fun Volume(volume: PhoneVolume) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    val level by volume.level.collectAsLive()
    Icon(Icons.AutoMirrored.Rounded.VolumeDown, null, Modifier.size(20.dp), tint = Soft)
    CapsuleBar(level, "Volume", "${(level * 100).roundToInt()} percent", Modifier.weight(1f).padding(horizontal = 12.dp)) { volume.set(it) }
    Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(20.dp), tint = Soft)
}

@Composable
private fun Last(speed: Float, sleeping: Boolean, does: PlayerDoes) = Row(Modifier.fillMaxWidth().height(56.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
    val soft = Color.White.copy(alpha = 0.8f)
    Box(Modifier.height(48.dp).clip(CircleShape).clickable(onClickLabel = "Speed", role = Role.Button) { does.ask("speed") }.padding(horizontal = 12.dp), Alignment.Center) { Text(speedText(speed), style = MaterialTheme.typography.titleMedium, color = soft) }
    if (sleeping) Sign(Icons.Rounded.Bedtime, "Sleep timer is on", 23.dp, Modifier.size(48.dp).padding(4.dp).background(Color.White.copy(alpha = 0.9f), CircleShape), Color(0xFF1C1C1F)) { does.ask("sleep") }
    else Sign(Icons.Rounded.Bedtime, "Sleep timer", 25.dp, Modifier.size(48.dp), soft) { does.ask("sleep") }
    Sign(ListIcon, "Chapters", 26.dp, Modifier.size(48.dp), soft) { does.ask("chapters") }
    if (does.read != null) Sign(ReadIcon, "Read here", 26.dp, Modifier.size(48.dp), soft, does.read)
}

@Composable
private fun Sign(icon: ImageVector, label: String, size: Dp, modifier: Modifier, tint: Color = Color.White, onClick: () -> Unit) = Box(modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick), Alignment.Center) { Icon(icon, label, Modifier.size(size), tint = tint) }
