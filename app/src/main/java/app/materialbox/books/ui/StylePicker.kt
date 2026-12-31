package app.materialbox.books.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.AppStyle

/** A small drawing of the app in each style to choose from. */
@Composable
internal fun StylePicker(chosen: AppStyle, modifier: Modifier = Modifier, onChoose: (AppStyle) -> Unit) = Row(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(12.dp)) {
    val ink = ink
    AppStyle.entries.forEach { s ->
        val on = s == chosen; val shape = RoundedCornerShape(26.dp)
        Column(Modifier.weight(1f).clip(shape).selectable(on, role = Role.RadioButton) { onChoose(s) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(0.95f).border(if (on) 3.dp else 1.dp, if (on) ink else ink.copy(alpha = 0.2f), shape).clip(shape)) { if (s == AppStyle.GLASS) glass() else material() }
            Text(s.title, Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.titleSmall, color = ink)
        }
    }
}

private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, color: Color, corner: Float = 0.5f) =
    drawRoundRect(color, Offset(x * size.width, y * size.height), Size(w * size.width, h * size.height), CornerRadius(corner * minOf(w * size.width, h * size.height)))

private fun DrawScope.material() {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF8A5A2E), Color(0xFF38240F), Color(0xFF14100B))))
    box(0.32f, 0.1f, 0.36f, 0.5f, Color(0xFFD79A55), 0.12f); box(0.08f, 0.66f, 0.46f, 0.06f, Color.White, 0.3f)
    box(0.1f, 0.81f, 0.8f, 0.13f, Color(0xFF4A331C)); box(0.13f, 0.83f, 0.16f, 0.09f, Color.White.copy(alpha = 0.3f))
}

private fun DrawScope.glass() {
    drawRect(Color.Black); drawRect(Brush.verticalGradient(0f to Color(0xFF4C6E9E), 0.4f to Color(0xFF3B2F5C), 0.72f to Color.Black, endY = size.height))
    box(0.32f, 0.1f, 0.36f, 0.5f, Color(0xFF9DBBE0), 0.06f); box(0.08f, 0.66f, 0.46f, 0.06f, Color.White, 0.3f)
    fun pane(x: Float, w: Float) {
        val y = 0.81f; val h = 0.13f; box(x, y, w, h, Color(0xFF1C1C1F).copy(alpha = 0.8f))
        drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(x * size.width, y * size.height), Size(w * size.width, h * size.height), CornerRadius(h * size.height / 2), Stroke(1.dp.toPx()))
    }
    pane(0.06f, 0.68f); pane(0.79f, 0.15f); box(0.085f, 0.832f, 0.17f, 0.086f, Color.White.copy(alpha = 0.22f))
}
