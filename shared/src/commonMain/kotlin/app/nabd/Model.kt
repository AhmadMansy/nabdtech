package app.nabd

import kotlinx.serialization.Serializable

@Serializable data class Source(
    val id: String, val name: String, val feedUrl: String, val lang: String = "en",
    val enabled: Boolean = true, val notify: Boolean = false, val builtIn: Boolean = false, val group: String = "Custom",
)

@Serializable data class Article(
    val id: String, val sourceId: String, val sourceName: String, val title: String, val url: String,
    val excerpt: String = "", val image: String? = null, val published: Long, val lang: String = "en",
    val topics: List<String> = emptyList(), val cluster: String = "", val author: String = "",
    val read: Boolean = false, val saved: Boolean = false, val imageChecked: Boolean = false,
)

/** One piece of a readable article. type: p, h, img, quote, code, li */
@Serializable data class Block(val type: String, val text: String = "", val url: String = "")
@Serializable data class Body(val blocks: List<Block>, val full: Boolean)
@Serializable data class CardText(val title: String, val excerpt: String)
@Serializable data class Digest(val summary: String = "", val points: List<String> = emptyList(), val why: String = "")
@Serializable data class BriefItem(val id: String, val headline: String, val line: String)
@Serializable data class Brief(val intro: String, val items: List<BriefItem>, val at: Long)
@Serializable data class StoryFollow(val title: String, val since: Long)

@Serializable data class Settings(
    val lang: String = "en", val theme: String = "system",
    val provider: String = "none", val models: Map<String, String> = emptyMap(),
    val baseUrl: String = "https://api.openai.com/v1",
    val autoSummary: Boolean = true, val autoTranslate: Boolean = true,
    val refreshMinutes: Int = 30, val cardsMode: Boolean = false,
    val keywords: List<String> = emptyList(), val muted: List<String> = emptyList(),
    val topicAlerts: List<String> = emptyList(), val stories: List<StoryFollow> = emptyList(),
    /** What the reader cares about, in their own words. Empty turns personal ranking off. */
    val interests: String = "",
) {
    val model get() = models[provider] ?: defaultModel(provider)
}

fun defaultModel(provider: String) = when (provider) {
    "claude" -> "claude-opus-5-6"
    "gemini" -> "gemini-flash-latest"
    "local" -> LOCAL_MODELS.first().id
    else -> ""
}

/** How many different publishers cover a story. One outlet can arrive through several feeds, such as "TechCrunch" and "TechCrunch AI". */
fun outlets(all: List<Article>) = all.distinctBy { it.sourceName.lowercase().removeSuffix(" ai") }.size

data class Alert(val article: Article, val reason: String)
/** [match] is how well the story fits the reader's interests, 0 to 10, or null when nobody has rated it. */
data class Story(val lead: Article, val all: List<Article>, val score: Double, val match: Int? = null) {
    val forYou get() = (match ?: 0) >= 8
    val sources get() = outlets(all)
}

/** What each operating system has to supply. Keeps everything else shared. */
interface Platform {
    val isDesktop: Boolean
    val version: String get() = ""
    /** Models that run on this device, or null where that is not supported. */
    val local: LocalAi? get() = null
    fun now(): Long
    fun systemLang(): String
    fun read(name: String): String?
    fun write(name: String, text: String)
    fun delete(name: String)
    fun files(): List<String>
    fun getSecret(name: String): String?
    fun setSecret(name: String, value: String)
    fun openUrl(url: String)
    fun share(title: String, url: String)
    fun notify(alerts: List<Alert>, lang: String)
    fun scheduleRefresh(minutes: Int)
    /** Asks where to save a file. False if the person cancelled. */
    suspend fun saveFile(name: String, text: String): Boolean = false
    /** Asks for a file and returns its text, or null if the person cancelled. */
    suspend fun openFile(): String? = null
}
