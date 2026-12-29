package app.materialbox.books.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.books.AppContainer
import app.materialbox.books.R
import app.materialbox.books.data.ThemeMode
import app.materialbox.common.AppShapes
import app.materialbox.common.LocalPowerSave
import app.materialbox.common.pureBlack
import app.materialbox.common.rememberPowerSave
import app.materialbox.common.standardDark

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }
val LocalDarkTheme = staticCompositionLocalOf { true }
val LocalPureBlack = staticCompositionLocalOf { false }

/** Our own font, for everything around the books. */
val AppFont = FontFamily(Font(R.font.mb_round_regular, FontWeight.Normal), Font(R.font.mb_round_medium, FontWeight.Medium), Font(R.font.mb_round_semibold, FontWeight.SemiBold), Font(R.font.mb_round_bold, FontWeight.Bold))

/** Made for long reading: Literata, under the SIL Open Font License. */
@OptIn(ExperimentalTextApi::class)
val BookFont = FontFamily(listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold).flatMap { w ->
    val at = FontVariation.Settings(FontVariation.weight(w.weight))
    listOf(Font(R.font.literata, w, variationSettings = at), Font(R.font.literata_italic, w, FontStyle.Italic, variationSettings = at))
})

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BooksTheme(mode: ThemeMode, pureBlack: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val black = dark && pureBlack
    val base: ColorScheme = LocalContext.current.let { if (dark) dynamicDarkColorScheme(it) else dynamicLightColorScheme(it) }
    CompositionLocalProvider(LocalDarkTheme provides dark, LocalPureBlack provides black, LocalPowerSave provides rememberPowerSave()) {
        MaterialExpressiveTheme(if (black) base.pureBlack() else if (dark) base.standardDark() else base, MotionScheme.expressive(), AppShapes, AppTypography, content)
    }
}

/** MB Round, bold for titles. Small text has digits of one width, so times don't jump. */
private val AppTypography = Typography().let { b ->
    fun TextStyle.round(weight: FontWeight? = null, even: Boolean = false) = copy(fontFamily = AppFont, fontWeight = weight ?: fontWeight, letterSpacing = 0.sp, fontFeatureSettings = if (even) "tnum" else null)
    b.copy(
        b.displayLarge.round(FontWeight.Bold), b.displayMedium.round(FontWeight.Bold), b.displaySmall.round(FontWeight.Bold),
        b.headlineLarge.round(FontWeight.Bold), b.headlineMedium.round(FontWeight.Bold), b.headlineSmall.round(FontWeight.Bold),
        b.titleLarge.round(FontWeight.Bold), b.titleMedium.round(FontWeight.SemiBold), b.titleSmall.round(FontWeight.SemiBold),
        b.bodyLarge.round(), b.bodyMedium.round(even = true), b.bodySmall.round(even = true),
        b.labelLarge.round(FontWeight.SemiBold, true), b.labelMedium.round(even = true), b.labelSmall.round(even = true),
    )
}

/** White on dark pages and nearly black on light ones: text, and the one bright button. */
val ink: Color @Composable get() = if (LocalDarkTheme.current) Color.White else Color(0xFF19191C)
/** What's written on [ink]. */
val paper: Color @Composable get() = if (LocalDarkTheme.current) Color(0xFF111114) else Color.White
val quiet: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsLive() = collectAsStateWithLifecycle()
