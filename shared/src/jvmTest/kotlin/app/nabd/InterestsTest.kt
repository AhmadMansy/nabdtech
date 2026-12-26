package app.nabd

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class InterestsTest {
    private class Model(val answer: (String) -> String) : LocalAi {
        override val state = MutableStateFlow(LocalState(setOf(LOCAL_MODELS.first().id))); val asked = mutableListOf<String>()
        override fun refresh() {}; override fun download(id: String, mobileData: Boolean) {}; override fun cancel() {}; override fun delete(id: String) {}
        override suspend fun complete(model: String, system: String, user: String): String { asked += user; return answer(user) }
    }
    private class Phone(dir: File, override val local: LocalAi, base: Platform = LiveTest.Mem(dir)) : Platform by base
    private val now = System.currentTimeMillis()
    private fun a(id: String, title: String, source: String = DEFAULT_SOURCES[0].id, cluster: String = id, read: Boolean = false) = Article(id, source, source, title, "https://x/$id", published = now - 3600_000, cluster = cluster, read = read)
    private fun phone(m: Model, vararg l: Article) = Phone(Files.createTempDirectory("nabd").toFile().apply { deleteOnExit() }, m).apply { write("articles.json", kotlinx.serialization.json.Json.encodeToString(l.toList())) }

    @Test fun matchingStoriesRiseButBigNewsStays() {
        val l = listOf(a("1", "Plain"), a("2", "Match"), a("3", "Bored")) + (1..12).map { a("b$it", "Big", "s$it", "b") }
        val order = stories(l, now, Settings(), mapOf("2" to 10, "3" to 0, "b1" to 0)).sortedByDescending { it.score }.map { it.lead.cluster }
        assertTrue(order.indexOf("2") < order.indexOf("1")); assertEquals("3", order.last()); assertTrue(order.indexOf("b") < order.indexOf("1"))
        assertEquals(stories(l, now, Settings()).map { it.score }, stories(l, now, Settings(), mapOf("other" to 10)).map { it.score })
    }
    @Test fun ratesOnceAndStartsOverForNewInterests() = runBlocking {
        val m = Model { if ("Kotlin" in it.substringAfter("<article>")) "10" else "1" }
        val p = phone(m, a("1", "Funding round"), a("2", "Kotlin news"), a("3", "Already read", read = true), a("4", "Crypto coin")); val r = Repo(p); r.ready()
        r.settings { it.copy(provider = "local", muted = listOf("crypto")) }; r.rate(); assertTrue(m.asked.isEmpty(), "No interests, nothing to rate")
        r.settings { it.copy(interests = "Kotlin") }; r.rate(); assertEquals(mapOf("1" to 1, "2" to 10), r.state.value.ratings); assertEquals(2, m.asked.size)
        val top = filterStories(r.state.value, FeedState(), now); assertEquals("2", top.first().lead.id); assertTrue(top.first().forYou); assertNull(filterStories(r.state.value, FeedState().apply { sort = "covered" }, now).first().match)
        r.rate(); assertEquals(2, m.asked.size); r.flush()
        val again = Repo(p); again.ready(); assertEquals(r.state.value.ratings, again.state.value.ratings)
        r.settings { it.copy(interests = "Money") }; assertTrue(r.state.value.ratings.isEmpty()); r.rate(); assertEquals(4, m.asked.size)
        r.settings { it.copy(provider = "none") }; assertNull(filterStories(r.state.value, FeedState(), now).first().match)
    }
    @Test fun failureKeepsTheFeedAndSaysWhy() = runBlocking {
        val r = Repo(phone(Model { throw AiError("nope") }, a("1", "News"))); r.ready(); r.settings { it.copy(provider = "local", interests = "x") }
        r.rate(); val s = r.state.value; assertEquals("nope", s.aiError); assertFalse(s.rating); assertEquals(1, filterStories(s, FeedState(), now).size)
    }
}
