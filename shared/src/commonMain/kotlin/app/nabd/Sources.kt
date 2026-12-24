package app.nabd

import kotlinx.serialization.json.*

private fun s(id: String, name: String, url: String, group: String, lang: String = "en", on: Boolean = true) = Source(id, name, url, lang, on, false, true, group)

/** Feeds that belong to one subject even when a headline doesn't say so. */
val SOURCE_TOPIC = mapOf("tc_ai" to "ai", "verge_ai" to "ai", "ars_ai" to "ai", "wired_ai" to "ai", "openai" to "ai", "deepmind" to "ai", "googleai" to "ai", "hf" to "ai",
    "importai" to "ai", "latent" to "ai", "decoder" to "ai", "marktech" to "ai", "arxiv" to "models", "github" to "dev", "infoq" to "dev", "androiddev" to "mobile", "9to5g" to "mobile", "bleeping" to "security", "krebs" to "security")

// Every address here was checked and returning items on 23 Dec 2026.
val DEFAULT_SOURCES = listOf(
    s("tc_ai", "TechCrunch AI", "https://techcrunch.com/category/artificial-intelligence/feed/", "AI"),
    s("verge_ai", "The Verge AI", "https://www.theverge.com/rss/ai-artificial-intelligence/index.xml", "AI"),
    s("ars_ai", "Ars Technica AI", "https://arstechnica.com/ai/feed/", "AI"),
    s("wired_ai", "WIRED AI", "https://www.wired.com/feed/tag/ai/latest/rss", "AI"),
    s("decoder", "The Decoder", "https://the-decoder.com/feed/", "AI"),
    s("openai", "OpenAI", "https://openai.com/news/rss.xml", "AI"),
    s("deepmind", "Google DeepMind", "https://deepmind.google/blog/rss.xml", "AI"),
    s("googleai", "Google AI", "https://blog.google/technology/ai/rss/", "AI"),
    s("gn_anthropic", "Anthropic & Claude news", "https://news.google.com/rss/search?q=Anthropic%20Claude&hl=en-US&gl=US&ceid=US:en", "AI"),
    s("hf", "Hugging Face", "https://huggingface.co/blog/feed.xml", "AI"),
    s("simonw", "Simon Willison", "https://simonwillison.net/atom/everything/", "AI"),
    s("latent", "Latent Space", "https://www.latent.space/feed", "AI"),
    s("importai", "Import AI", "https://importai.substack.com/feed", "AI"),
    s("marktech", "MarkTechPost", "https://www.marktechpost.com/feed/", "AI", on = false),
    s("arxiv", "arXiv cs.AI", "https://rss.arxiv.org/rss/cs.AI", "AI", on = false),
    s("tc", "TechCrunch", "https://techcrunch.com/feed/", "Tech"),
    s("verge", "The Verge", "https://www.theverge.com/rss/index.xml", "Tech"),
    s("ars", "Ars Technica", "https://feeds.arstechnica.com/arstechnica/index", "Tech"),
    s("mittr", "MIT Technology Review", "https://www.technologyreview.com/feed/", "Tech"),
    s("register", "The Register", "https://www.theregister.com/headlines.atom", "Tech"),
    s("engadget", "Engadget", "https://www.engadget.com/rss.xml", "Tech", on = false),
    s("9to5g", "9to5Google", "https://9to5google.com/feed/", "Tech"),
    s("nvidia", "NVIDIA", "https://blogs.nvidia.com/feed/", "Tech", on = false),
    s("hn", "Hacker News", "https://hnrss.org/frontpage?points=100", "Developers"),
    s("github", "GitHub Blog", "https://github.blog/feed/", "Developers"),
    s("infoq", "InfoQ", "https://feed.infoq.com/", "Developers"),
    s("androiddev", "Android Developers", "https://android-developers.googleblog.com/feeds/posts/default", "Developers"),
    s("ph", "Product Hunt", "https://www.producthunt.com/feed", "Developers", on = false),
    s("bleeping", "BleepingComputer", "https://www.bleepingcomputer.com/feed/", "Security"),
    s("krebs", "Krebs on Security", "https://krebsonsecurity.com/feed/", "Security"),
    s("ar_aitnews", "البوابة التقنية", "https://aitnews.com/feed/", "عربي", "ar"),
    s("ar_techwd", "عالم التقنية", "https://www.tech-wd.com/wd/feed/", "عربي", "ar"),
    s("ar_unlimit", "التقنية بلا حدود", "https://www.unlimit-tech.com/feed/", "عربي", "ar"),
    s("ar_hw", "عرب هاردوير", "https://arabhardware.net/feed", "عربي", "ar"),
    s("ar_sky", "سكاي نيوز تكنولوجيا", "https://www.skynewsarabia.com/rss/technology.xml", "عربي", "ar"),
    s("ar_bbc", "BBC عربي علوم وتكنولوجيا", "https://feeds.bbci.co.uk/arabic/scienceandtech/rss.xml", "عربي", "ar"),
    s("ar_arageek", "أراجيك", "https://www.arageek.com/feed", "عربي", "ar", on = false),
)

data class Candidate(val name: String, val feedUrl: String, val lang: String, val samples: List<String>, val note: String = "")
sealed interface Found { data class Ok(val list: List<Candidate>) : Found; data class XAccount(val handle: String, val list: List<Candidate>) : Found; data class None(val reason: String) : Found }

/** Turns whatever the user typed (link, handle, channel or plain words) into a feed the app can follow. */
object Discovery {
    fun newsSearch(q: String): String {
        val enc = q.trim().encodeToByteArray().joinToString("") { b -> val c = b.toInt() and 0xff; if (c.toChar().isLetterOrDigit() && c < 128 || c.toChar() in "-_.") c.toChar().toString() else "%" + c.toString(16).uppercase().padStart(2, '0') }
        return "https://news.google.com/rss/search?q=$enc" + if (isArabic(q)) "&hl=ar&gl=EG&ceid=EG:ar" else "&hl=en-US&gl=US&ceid=US:en"
    }

    suspend fun find(input: String): Found {
        val q = input.trim(); if (q.isEmpty()) return Found.None("empty")
        val url = if (q.startsWith("http")) q else "https://$q"; val host = hostOf(url); val path = url.substringAfter("://").substringAfter('/', "").substringBefore('?').trimEnd('/')
        val parts = path.split('/').filter { it.isNotEmpty() }
        return when {
            q.startsWith("r/") -> feed("https://www.reddit.com/$q/.rss", "Reddit $q")
            Regex("^@[\\w.]+@[\\w.-]+$").matches(q) -> q.split('@').let { feed("https://${it[2]}/@${it[1]}.rss", q) }
            Regex("^@\\w+$").matches(q) -> x(q.drop(1))
            host in setOf("x.com", "twitter.com", "mobile.twitter.com") && parts.isNotEmpty() -> x(parts[0])
            ' ' in q || '.' !in q -> feed(newsSearch(q), q)
            host == "reddit.com" && parts.size >= 2 -> feed("https://www.reddit.com/r/${parts[1]}/.rss", "r/${parts[1]}")
            host == "bsky.app" && parts.size >= 2 -> feed("https://bsky.app/profile/${parts[1]}/rss", "@${parts[1]}")
            host == "github.com" && parts.size >= 2 -> feed("https://github.com/${parts[0]}/${parts[1]}/releases.atom", "${parts[0]}/${parts[1]} releases")
            host in setOf("youtube.com", "m.youtube.com") && "feeds/" !in path -> youtube(url)
            parts.size == 1 && parts[0].startsWith("@") -> feed("https://$host/${parts[0]}.rss", "${parts[0]}@$host")
            else -> site(url)
        }
    }

    private suspend fun load(feedUrl: String, name: String? = null, body: String? = null, note: String = ""): Candidate? = runCatching {
        val f = FeedParser.parse(body ?: Net.get(feedUrl), feedUrl, 5)
        if (f.items.isEmpty()) return null
        val text = f.items.joinToString(" ") { it.title }
        Candidate(name ?: plain(f.title).ifBlank { hostOf(feedUrl) }.take(60), feedUrl, if (isArabic(text)) "ar" else "en", f.items.take(3).map { it.title }, note)
    }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; null }

    private suspend fun feed(url: String, name: String): Found = load(url, name)?.let { Found.Ok(listOf(it)) } ?: Found.None("unreachable")

    private suspend fun youtube(url: String): Found {
        val html = runCatching { Net.get(url) }.getOrNull() ?: return Found.None("unreachable")
        val id = Regex("\"externalId\":\"(UC[\\w-]{22})\"").find(html)?.groupValues?.get(1) ?: Regex("channel/(UC[\\w-]{22})").find(url + html)?.groupValues?.get(1) ?: return Found.None("nofeed")
        return load("https://www.youtube.com/feeds/videos.xml?channel_id=$id")?.let { Found.Ok(listOf(it)) } ?: Found.None("unreachable")
    }

    /** X has no free feed. Offer accounts with a matching name on Bluesky, and let the user judge whether they're the same person. */
    private suspend fun x(handle: String): Found {
        val list = runCatching {
            val (st, body) = Net.json("https://public.api.bsky.app/xrpc/app.bsky.actor.searchActorsTypeahead?limit=4&q=$handle", null, emptyMap())
            if (st != 200) emptyList() else Json.parseToJsonElement(body).jsonObject["actors"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { a ->
                val h = a["handle"]!!.jsonPrimitive.content; load("https://bsky.app/profile/$h/rss", a["displayName"]?.jsonPrimitive?.contentOrNull?.ifBlank { null } ?: h, note = "Bluesky @$h") }
        }.getOrDefault(emptyList())
        return Found.XAccount(handle, list)
    }

    private suspend fun site(url: String): Found {
        val body = runCatching { Net.get(url) }.getOrNull(); val found = mutableListOf<Candidate>()
        if (body != null) {
            if (FeedParser.looksLikeFeed(body)) return load(url, body = body)?.let { Found.Ok(listOf(it)) } ?: Found.None("nofeed")
            val links = com.fleeksoft.ksoup.Ksoup.parse(html = body, baseUri = url).select("link[rel=alternate]").filter { "rss" in it.attr("type") || "atom" in it.attr("type") }
                .map { absolute(url, it.attr("href")) }.filter { "comments" !in it }.distinct().take(4)
            links.forEach { l -> load(l)?.let { found += it } }
        }
        val root = url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore('/')
        if (found.isEmpty()) for (p in listOf("/feed", "/rss", "/rss.xml", "/feed.xml", "/atom.xml", "/index.xml")) { load(root + p)?.let { found += it }; if (found.isNotEmpty()) break }
        // No feed anywhere: follow the site through Google News instead
        if (found.isEmpty()) load(newsSearch("site:${hostOf(url)}"), hostOf(url), note = "Google News")?.let { found += it }
        return if (found.isEmpty()) Found.None(if (body == null) "unreachable" else "nofeed") else Found.Ok(found.distinctBy { it.feedUrl })
    }
}
