package app.nabd

import kotlin.test.*

class EngineTest {
    private fun a(id: String, title: String, src: String = id, at: Long = 1000, ex: String = "", lang: String = "en") = Article(id, src, src, title, "https://x/$id", ex, published = at, lang = lang, cluster = id, topics = classify(title, ex, null))

    @Test fun dates() {
        val want = 1798009200000L // 2026-12-23T07:00:00Z
        listOf("Wed, 23 Dec 2026 07:00:00 +0000", "Wed, 23 Dec 2026 02:00:00 -0500", "Wed, 23 Dec 2026 02:00:00 EST", "23 Dec 2026 07:00 +0000", "2026-12-23T07:00:00Z", "2026-12-23T10:00:00.257+03:00").forEach { assertEquals(java.time.Instant.parse("2026-12-23T07:00:00Z").toEpochMilli(), Dates.parse(it), it) }
        assertNull(Dates.parse("yesterday")); assertTrue(want > 0)
    }
    @Test fun rss() {
        val f = FeedParser.parse("""<?xml version="1.0"?><rss xmlns:media="http://search.yahoo.com/mrss/" xmlns:content="http://purl.org/rss/1.0/modules/content/"><channel><title>T</title><item><title><![CDATA[A &amp; B]]></title><link>https://e.com/a?utm_source=x</link><description>&lt;p&gt;Hello &lt;b&gt;you&lt;/b&gt;&lt;/p&gt;</description><media:thumbnail url="https://e.com/i.jpg"/><pubDate>Wed, 23 Dec 2026 07:00:00 GMT</pubDate></item></channel></rss>""", "https://e.com/feed")
        val i = f.items.single(); assertEquals("A & B", i.title); assertEquals("Hello you", i.excerpt); assertEquals("https://e.com/i.jpg", i.image); assertEquals("https://e.com/a", canonical(i.url))
    }
    @Test fun atomAndUntitledPosts() {
        val f = FeedParser.parse("""<feed xmlns="http://www.w3.org/2005/Atom"><title>S</title><entry><title>Post</title><link rel="alternate" href="/p/1"/><updated>2026-12-23T07:00:00Z</updated><content type="html">&lt;img src="/x.png"&gt;Body</content></entry></feed>""", "https://e.com/atom")
        assertEquals("https://e.com/p/1", f.items[0].url); assertEquals("https://e.com/x.png", f.items[0].image)
        val b = FeedParser.parse("<rss><channel><item><link>https://b/1</link><description>just a short post</description></item></channel></rss>", "https://b/")
        assertEquals("just a short post", b.items[0].title)
    }
    @Test fun groupsSameStoryOnly() {
        val c = cluster(listOf(a("1", "OpenAI launches GPT-6 with longer memory", at = 1), a("2", "GPT-6 launches: OpenAI adds longer memory", at = 2), a("3", "Nvidia unveils new Rubin data center GPU", at = 3), a("4", "OpenAI hires new chief financial officer", at = 4),
            a("5", "جوجل تطلق نموذج جيميناي الجديد للمطورين", at = 5, lang = "ar"), a("6", "إطلاق نموذج جيميناي الجديد من جوجل للمطورين", at = 6, lang = "ar"))).associate { it.id to it.cluster }
        assertEquals(c["1"], c["2"]); assertNotEquals(c["1"], c["3"]); assertNotEquals(c["1"], c["4"]); assertEquals(c["5"], c["6"])
    }
    @Test fun keywordsMatchWholeWords() {
        assertTrue(matchesKeyword(a("1", "New Rust release"), "rust")); assertFalse(matchesKeyword(a("1", "Nobody can trust it"), "rust")); assertTrue(matchesKeyword(a("1", "شركة أوبن تعلن"), "اوبن"))
    }
    @Test fun alertsRespectMutesAndAge() {
        val now = 100 * 3600_000L; val x = a("1", "Kotlin 3 released", at = now - 1000); val old = a("2", "Kotlin history", at = 0); val s = Settings(keywords = listOf("kotlin"))
        assertEquals(listOf("1"), alertsFor(listOf(x, old), listOf(x, old), emptyList(), s, now).map { it.article.id }); assertTrue(alertsFor(listOf(x), listOf(x), emptyList(), s.copy(muted = listOf("released")), now).isEmpty())
    }
    @Test fun extractsArticleNotMenus() {
        val p = "This is a long enough paragraph with real sentences, commas, and detail about the news event itself. "
        val (b, img) = Extractor.page("<html><head><meta property='og:image' content='/h.jpg'></head><body><nav><p>${p}menu</p></nav><article><h2>Head</h2><p>$p 1</p><p>$p <a href='#'>link</a> 2</p><blockquote>Q said</blockquote><pre>a\n b</pre></article><footer><p>${p}foot</p></footer></body></html>", "https://e.com/a")
        assertEquals("https://e.com/h.jpg", img); assertEquals(listOf("h", "p", "p", "quote", "code"), b.map { it.type }); assertTrue(b.none { "menu" in it.text || "foot" in it.text }); assertTrue("link 2" in b[2].text)
    }
    @Test fun dropsBoilerplate() {
        assertEquals("News.", dropBoilerplate("News. The article Big Thing appeared first on The Decoder.")); assertEquals("خبر.", dropBoilerplate("خبر. نُشر المقال الصين تدرس أولًا على البوابة التقنية."))
        assertEquals("The article explains it.", dropBoilerplate("The article explains it."))
    }
}
