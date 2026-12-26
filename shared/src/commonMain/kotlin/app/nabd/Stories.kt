package app.nabd

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

private val STOP = ("the a an and or of to in on for with is are was were be been by at from as it its this that these those your you we our their his her " +
    "how why what when who will can could may might has have had not no new now more most than into over after before about just out up down off says said say " +
    "using use get gets make makes first here all one two via amid but if so do does i my report reportedly latest " +
    "في من على إلى الى عن مع هذا هذه التي الذي أن ان إن هو هي ما لا كل بعد قبل بين خلال عبر أو او ثم قد كيف لماذا جديد جديدة يمكن").split(" ").map(::normalizeAr).toSet()

fun tokens(s: String): Set<String> = normalizeAr(s.lowercase()).split(Regex("[^\\p{L}\\p{N}.]+")).map { it.trim('.') }
    .filter { it !in STOP && (it.length > 2 || it.any(Char::isDigit)) }
    .map { w -> when { isArabic(w) -> w.removePrefix("وال").removePrefix("بال").removePrefix("ال"); w.length > 4 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1); else -> w } }
    .filter { it.isNotEmpty() && it !in STOP }.toSet()

/** Compares headlines, giving rare words (names, products, versions) more weight than common ones. */
class Similarity(articles: List<Article>, words: (Article) -> Set<String> = { tokens(it.title) }) {
    val toks = articles.associate { it.id to words(it) }
    private val df = HashMap<String, Int>().also { m -> toks.values.forEach { s -> s.forEach { m[it] = (m[it] ?: 0) + 1 } } }
    private val n = articles.size.coerceAtLeast(1)
    private fun w(t: String) = ln(1.0 + n.toDouble() / (df[t] ?: 1))
    private fun norm(s: Set<String>) = sqrt(s.sumOf { w(it).pow(2) })
    fun of(a: Set<String>, b: Set<String>): Double {
        val shared = a.intersect(b); if (shared.size < 2) return 0.0
        return shared.sumOf { w(it).pow(2) } / (norm(a) * norm(b)).coerceAtLeast(1e-9)
    }
}

const val SAME_STORY = 0.40
private const val WINDOW = 72 * 3600_000L

fun cluster(articles: List<Article>): List<Article> {
    val sim = Similarity(articles); val index = HashMap<String, MutableList<Article>>(); val out = HashMap<String, String>()
    for (a in articles.sortedBy { it.published }) {
        val t = sim.toks.getValue(a.id)
        val best = t.flatMap { index[it].orEmpty() }.distinctBy { it.id }
            .filter { a.published - it.published < WINDOW && (it.sourceId != a.sourceId) }
            .map { it to sim.of(t, sim.toks.getValue(it.id)) }.maxByOrNull { it.second }
        out[a.id] = if (best != null && best.second >= SAME_STORY) out.getValue(best.first.id) else a.id
        t.forEach { index.getOrPut(it) { mutableListOf() }.add(a) }
    }
    return articles.map { it.copy(cluster = out.getValue(it.id)) }
}

/** A perfect match counts four times as much, no match a quarter, so very big news still shows. */
fun boost(match: Int?) = if (match == null) 1.0 else 2.0.pow((match - 5) / 2.5)

fun stories(articles: List<Article>, now: Long, settings: Settings, ratings: Map<String, Int> = emptyMap()): List<Story> = articles.groupBy { it.cluster }.map { (_, all) ->
    val sorted = all.sortedByDescending { it.published }
    val lead = sorted.maxBy { (if (it.image != null) 2 else 0) + (if (it.lang == settings.lang) 3 else 0) + (if (it.excerpt.length > 80) 1 else 0) }
    val hours = (now - sorted.first().published).coerceAtLeast(0) / 3600_000.0
    val followed = settings.keywords.count { k -> all.any { matchesKeyword(it, k) } }
    val weight = 1 + 2.5 * (outlets(all) - 1) + 2.0 * followed + (if (all.any { "ai" in it.topics }) 0.8 else 0.0) + if (lead.image != null) 0.2 else 0.0
    val match = all.mapNotNull { ratings[it.id] }.maxOrNull()
    Story(lead, sorted, weight / (hours + 8).pow(0.9) * boost(match), match)
}

fun related(a: Article, articles: List<Article>, max: Int = 6): List<Article> {
    fun words(x: Article) = tokens(x.title + " " + clip(x.excerpt, 200))
    val sim = Similarity(articles, ::words); val t = words(a); val newest = articles.maxOf { it.published }
    return articles.filter { it.cluster != a.cluster }
        .map { it to sim.of(t, sim.toks.getValue(it.id)) + 0.02 * it.topics.intersect(a.topics.toSet()).size - 0.002 * (newest - it.published) / 86_400_000.0 }
        .filter { it.second > 0.07 }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.cluster }.take(max)
}

fun followsStory(a: Article, f: StoryFollow, sim: Similarity) = a.published > f.since && sim.of(tokens(a.title), tokens(f.title)) >= 0.3

fun alertsFor(fresh: List<Article>, all: List<Article>, sources: List<Source>, s: Settings, now: Long): List<Alert> {
    val sim = Similarity(all); val bells = sources.filter { it.notify }.map { it.id }.toSet()
    return fresh.filter { now - it.published < 24 * 3600_000L && s.muted.none { m -> matchesKeyword(it, m) } }.mapNotNull { a ->
        val why = s.keywords.firstOrNull { matchesKeyword(a, it) }
            ?: s.stories.firstOrNull { followsStory(a, it, sim) }?.let { clip(it.title, 40) }
            ?: a.topics.firstOrNull { it in s.topicAlerts }?.let { id -> topic(id)?.let { if (s.lang == "ar") it.ar else it.en } }
            ?: a.sourceName.takeIf { a.sourceId in bells }
        why?.let { Alert(a, it) }
    }.distinctBy { it.article.cluster }.sortedByDescending { it.article.published }
}
