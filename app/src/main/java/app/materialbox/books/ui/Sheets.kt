package app.materialbox.books.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.common.windowGlass
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.Language
import app.materialbox.books.data.Languages
import app.materialbox.books.data.Paper
import app.materialbox.books.data.Reading
import app.materialbox.books.data.ReadingFont
import app.materialbox.books.player.Sleep
import app.materialbox.common.GlassSheetFrame
import app.materialbox.common.LocalPowerSave
import kotlinx.coroutines.launch

/** A sheet of the same glass as the bottom bar. [content] gets what closes it nicely. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSheet(onClose: () -> Unit, full: Boolean = false, /** It ends in a list, which runs on to the bottom edge and has [sheetEnd] below it. */ list: Boolean = false, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = full); val scope = rememberCoroutineScope(); val glass = LocalLiquidGlass.current
    GlassSheetFrame(onClose, sheetState = state, tint = if (glass) Color.Transparent else barGlass, instead = { if (glass) Modifier.windowGlass(it, inside = true) else Modifier.background(barGlass) }, under = list, blurs = !glass && android.os.Build.VERSION.SDK_INT >= 36 && !LocalPowerSave.current) {
        content { scope.launch { state.hide() }.invokeOnCompletion { onClose() } }
    }
}

/** Room below a list in a sheet. */
@Composable
fun sheetEnd(more: Dp = 0.dp, top: Dp = 0.dp) = PaddingValues(top = top, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + more)

@Composable
fun SheetTitle(text: String) = Text(text, Modifier.padding(horizontal = 24.dp).padding(top = 4.dp, bottom = 14.dp), style = MaterialTheme.typography.headlineSmall, color = ink)

/** One of a few things to choose, in a sheet. */
@Composable
fun Choice(text: String, about: String?, on: Boolean, onClick: () -> Unit) = Line(text, about, Modifier.padding(horizontal = 6.dp), onClick) { if (on) Icon(Icons.Rounded.Check, "Chosen", tint = MaterialTheme.colorScheme.primary) }

/** How pages of books look. Used while reading, and in Settings. */
/** How you get to the next page of a book. */
enum class Turn(val title: String) { FLIP("Flip"), SLIDE("Slide"), SCROLL("Scroll") }
val Reading.turn get() = if (scroll) Turn.SCROLL else if (flip && canFlip) Turn.FLIP else Turn.SLIDE

@Composable
fun PageSettings(r: Reading, onChange: ((Reading) -> Reading) -> Unit) = Column(Modifier.padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Pills(Paper.entries.map { it to it.title }, r.paper) { p -> onChange { it.copy(paper = p) } }
    Pills(ReadingFont.entries.map { it to it.title }, r.font) { f -> onChange { it.copy(font = f) } }
    Pills(Turn.entries.filter { it != Turn.FLIP || canFlip }.map { it to it.title }, r.turn) { t -> onChange { it.copy(scroll = t == Turn.SCROLL, flip = if (t == Turn.SCROLL) it.flip else t == Turn.FLIP) } }
    Stepper("Text size", "${r.size}", { onChange { it.copy(size = (it.size - 1).coerceAtLeast(13)) } }, { onChange { it.copy(size = (it.size + 1).coerceAtMost(34)) } })
    Stepper("Line spacing", "%.1f".format(r.spacing), { onChange { it.copy(spacing = ((it.spacing * 10 - 1).coerceAtLeast(12f)).toInt() / 10f) } }, { onChange { it.copy(spacing = ((it.spacing * 10 + 1.01f).coerceAtMost(22f)).toInt() / 10f) } })
}

@Composable
private fun Stepper(label: String, value: String, less: () -> Unit, more: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = ink)
    RoundButton(Minus, "$label: less", onClick = less); Text(value, Modifier.padding(horizontal = 6.dp).size(44.dp, 24.dp), style = MaterialTheme.typography.titleMedium, color = ink, textAlign = TextAlign.Center); RoundButton(Plus, "$label: more", onClick = more)
}

@Composable
fun ChaptersSheet(titles: List<Pair<String, String?>>, at: Int, onClose: () -> Unit, onOpen: (Int) -> Unit) = GlassSheet(onClose, list = true) { close ->
    SheetTitle("Chapters")
    LazyColumn(state = rememberLazyListState((at - 2).coerceAtLeast(0)), contentPadding = sheetEnd()) {
        itemsIndexed(titles) { i, (title, about) -> Choice(chapterName(title), about, i == at) { onOpen(i); close() } }
    }
}

@Composable
fun SleepSheet(now: Sleep?, chapterEnd: Long?, onClose: () -> Unit, onSet: (Sleep?) -> Unit) = GlassSheet(onClose) { close ->
    SheetTitle("Sleep timer")
    LazyColumn {
        item { Choice("Off", null, now == null) { onSet(null); close() } }
        if (chapterEnd != null) item { Choice("At the end of this chapter", null, now is Sleep.ChapterEnd) { onSet(Sleep.ChapterEnd(chapterEnd)); close() } }
        listOf(10, 15, 30, 45, 60, 90).forEach { m -> item { Choice("In $m minutes", null, false) { onSet(Sleep.At(System.currentTimeMillis() + m * 60_000L)); close() } } }
    }
}

@Composable
fun SpeedSheet(now: Float, onClose: () -> Unit, onSet: (Float) -> Unit) = GlassSheet(onClose) {
    SheetTitle("Speed")
    Stepper("Reading speed", speedText(now), { onSet(((now * 20).toInt() - 1).coerceAtLeast(10) / 20f) }, { onSet(((now * 20 + 0.01f).toInt() + 1).coerceAtMost(70) / 20f) })
    Spacer(Modifier.height(14.dp))
    Pills(listOf(0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f).map { it to speedText(it) }, now) { onSet(it) }
    Text("Remembered for this book.", Modifier.padding(24.dp, 16.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
}

fun speedText(s: Float) = "%.2f".format(java.util.Locale.US, s).trimEnd('0').trimEnd('.') + "×"

/** Which languages copies of books may be in. */
@Composable
fun LanguagesSheet(l: Languages, onClose: () -> Unit, onChange: ((Languages) -> Languages) -> Unit) = GlassSheet(onClose, full = true, list = true) {
    SheetTitle("Languages")
    Column(Modifier.verticalScroll(rememberScrollState()).padding(sheetEnd(24.dp))) {
        SmallHeading("Only these, for audiobooks", Modifier.padding(bottom = 4.dp))
        Text(if (l.audioOnly.isEmpty()) "Choose one or more. Now they can be in any." else "Audiobooks in other languages stay hidden.", Modifier.padding(horizontal = 28.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
        Tongues(l.audioOnly, "Only audiobooks in") { t -> onChange { it.copy(audioOnly = it.audioOnly.flip(t)) } }
        if (l.audioOnly.isNotEmpty()) Line("Also hide those that don't say", "Many audiobooks don't mention their language", Modifier.padding(horizontal = 6.dp)) { Toggle(l.strict, "Also hide those that don't say") { on -> onChange { it.copy(strict = on) } } }
        SmallHeading("Hide these", Modifier.padding(top = 22.dp, bottom = 4.dp))
        Text(if (l.audioOnly.isEmpty()) "For books and audiobooks." else "For books. What you chose above decides for audiobooks.", Modifier.padding(horizontal = 28.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
        Tongues(l.hidden, "Hide") { t -> onChange { it.copy(hidden = it.hidden.flip(t)) } }
    }
}
private fun Set<Language>.flip(l: Language) = if (l in this) this - l else this + l

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tongues(chosen: Set<Language>, what: String, onFlip: (Language) -> Unit) = FlowRow(Modifier.padding(24.dp, 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
    Language.entries.sortedBy { it.title }.forEach { t ->
        val on = t in chosen
        Box(Modifier.height(42.dp).clip(CircleShape).background(if (on) ink else veil).toggleable(on, role = Role.Checkbox) { onFlip(t) }.semantics { contentDescription = "$what ${t.title}" }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text(t.title, style = MaterialTheme.typography.labelLarge, color = if (on) paper else ink) }
    }
}
