package app.nabd

import kotlinx.coroutines.*
import java.io.File
import kotlin.test.*

/** Talks to the real internet. Runs only with NABD_LIVE=1. */
class LiveTest {
    class Mem(val dir: File) : Platform {
        init { dir.mkdirs() }
        override val isDesktop = true; override fun now() = System.currentTimeMillis(); override fun systemLang() = "en"
        override fun read(name: String) = File(dir, name).takeIf { it.exists() }?.readText(); override fun write(name: String, text: String) = File(dir, name).writeText(text)
        override fun delete(name: String) { File(dir, name).delete() }; override fun files() = dir.list()!!.toList(); override fun getSecret(name: String): String? = null; override fun setSecret(name: String, value: String) {}
        override fun openUrl(url: String) {}; override fun share(title: String, url: String) {}; override fun notify(alerts: List<Alert>, lang: String) {}; override fun scheduleRefresh(minutes: Int) {}
    }
    @Test fun live() = runBlocking {
        if (System.getenv("NABD_LIVE") != "1") return@runBlocking
        val out = StringBuilder(); fun p(s: String) { out.appendLine(s) }
        val repo = Repo(Mem(File("build/live").apply { deleteRecursively() })); val t0 = System.currentTimeMillis(); repo.refresh(); p("refresh ms ${System.currentTimeMillis() - t0}")
        val s = repo.state.value; p("articles ${s.articles.size} failures ${s.failures} images ${s.articles.count { it.image != null }} untopiced ${s.articles.count { it.topics.isEmpty() }}")
        val st = stories(s.articles, repo.platform.now(), s.settings); p("stories ${st.size}, multi ${st.count { it.sources > 1 }}")
        st.filter { it.sources > 1 }.sortedByDescending { it.all.size }.take(14).forEach { x -> p("== ${x.all.size}"); x.all.take(6).forEach { p("   [${it.sourceName}] ${it.title}") } }
        p("-- top"); st.sortedByDescending { it.score }.take(8).forEach { p("%.2f ${it.sources} ${it.lead.topics} ${it.lead.title}".format(it.score)) }
        val gate = kotlinx.coroutines.sync.Semaphore(8)
        p("-- extraction"); coroutineScope { s.articles.groupBy { it.sourceId }.map { (id, l) -> async { gate.acquire(); try { val b = repo.body(l.first()); "%-13s full=%-5s blocks=%-4d chars=%-6d img=%s first=%s".format(id, b.full, b.blocks.size, b.blocks.sumOf { it.text.length }, repo.article(l.first().id)?.image != null, b.blocks.firstOrNull { it.type == "p" }?.text?.take(60)) } finally { gate.release() } } }.awaitAll() }.forEach(::p)
        p("-- related"); st.maxBy { it.score }.lead.let { a -> p(a.title); related(a, s.articles).forEach { p("   ${it.title}") } }
        p("-- discovery"); coroutineScope { listOf("https://www.theverge.com", "simonwillison.net", "https://www.youtube.com/@TwoMinutePapers", "@karpathy", "https://x.com/simonw", "https://bsky.app/profile/simonwillison.net", "@Gargron@mastodon.social", "github.com/ollama/ollama", "quantum computing", "الذكاء الاصطناعي", "https://www.anthropic.com/news", "nosuchsite-zz.example").map { q -> async { q to withTimeoutOrNull(40_000) { Discovery.find(q) } } }.awaitAll() }
            .forEach { (q, f) -> p("$q => " + when (f) { is Found.Ok -> f.list.joinToString { "${it.name} <${it.feedUrl.take(90)}> ${it.note}" }; is Found.XAccount -> "X: " + f.list.joinToString { it.note }; is Found.None -> "NONE ${f.reason}"; null -> "TIMEOUT" }) }
        File("build/live.txt").writeText(out.toString())
    }
}
