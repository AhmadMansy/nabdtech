package app.nabd

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

/** Checks request and answer handling with canned replies in each provider's documented format. No key or network needed. */
class AiTest {
    private val answer = """Here you go: {"summary":"S","points":["a","b"],"why":"W"}"""
    private fun q(s: String) = JsonPrimitive(s).toString()
    private fun reply(p: String, text: String) = when (p) {
        "claude" -> """{"stop_reason":"end_turn","content":[{"type":"thinking","thinking":""},{"type":"text","text":${q(text)}}]}"""
        "gemini" -> """{"candidates":[{"content":{"parts":[{"text":"hmm","thought":true},{"text":${q(text)}}]}}]}"""
        else -> """{"choices":[{"message":{"content":${q(text)}}}]}"""
    }
    private fun ai(p: String, status: Int = 200, body: String, seen: (String, String?, Map<String, String>) -> Unit = { _, _, _ -> }) =
        Ai({ Settings(provider = p, models = if (p == "openai") mapOf(p to "m") else emptyMap()) }, { "k" }) { u, b, h -> seen(u, b, h); status to body }

    @Test fun questionsOnlyTravelEncrypted() = runBlocking {
        suspend fun sent(url: String, lan: Boolean): Boolean { var hit = false; val a = Ai({ Settings(provider = "openai", baseUrl = url, models = mapOf("openai" to "m")) }, { "k" }, plainLan = lan) { _, _, _ -> hit = true; 200 to reply("openai", "x") }
            val r = runCatching { a.complete("s", "u") }; assertEquals(hit, r.isSuccess); val chat = hit; hit = false; runCatching { a.models() }; assertEquals(chat, hit); return chat }
        for (lan in listOf(true, false)) { assertTrue(sent("https://a.example/v1", lan)); assertTrue(sent("http://localhost:11434/v1", lan)); for (u in listOf("http://a.example/v1", "http://10.evil.example/v1", "a.example/v1", "")) assertFalse(sent(u, lan), u) }
        assertTrue(sent("http://192.168.1.5:11434/v1", true)); assertFalse(sent("http://192.168.1.5:11434/v1", false)); assertTrue(sent("http://10.0.0.2/v1", true))
    }
    @Test fun digestFromEveryProvider() = runBlocking { for (p in listOf("claude", "gemini", "openai")) assertEquals(Digest("S", listOf("a", "b"), "W"), ai(p, body = reply(p, answer)).digest("T", "B", "en"), p) }
    @Test fun claudeRequest() = runBlocking {
        ai("claude", body = reply("claude", answer)) { u, b, h ->
            val o = Json.parseToJsonElement(b!!).jsonObject; assertEquals("https://api.anthropic.com/v1/messages", u); assertEquals("claude-opus-5-6", o["model"]!!.jsonPrimitive.content)
            assertEquals("low", o["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content); assertEquals("k", h["x-api-key"]); assertNotNull(h["anthropic-version"]); assertNull(o["temperature"]); assertNull(o["thinking"])
        }.digest("T", "B", "ar"); Unit
    }
    @Test fun translationKeepsOrderAndFillsGaps() = runBlocking {
        val a = Article("1", "s", "s", "Hello", "u", published = 0); val out = """[{"i":1,"t":"ب"},{"i":0,"t":"أ"}]"""
        assertEquals(listOf("أ", "ب", "c"), ai("openai", body = reply("openai", out)).translate(listOf("a", "b", "c"), "ar"))
        assertEquals("مرحبا", ai("openai", body = reply("openai", """```json
[{"i":0,"title":"مرحبا","excerpt":""}]
```""")).cards(listOf(a), "ar")["1"]!!.title)
    }
    @Test fun ratingsStayInRangeAndFillGaps() = runBlocking {
        val l = listOf("1", "2", "3").map { Article(it, "s", "s", "Title $it", "u", published = 0) }; var sent = ""
        assertEquals(mapOf("1" to 9, "2" to 10, "3" to 5), ai("claude", body = reply("claude", """[{"i":0,"r":9},{"i":1,"r":44},{"i":7,"r":1}]""")) { _, b, _ -> sent = b!! }.rate(l, "small models"))
        assertTrue("small models" in sent); assertFailsWith<AiError> { ai("claude", body = reply("claude", "[]")).rate(l, "x") }
        assertEquals(mapOf("1" to 7, "2" to 7, "3" to 5), onPhone(FakeLocal(emptySet()) { u -> if ("Title 3" in u) "unsure" else "7/10" }).rate(l, "x"))
    }
    @Test fun failuresAreReadable() = runBlocking {
        assertTrue("rejected" in assertFailsWith<AiError> { ai("claude", 401, """{"error":{"message":"invalid x-api-key"}}""").digest("T", "B", "en") }.message!!)
        assertFailsWith<AiError> { ai("claude", body = """{"stop_reason":"refusal","content":[]}""").digest("T", "B", "en") }
        assertFailsWith<AiError> { ai("gemini", body = "<html>").digest("T", "B", "en") }; assertFailsWith<AiError> { ai("openai", body = reply("openai", "sorry")).digest("T", "B", "en") }; Unit
    }

    private class FakeLocal(have: Set<String>, val answer: (String) -> String) : LocalAi {
        override val state = kotlinx.coroutines.flow.MutableStateFlow(LocalState(have)); val asked = mutableListOf<String>()
        override fun refresh() {}; override fun download(id: String, mobileData: Boolean) {}; override fun cancel() {}; override fun delete(id: String) {}
        override suspend fun complete(model: String, system: String, user: String): String { asked += user; return answer(user) }
    }
    private fun onPhone(l: LocalAi) = Ai({ Settings(provider = "local") }, { null }, l) { _, _, _ -> fail("Nothing may leave the device") }
    @Test fun onDeviceNeedsTheModelAndNoKey() {
        assertTrue(onPhone(FakeLocal(setOf(LOCAL_MODELS.first().id)) { "" }).ready); assertFalse(onPhone(FakeLocal(emptySet()) { "" }).ready)
        assertFalse(Ai({ Settings(provider = "local") }, { "k" }).ready)
    }
    @Test fun onDeviceDigestIsShortPlainText() = runBlocking {
        val l = FakeLocal(emptySet()) { "One.\nTwo.\n- a\n- b\n\n> why" }
        assertEquals(Digest("One. Two.", listOf("a", "b"), "why"), onPhone(l).digest("T", "x".repeat(40_000), "en")); assertTrue(l.asked.single().length < 6000)
    }
    @Test fun onDeviceAnswersEndUpInTheReadersLanguage() = runBlocking {
        val l = FakeLocal(emptySet()) { u -> if ("<article>" in u) "One.\n- a\n- نقطة\n> why" else "ترجمة $u" }
        assertEquals(Digest("ترجمة One.", listOf("ترجمة a", "نقطة"), "ترجمة why"), onPhone(l).digest("T", "B", "ar")); assertEquals(4, l.asked.size)
        assertEquals("ترجمة Yes", onPhone(FakeLocal(emptySet()) { u -> if ("<article>" in u) "Yes" else "ترجمة $u" }).ask("T", "B", "?", "ar"))
    }
    @Test fun onDeviceAnswersDropEchoedTags() = runBlocking {
        assertEquals("Yes.", onPhone(FakeLocal(emptySet()) { "<article>Title</article>\n\nYes.</article>" }).ask("T", "B", "?", "en"))
    }
    @Test fun onDeviceDigestSurvivesOddLayouts() {
        val x = onPhone(FakeLocal(emptySet()) { "" })
        assertEquals(Digest("S", listOf("a", "b"), "c"), x.lines("**S**\n> a\n> b\n> c")); assertEquals(Digest("a", listOf("b"), ""), x.lines("- a\n* b"))
        assertEquals("S only", x.lines("S only").summary); assertFailsWith<AiError> { x.lines("\n---\n") }
    }
    @Test fun onDeviceBriefCoversEveryStory() = runBlocking {
        val l = FakeLocal(emptySet()) { "x" }; val s = listOf("1", "2").map { Article(it, "s", "s", "Title $it", "u", "Text", published = 0) }.map { Story(it, listOf(it), 0.0) }
        assertEquals(listOf(BriefItem("1", "Title 1", "x"), BriefItem("2", "Title 2", "x")), onPhone(l).brief(s, "en", 0).items); assertEquals("x", onPhone(l).brief(s, "ar", 0).items[0].headline)
    }
    @Test fun onDeviceTranslatesOneTextAtATime() = runBlocking {
        val l = FakeLocal(emptySet()) { u -> "<$u>" }
        assertEquals(listOf("<a>", "<b>"), onPhone(l).translate(listOf("a", "b"), "ar"))
        assertEquals(CardText("<Hello>", ""), onPhone(l).cards(listOf(Article("1", "s", "s", "Hello", "u", published = 0)), "ar")["1"])
    }
    @Test fun freeSpaceCountsWhatIsAlreadyDownloaded() {
        val m = LOCAL_MODELS.first(); assertTrue(LocalState(free = m.bytes).short(m) > 0)
        assertTrue(LocalState(free = m.bytes, partial = mapOf(m.id to LOCAL_SPARE)).short(m) <= 0)
    }
}
