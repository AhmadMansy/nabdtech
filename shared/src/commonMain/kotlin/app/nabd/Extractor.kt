package app.nabd

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element

/** Pulls the readable article out of a web page, reader-mode style. */
object Extractor {
    private const val JUNK = "script,style,noscript,nav,header,footer,aside,form,iframe,svg,button,input,select,template,[hidden],[aria-hidden=true]," +
        "[class*=newsletter],[class*=related],[class*=share],[class*=social],[class*=comment],[class*=promo],[class*=advert],[id*=comment],[class*=sidebar],[class*=breadcrumb],[class*=cookie],[class*=subscribe],[class*=author-bio]"

    fun ogImage(html: String, url: String): String? = ogImage(Ksoup.parse(html = html, baseUri = url), url)
    private fun ogImage(doc: Document, url: String) = doc.select("meta[property=og:image],meta[name=twitter:image],meta[name=og:image]")
        .firstOrNull { it.attr("content").isNotBlank() }?.attr("content")?.let { absolute(url, it) }?.takeUnless(::junkImage)

    fun page(html: String, url: String): Pair<List<Block>, String?> {
        val doc = Ksoup.parse(html = html, baseUri = url); val image = ogImage(doc, url)
        // Keep the main container even if a site gives it an unlucky class name
        doc.body().select(JUNK).forEach { e -> if (e.tagName() !in setOf("article", "main", "body") && e.select("p").size < 8 || e.tagName() in setOf("script", "style", "aside", "footer", "nav")) e.remove() }
        val scores = HashMap<Element, Double>()
        doc.body().select("p").forEach { p ->
            val len = p.text().length; if (len < 25) return@forEach
            val s = 1 + minOf(len / 100.0, 3.0) - p.select("a").sumOf { it.text().length } * 2.0 / len
            p.parent()?.let { scores[it] = (scores[it] ?: 0.0) + s; it.parent()?.let { g -> scores[g] = (scores[g] ?: 0.0) + s * 0.6 } }
        }
        val best = scores.maxByOrNull { it.value }?.key ?: return emptyList<Block>() to image
        return blocks(best, url) to image
    }

    fun fragment(html: String, url: String): List<Block> {
        val body = Ksoup.parse(html = html, baseUri = url).body(); val out = blocks(body, url)
        return out.ifEmpty { plain(html).takeIf { it.isNotBlank() }?.let { listOf(Block("p", it)) }.orEmpty() }
    }

    private fun blocks(root: Element, url: String): List<Block> {
        val out = mutableListOf<Block>(); val inline = StringBuilder()
        fun flush() { val t = inline.toString().replace(Regex("\\s+"), " ").trim(); inline.clear(); if (t.length > 1) out += Block("p", t) }
        fun img(e: Element) {
            val src = listOf("data-src", "data-lazy-src", "src").map { e.attr(it) }.firstOrNull { it.isNotBlank() && !it.startsWith("data:") }
                ?: e.attr("srcset").substringBefore(' ')
            val w = e.attr("width").toIntOrNull()
            if (!junkImage(src) && (w == null || w > 150)) absolute(url, src).let { s -> if (out.none { it.url == s }) out += Block("img", e.attr("alt"), s) }
        }
        fun walk(e: Element) {
            for (n in e.childNodes()) {
                if (n !is Element) { val t = n.toString().let { if (it.startsWith("<!--")) "" else Ksoup.parse(it).body().wholeText() }; inline.append(t); continue }
                when (n.tagName().lowercase()) {
                    "script", "style", "noscript", "iframe", "svg", "button", "form", "nav" -> Unit
                    "figcaption" -> Unit
                    "p" -> { flush(); n.select("img").forEach(::img)
                        // Older pages put every paragraph in one <p>, separated by double line breaks
                        n.html().split(Regex("<br\\s*/?>\\s*<br\\s*/?>")).map { plain(it) }.filter { it.isNotBlank() }.forEach { out += Block("p", it) } }
                    "h1", "h2", "h3", "h4", "h5" -> { flush(); if (n.text().isNotBlank()) out += Block("h", n.text()) }
                    "blockquote" -> { flush(); if (n.text().isNotBlank()) out += Block("quote", n.text()) }
                    "pre" -> { flush(); out += Block("code", n.wholeText().trimEnd()) }
                    "li" -> { flush(); if (n.text().length > 2) out += Block("li", n.text()) }
                    "img" -> { flush(); img(n) }
                    "br" -> inline.append(' ')
                    "a", "b", "strong", "i", "em", "span", "code", "u", "small", "sup", "sub", "mark", "time" ->
                        if (n.select("img,p,div").isEmpty()) inline.append(n.text()).append(if (n.wholeText().endsWith(" ")) " " else "") else { flush(); walk(n); flush() }
                    else -> { flush(); walk(n); flush() }
                }
            }
        }
        walk(root); flush()
        return out.distinctBy { it.type + it.text + it.url }.take(400)
    }
}
