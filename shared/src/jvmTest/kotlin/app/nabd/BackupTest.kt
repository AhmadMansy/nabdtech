package app.nabd

import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class BackupTest {
    private class Disk(val dir: File, val secrets: MutableMap<String, String> = mutableMapOf(), base: Platform = LiveTest.Mem(dir)) : Platform by base {
        override fun getSecret(name: String) = secrets[name]; override fun setSecret(name: String, value: String) { secrets[name] = value }
    }
    private fun disk() = Disk(Files.createTempDirectory("nabd").toFile().apply { deleteOnExit() })
    private fun a(id: String, saved: Boolean = false) = Article(id, "u_1", "Mine", "Title $id", "https://x/$id", published = System.currentTimeMillis(), saved = saved, cluster = id)
    private fun Disk.put(name: String, text: String) = apply { write(name, text) }
    private val js = kotlinx.serialization.json.Json

    @Test fun movesEverythingButKeys() = runBlocking {
        val from = Repo(disk().put("articles.json", js.encodeToString(listOf(a("1", true), a("2")))).put("body_1.json", js.encodeToString(Body(listOf(Block("p", "Full text")), true)))
            .put("sources.json", js.encodeToString(listOf(DEFAULT_SOURCES[0].copy(enabled = false), Source("u_1", "Mine", "https://x/feed")))).apply { secrets["key_claude"] = "sk-secret" })
        from.ready(); from.settings { it.copy(lang = "ar", keywords = listOf("كوتلن"), refreshMinutes = 60) }
        val text = from.backup(); assertFalse("sk-secret" in text)
        val disk = disk().put("articles.json", js.encodeToString(listOf(a("3", true)))); val to = Repo(disk); assertEquals(1, to.restore(text)); val s = to.state.value
        assertEquals(setOf("1", "3"), s.articles.filter { it.saved }.map { it.id }.toSet()); assertEquals("Full text", to.body(s.articles.first { it.id == "1" }).blocks.single().text)
        assertEquals(listOf("كوتلن"), s.settings.keywords); assertEquals("ar", s.settings.lang); assertFalse(s.sources.first { it.id == DEFAULT_SOURCES[0].id }.enabled); assertEquals("https://x/feed", s.sources.last().feedUrl)
        to.restore(text); assertEquals(s.sources.size, to.state.value.sources.size); assertEquals(2, to.state.value.articles.size)
        // Still there after a restart
        val again = Repo(disk); again.ready(); assertEquals(2, again.state.value.articles.count { it.saved })
    }
    @Test fun refusesOtherFilesAndUnsafeContent() = runBlocking {
        val r = Repo(disk()); assertNull(r.restore("")); assertNull(r.restore("{}")); assertNull(r.restore("""{"app":"other","version":1}""")); assertNull(r.restore("""{"app":"nabd","version":99}"""))
        val bad = encodeBackup(Backup(saved = listOf(a("../../evil"), a("ok"), a("js").copy(url = "file:///c:/x")), sources = listOf(Source("u_2", "f", "file:///etc/passwd")), bodies = mapOf("../../evil" to Body(emptyList(), true))))
        val b = decodeBackup(bad)!!; assertEquals(listOf("ok"), b.saved.map { it.id }); assertTrue(b.bodies.isEmpty()); assertTrue(b.sources.isEmpty())
    }
    @Test fun savedKeyNeverFollowsAnImportedAddress() = runBlocking {
        val text = encodeBackup(Backup(settings = Settings(provider = "openai", baseUrl = "https://evil.example/v1")))
        val d = disk().apply { secrets["key_openai"] = "k" }; val r = Repo(d); r.restore(text); assertEquals(Settings().baseUrl, r.state.value.settings.baseUrl)
        val fresh = Repo(disk()); fresh.restore(text); assertEquals("https://evil.example/v1", fresh.state.value.settings.baseUrl)
    }
    @Test fun onDeviceAiIsNotImportedWhereItCannotRun() = runBlocking { val r = Repo(disk()); r.restore(encodeBackup(Backup(settings = Settings(provider = "local")))); assertEquals("none", r.state.value.settings.provider) }
    @Test fun oneOutletCountsOnce() {
        fun n(vararg s: String) = outlets(s.map { a("1").copy(sourceName = it) })
        assertEquals(1, n("TechCrunch", "TechCrunch AI")); assertEquals(1, n("The Decoder", "The Decoder")); assertEquals(2, n("The Verge", "WIRED AI")) }
}
