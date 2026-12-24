package app.nabd

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.parser.Parser

data class FeedItem(
    val title: String, val url: String, val excerpt: String, val html: String, val image: String?,
    val published: Long?, val author: String, val publisher: String,
)
data class Feed(val title: String, val items: List<FeedItem>)

object FeedParser {
    fun looksLikeFeed(text: String): Boolean {
        val head = text.take(1500).lowercase()
        return "<rss" in head || "<feed" in head || "<rdf:rdf" in head
    }

    fun parse(xml: String, baseUrl: String, limit: Int = 30): Feed {
        val doc = Ksoup.parse(html = xml, parser = Parser.xmlParser(), baseUri = baseUrl)
        val root = doc.children().firstOrNull { it.tagName().lowercase() in setOf("rss", "feed", "rdf:rdf") }
            ?: error("Not a feed")
        val channel = root.children().firstOrNull { it.tagName() == "channel" } ?: root
        val items = (if (root.tagName() == "feed") root.children().filter { it.tagName() == "entry" }
            else (channel.children() + root.children()).filter { it.tagName() == "item" }).take(limit)
        return Feed(channel.child("title")?.text().orEmpty().trim(), items.mapNotNull { item(it, baseUrl) })
    }

    private fun Element.child(vararg names: String): Element? {
        for (n in names) children().firstOrNull { it.tagName().equals(n, true) }?.let { return it }
        return null
    }

    private fun item(e: Element, base: String): FeedItem? {
        val links = e.children().filter { it.tagName() == "link" }
        val raw = (links.firstOrNull { it.attr("rel") in setOf("", "alternate") && it.hasAttr("href") }?.attr("href")
            ?: links.firstOrNull { it.text().isNotBlank() }?.text()
            ?: e.child("guid", "id")?.text()?.takeIf { it.startsWith("http") })?.trim() ?: return null
        val url = absolute(base, raw)
        val media = e.child("media:group")
        val html = (e.child("content:encoded") ?: e.child("content") ?: e.child("description") ?: e.child("summary")
            ?: media?.child("media:description"))?.wholeText().orEmpty()
        val shortHtml = (e.child("description") ?: e.child("summary"))?.wholeText()?.ifBlank { null } ?: html
        val publisher = e.child("source")?.text().orEmpty().trim()
        val isHn = "Comments URL:" in shortHtml
        val excerpt = if (isHn || publisher.isNotEmpty() && "news.google" in url) "" else plain(shortHtml)
            .let(::dropBoilerplate)
        var title = plain(e.child("title")?.wholeText().orEmpty())
        if (publisher.isNotEmpty()) title = title.removeSuffix(" - $publisher")
        if (title.isBlank()) title = clip(excerpt, 140) // Bluesky and Mastodon posts have no title
        if (title.isBlank()) return null
        val date = (e.child("pubDate", "published", "dc:date", "updated"))?.text()?.let(Dates::parse)
        val author = e.child("dc:creator")?.text() ?: e.child("author")?.let { it.child("name")?.text() ?: it.text() }
        return FeedItem(title, url, clip(excerpt, 420), html, image(e, media, html, url), date,
            author.orEmpty().trim().take(80), publisher)
    }

    private fun image(e: Element, group: Element?, html: String, base: String): String? {
        val media = (e.children() + group?.children().orEmpty())
        fun el(tag: String) = media.filter { it.tagName() == tag }.firstOrNull {
            val type = it.attr("type") + it.attr("medium"); it.attr("url").isNotBlank() && (type.isBlank() || "image" in type)
        }?.attr("url")
        val found = el("media:content")?.takeUnless { "youtube.com/v/" in it } ?: el("media:thumbnail") ?: el("enclosure")
            ?: if ("<img" in html) Ksoup.parse(html = html, baseUri = base).select("img").firstOrNull {
                val w = it.attr("width").toIntOrNull(); (w == null || w > 120) && !junkImage(it.attr("src"))
            }?.attr("src") else null
        return found?.let { absolute(base, it) }?.takeIf { it.startsWith("http") && !junkImage(it) }
    }
}

fun junkImage(u: String) = u.isBlank() || u.startsWith("data:") ||
    listOf("feedburner", "gravatar", "pixel", "1x1", "emoji", "/smilies/", "doubleclick", "badge").any { it in u.lowercase() }

fun plain(html: String): String {
    val t = if ('<' in html || '&' in html) Ksoup.parse(html).text() else html
    // Some feeds double-escape their markup
    val again = if (Regex("<[a-z/][^>]*>").containsMatchIn(t)) Ksoup.parse(t).text() else t
    return again.replace(Regex("\\s+"), " ").trim()
}

private val BOILER = listOf(Regex("The (?:post|article) .{0,300}?(?:appeared first|first appeared) on .*$"), Regex("(?:نُ?شر المقال|هذا الموضوع|المقال|ظهرت المقالة|التدوينة) .{0,300}?(?:أولًا|أولاً|أولا) (?:على|في) .*$"))
fun dropBoilerplate(s: String) = BOILER.fold(s) { t, r -> t.replace(r, "") }.trim()

fun clip(s: String, n: Int): String {
    if (s.length <= n) return s
    val cut = s.take(n)
    return cut.substring(0, cut.lastIndexOf(' ').takeIf { it > n / 2 } ?: n).trimEnd(',', ' ', '.', '،') + "…"
}

fun absolute(base: String, u: String): String = when {
    u.startsWith("http://") || u.startsWith("https://") -> u
    u.startsWith("//") -> "https:$u"
    else -> {
        val scheme = base.substringBefore("://", "https"); val host = base.substringAfter("://").substringBefore('/')
        if (u.startsWith("/")) "$scheme://$host$u"
        else "$scheme://$host/" + base.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } + u
    }
}

fun hostOf(url: String) = url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.").lowercase()

fun canonical(url: String): String {
    val noFrag = url.substringBefore('#'); val q = noFrag.substringAfter('?', "")
    val kept = q.split('&').filter { it.isNotBlank() && !it.startsWith("utm_") && it.substringBefore('=') !in setOf("ref", "fbclid", "gclid", "source", "at_medium", "at_campaign") }
    return noFrag.substringBefore('?').trimEnd('/') + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
}

fun hashId(s: String): String {
    var h = -3750763034362895579L
    for (c in s) { h = h xor c.code.toLong(); h *= 1099511628211L }
    return h.toULong().toString(16)
}

fun isArabic(s: String): Boolean {
    val ar = s.count { it in '\u0600'..'\u06FF' }; return ar > 0 && ar * 2 > s.count { it.isLetter() } * 0.7
}

object Dates {
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val rfc = Regex("(\\d{1,2})\\s+([A-Za-z]{3})[a-z]*\\s+(\\d{4})\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?\\s*([+-]\\d{4}|[A-Z]{1,4})?")
    private val iso = Regex("(\\d{4})-(\\d{2})-(\\d{2})(?:[T ](\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.\\d+)?)?\\s*(Z|[+-]\\d{2}:?\\d{2})?)?")
    private val zones = mapOf("EST" to -300, "EDT" to -240, "CST" to -360, "CDT" to -300, "MST" to -420, "MDT" to -360, "PST" to -480, "PDT" to -420, "CET" to 60, "CEST" to 120)

    fun parse(s: String): Long? {
        iso.find(s)?.destructured?.let { (y, m, d, h, mi, se, z) ->
            return at(y.toInt(), m.toInt(), d.toInt(), h.num(), mi.num(), se.num(), z)
        }
        rfc.find(s)?.destructured?.let { (d, m, y, h, mi, se, z) ->
            val mon = months.indexOf(m.lowercase()) + 1; if (mon == 0) return null
            return at(y.toInt(), mon, d.toInt(), h.num(), mi.num(), se.num(), z)
        }
        return null
    }
    private fun String.num() = toIntOrNull() ?: 0
    private fun at(y: Int, m: Int, d: Int, h: Int, mi: Int, s: Int, z: String): Long {
        val yy = if (m <= 2) y - 1 else y; val era = yy / 400; val yoe = yy - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val days = era * 146097L + (yoe * 365 + yoe / 4 - yoe / 100 + doy) - 719468
        val off = when {
            z.startsWith("+") || z.startsWith("-") -> z.drop(1).replace(":", "").let { it.take(2).num() * 60 + it.drop(2).num() } * (if (z[0] == '-') -1 else 1)
            else -> zones[z] ?: 0
        }
        return (days * 86400 + h * 3600 + mi * 60 + s - off * 60L) * 1000
    }
}
