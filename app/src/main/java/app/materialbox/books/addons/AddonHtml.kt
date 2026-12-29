package app.materialbox.books.addons

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/** The pages an addon has read. The addon only ever holds their numbers; the pages themselves stay out here. */
internal class AddonHtml {
    private val nodes = ArrayList<Element>()

    private fun keep(e: Element): Int { require(nodes.size < MOST) { "This page is too large" }; nodes.add(e); return nodes.lastIndex }

    fun html(text: String): Int = keep(Jsoup.parse(text))
    fun xml(text: String): Int = keep(Jsoup.parse(text, "", Parser.xmlParser()))

    /** The numbers of everything that fits [selector], or only the first. A selector that makes no sense finds nothing. */
    fun find(node: Int, selector: String, first: Boolean): List<Int> = runCatching {
        // Addons write selectors for a browser, where a page's own prefix goes with a backslash: dc\:title.
        val query = selector.replace(Regex("""(\w)\\:(\w)"""), "$1|$2")
        if (first) listOfNotNull(nodes[node].selectFirst(query)) else nodes[node].select(query).filter { it !== nodes[node] }
    }.getOrDefault(emptyList()).map(::keep)

    fun attr(node: Int, name: String): String? = nodes[node].takeIf { it.hasAttr(name) }?.attr(name)
    fun text(node: Int): String = nodes[node].wholeText()
    fun inside(node: Int): String = nodes[node].html()
    fun tag(node: Int): String = nodes[node].tagName()
    fun children(node: Int): List<Int> = nodes[node].children().map(::keep)
    fun parent(node: Int): Int? = nodes[node].parent()?.let(::keep)

    private companion object { const val MOST = 200_000 }
}
