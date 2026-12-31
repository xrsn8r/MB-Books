package app.materialbox.books.data

import app.materialbox.books.details.Source
import app.materialbox.books.ai.AiModel
import kotlinx.serialization.Serializable

@Serializable enum class ThemeMode(val title: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

/** Liquid glass is always dark, with a player like the one of Apple Music. */
@Serializable enum class AppStyle(val title: String) { MATERIAL("Material"), GLASS("Liquid glass") }

/** The page the app opens on. */
@Serializable enum class StartPage(val title: String) { HOME("Home"), LIBRARY("Library"), MANGA("Manga"), NOVELS("Light novels") }

/** What a page of a book looks like. COVER takes the colours of the book. */
@Serializable enum class Paper(val title: String) { COVER("Cover"), LIGHT("Paper"), GREY("Grey"), BLACK("Black") }
@Serializable enum class ReadingFont(val title: String) { SERIF("Literata"), ROUND("MB Round") }

@Serializable
data class Reading(val paper: Paper = Paper.BLACK, val size: Int = 19, val font: ReadingFont = ReadingFont.SERIF, val spacing: Float = 1.6f, /** Scroll down instead of turning pages. */ val scroll: Boolean = false, /** Pages bend over like paper instead of sliding. For manga too. */ val flip: Boolean = true)

@Serializable
data class Prefs(
    val style: AppStyle = AppStyle.MATERIAL, val start: StartPage = StartPage.HOME,
    val theme: ThemeMode = ThemeMode.DARK, val pureBlack: Boolean = true, val googleKey: String? = null, val sources: List<Source> = Source.entries,
    val torBox: String? = null, val wifiOnly: Boolean = true, val reading: Reading = Reading(), val speed: Float = 1f,
    /** For recommendations: an OpenRouter key and a model there. */ val aiKey: String? = null, val aiModel: AiModel? = null, /** What you watch in MaterialBox and play in MB Music counts too. */ val aiFamily: Boolean = false, /** What you like, in your own words. */ val likes: String = "", val aiAuto: Boolean = true,
    val languages: Languages = Languages(),
    /** What Mihon extensions load goes through your own server. */ val throughServer: Boolean = false,
    /** The OpenRouter key and model are the same as in MaterialBox, once you sync. */ val shareKey: Boolean = true,
)
