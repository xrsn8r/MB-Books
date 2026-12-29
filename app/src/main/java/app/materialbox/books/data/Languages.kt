package app.materialbox.books.data

import app.materialbox.books.addons.Copy
import app.materialbox.books.details.plain
import kotlinx.serialization.Serializable

/** [marks] are how releases write it, in brackets; [words] are only used in that language. */
enum class Language(val title: String, private val marks: String, private val words: String = "") {
    ENGLISH("English", "en eng english"), SPANISH("Spanish", "es esp spa spanish espanol castellano", "audiolibro"), FRENCH("French", "fr fra fre french francais", "livre audio"),
    GERMAN("German", "de deu ger german deutsch", "horbuch"), ITALIAN("Italian", "it ita italian italiano", "audiolibro"), PORTUGUESE("Portuguese", "pt por portuguese portugues", "audiolivro"),
    DUTCH("Dutch", "nl nld dut dutch nederlands", "luisterboek"), POLISH("Polish", "pl pol polish polski"), RUSSIAN("Russian", "ru rus russian", "аудиокнига"), UKRAINIAN("Ukrainian", "uk ukr ukrainian", "аудіокнига"),
    SWEDISH("Swedish", "sv swe swedish svenska", "ljudbok"), NORWEGIAN("Norwegian", "no nor norwegian norsk", "lydbok"), DANISH("Danish", "da dan danish dansk", "lydbog"), FINNISH("Finnish", "fi fin finnish suomi", "aanikirja"),
    CZECH("Czech", "cs cze ces czech cesky", "audiokniha"), HUNGARIAN("Hungarian", "hu hun hungarian magyar", "hangoskonyv"), ROMANIAN("Romanian", "ro ron rum romanian romana"), GREEK("Greek", "el gre ell greek"),
    TURKISH("Turkish", "tr tur turkish turkce"), ARABIC("Arabic", "ar ara arabic"), HEBREW("Hebrew", "he heb hebrew"), HINDI("Hindi", "hi hin hindi"), CHINESE("Chinese", "zh chi zho chinese"), JAPANESE("Japanese", "ja jpn jap japanese"), KOREAN("Korean", "ko kor korean");

    companion object {
        private val byMark = entries.flatMap { l -> l.marks.split(' ').map { it to l } }.toMap()
        private val byWord = entries.filter { it.words.isNotEmpty() }.groupBy { it.words }
        private val brackets = Regex("""[(\[{]([^)\]}]*)[)\]}]""")
        private val stated = Regex("""\blanguages?\s*:\s*([^\n.;|]{2,60})""", RegexOption.IGNORE_CASE)

        /** "English", "eng", "en-GB" or "German, French". Empty for what isn't known, such as "Multilingual". */
        fun named(text: String?): Set<Language> = text?.split(',', '/', ';', '&', '+')?.mapNotNull { part -> plain(part).let { p -> byMark[p] ?: byMark[p.substringBefore(' ')].takeIf { p.substringBefore(' ').length > 3 || p.substringAfter(' ').length <= 3 } } }?.toSet().orEmpty()

        /**
         * What a copy is in, or nothing when it can't be told. What the addon says comes first, then how the title is marked,
         * then the letters it's written in, then what the whole addon is in. A language's name in the title itself doesn't
         * count: The English Patient can be in any.
         */
        fun of(said: String?, title: String, about: String?, addon: String?): Set<Language> {
            named(said).ifEmpty { named(about?.let { stated.find(it) }?.groupValues?.get(1)) }.ifEmpty { null }?.let { return it }
            brackets.findAll(title).flatMap { marked(it.groupValues[1]) }.toSet().ifEmpty { null }?.let { return it }
            val words = " ${plain(title)} "; byWord.entries.firstOrNull { " ${it.key} " in words }?.let { return it.value.toSet() }
            letters(title)?.let { return setOf(it) }
            return named(addon)
        }

        /** Names count anywhere between brackets. Codes have to be in capitals, and the shortest alone: "HE-AAC" and "(It ends)" are no languages. */
        private fun marked(inside: String): List<Language> = inside.split(',', '/', ';', '|', '&', '+').flatMap { part ->
            val bits = part.trim().split(' ', '-', '_', '.')
            bits.mapNotNull { b -> byMark[plain(b)]?.takeIf { b.length > 3 || b == b.uppercase() && (b.length == 3 || bits.size == 1) } }
        }

        private fun letters(title: String): Language? {
            var han = false
            for (c in title) when (Character.UnicodeScript.of(c.code)) {
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> return JAPANESE; Character.UnicodeScript.HANGUL -> return KOREAN
                Character.UnicodeScript.CYRILLIC -> return if (title.any { it in "іїєґІЇЄҐ" }) UKRAINIAN else RUSSIAN
                Character.UnicodeScript.GREEK -> return GREEK; Character.UnicodeScript.ARABIC -> return ARABIC; Character.UnicodeScript.HEBREW -> return HEBREW; Character.UnicodeScript.DEVANAGARI -> return HINDI
                Character.UnicodeScript.HAN -> han = true; else -> {}
            }
            return if (han) CHINESE else null
        }
    }
}

/** Which copies you get to see. */
@Serializable
data class Languages(
    val hidden: Set<Language> = emptySet(), /** Audiobooks are only shown in these, unless it's empty. They count for more than [hidden]. */ val audioOnly: Set<Language> = emptySet(),
    /** Whether audiobooks that don't say what they're in go too, while [audioOnly] is on. */ val strict: Boolean = false,
) {
    /** A copy in several languages stays as long as one of them is fine. */
    fun shows(c: Copy): Boolean = if (c.audio && audioOnly.isNotEmpty()) (if (c.languages.isEmpty()) !strict else c.languages.any { it in audioOnly }) else c.languages.isEmpty() || c.languages.any { it !in hidden }

    fun summary() = listOfNotNull(
        when (hidden.size) { 0 -> null; in 1..2 -> hidden.joinToString(" and ") { it.title } + " hidden"; else -> "${hidden.size} hidden" },
        if (audioOnly.isEmpty()) null else "audiobooks only in " + if (audioOnly.size <= 2) audioOnly.joinToString(" and ") { it.title } else "${audioOnly.size} languages",
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }.ifEmpty { "Copies in every language are shown" }
}
