package app.materialbox.books.data

import app.materialbox.books.details.Source
import kotlinx.serialization.Serializable

@Serializable enum class ThemeMode(val title: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

/** What a page of a book looks like. COVER takes the colours of the book. */
@Serializable enum class Paper(val title: String) { COVER("Cover"), LIGHT("Paper"), GREY("Grey"), BLACK("Black") }
@Serializable enum class ReadingFont(val title: String) { SERIF("Literata"), ROUND("MB Round") }

@Serializable
data class Reading(val paper: Paper = Paper.BLACK, val size: Int = 19, val font: ReadingFont = ReadingFont.SERIF, val spacing: Float = 1.6f, /** Scroll down instead of turning pages. */ val scroll: Boolean = false)

@Serializable
data class Prefs(
    val theme: ThemeMode = ThemeMode.DARK, val pureBlack: Boolean = true, val googleKey: String? = null, val sources: List<Source> = Source.entries,
    val torBox: String? = null, val wifiOnly: Boolean = true, val reading: Reading = Reading(), val speed: Float = 1f,
)
