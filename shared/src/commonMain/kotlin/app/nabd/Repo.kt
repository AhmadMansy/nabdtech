package app.nabd

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.Json

data class State(
    val loaded: Boolean = false, val articles: List<Article> = emptyList(), val sources: List<Source> = DEFAULT_SOURCES, val settings: Settings = Settings(),
    val refreshing: Boolean = false, val progress: Float = 0f, val lastRefresh: Long = 0, val failures: Map<String, String> = emptyMap(),
    val cards: Map<String, CardText> = emptyMap(), val digests: Map<String, Digest> = emptyMap(), val briefs: Map<String, Brief> = emptyMap(), val aiReady: Boolean = false, val aiError: String? = null,
    val ratings: Map<String, Int> = emptyMap(), val rating: Boolean = false,
) {
    /** Whether stories are ordered for this reader. */
    val personal get() = aiReady && settings.interests.isNotBlank()
}

class Repo(val platform: Platform) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(State()); val state = _state.asStateFlow()
    val ai = Ai({ _state.value.settings }, { platform.getSecret("key_$it") }, platform.local, plainLan = platform.isDesktop)
    private val refreshLock = Mutex(); private val saveLock = Mutex(); private val cardLock = Mutex(); private val rateLock = Mutex()
    private val pendingSaves = MutableStateFlow(emptySet<String>()); private val bodyLocks = HashMap<String, Deferred<Body>>(); private val bodyGuard = Mutex()
    private var triedCards = emptySet<String>()
    private val loading: Job

    init {
        loading = scope.launch(Dispatchers.Default) {
            val settings = load<Settings>("settings") ?: Settings(lang = if (platform.systemLang().startsWith("ar")) "ar" else "en")
            val saved = load<List<Source>>("sources").orEmpty().associateBy { it.id }
            val sources = DEFAULT_SOURCES.map { d -> saved[d.id]?.let { d.copy(enabled = it.enabled, notify = it.notify) } ?: d } + saved.values.filter { !it.builtIn }
            _state.update { State(true, load<List<Article>>("articles").orEmpty(), sources, settings, lastRefresh = platform.read("last")?.toLongOrNull() ?: 0,
                cards = load<Map<String, CardText>>("cards").orEmpty(), digests = load<Map<String, Digest>>("digests").orEmpty(), briefs = load<Map<String, Brief>>("briefs").orEmpty(), ratings = load<Map<String, Int>>("ratings").orEmpty()) }
            _state.update { it.copy(aiReady = ai.ready) }
        }
        // A finished download or a deleted model switches AI features on or off straight away
        platform.local?.let { l -> scope.launch { ready(); l.state.map { it.installed }.distinctUntilChanged().collect { triedCards = emptySet(); _state.update { it.copy(aiReady = ai.ready) } } } }
        @OptIn(FlowPreview::class)
        scope.launch { pendingSaves.filter { it.isNotEmpty() }.debounce(400).collect { flush() } }
    }
    private inline fun <reified T> load(name: String): T? = platform.read("$name.json")?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() }
    private fun save(vararg names: String) = pendingSaves.update { it + names }
    suspend fun flush() = saveLock.withLock {
        val names = pendingSaves.getAndUpdate { emptySet() }; val s = _state.value
        names.forEach { n -> when (n) {
            "articles" -> platform.write("articles.json", json.encodeToString(s.articles)); "sources" -> platform.write("sources.json", json.encodeToString(s.sources))
            "settings" -> platform.write("settings.json", json.encodeToString(s.settings)); "cards" -> platform.write("cards.json", json.encodeToString(s.cards))
            "digests" -> platform.write("digests.json", json.encodeToString(s.digests)); "briefs" -> platform.write("briefs.json", json.encodeToString(s.briefs))
            "ratings" -> platform.write("ratings.json", json.encodeToString(s.ratings))
        } }
    }
    suspend fun ready() = loading.join()

    fun settings(change: (Settings) -> Settings) {
        val before = _state.value.settings
        _state.update { s ->
            val new = change(s.settings)
            // Ratings and briefings made for other interests no longer apply
            if (new.interests == s.settings.interests) s.copy(settings = new, aiError = null) else s.copy(settings = new, aiError = null, ratings = emptyMap(), briefs = emptyMap())
        }
        if (before.interests != _state.value.settings.interests) save("ratings", "briefs")
        _state.update { it.copy(aiReady = ai.ready) }
        if (before.refreshMinutes != _state.value.settings.refreshMinutes) platform.scheduleRefresh(_state.value.settings.refreshMinutes)
        triedCards = emptySet(); save("settings")
    }
    fun setKey(provider: String, key: String) { platform.setSecret("key_$provider", key.trim()); triedCards = emptySet(); _state.update { it.copy(aiReady = ai.ready, aiError = null) } }
    fun hasKey(provider: String) = !platform.getSecret("key_$provider").isNullOrBlank()

    fun editSource(id: String, change: (Source) -> Source) { _state.update { s -> s.copy(sources = s.sources.map { if (it.id == id) change(it) else it }) }; save("sources") }
    fun addSource(c: Candidate) {
        val src = Source("u_" + hashId(c.feedUrl), c.name, c.feedUrl, c.lang)
        if (_state.value.sources.any { it.feedUrl == src.feedUrl }) return
        _state.update { it.copy(sources = it.sources + src) }; save("sources"); scope.launch { refresh(only = src.id) }
    }
    fun removeSource(id: String) { _state.update { s -> s.copy(sources = s.sources.filter { it.id != id }, articles = s.articles.filter { it.sourceId != id || it.saved }) }; save("sources", "articles") }

    private fun edit(id: String, change: (Article) -> Article) { _state.update { s -> s.copy(articles = s.articles.map { if (it.id == id) change(it) else it }) }; save("articles") }
    fun markRead(id: String) { if (_state.value.articles.any { it.id == id && !it.read }) edit(id) { it.copy(read = true) } }
    fun toggleSaved(id: String) = edit(id) { it.copy(saved = !it.saved) }
    fun article(id: String) = _state.value.articles.firstOrNull { it.id == id }

    /** Fetches every enabled feed, groups the results into stories, and returns what deserves a notification. */
    suspend fun refresh(only: String? = null): List<Alert> {
        ready()
        return refreshLock.withLock {
            val before = _state.value; val targets = before.sources.filter { if (only != null) it.id == only else it.enabled }
            _state.update { it.copy(refreshing = true, progress = 0f) }
            try {
                val now = platform.now(); val gate = Semaphore(8); val fails = HashMap<String, String>(); val done = MutableStateFlow(0)
                val results = coroutineScope { targets.map { src -> async {
                    val r = gate.withPermit { try { Result.success(FeedParser.parse(Net.get(src.feedUrl), src.feedUrl, 25)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) } }
                    val d = done.updateAndGet { it + 1 }; _state.update { it.copy(progress = d / targets.size.toFloat()) }; src to r
                } }.awaitAll() }
                val known = before.articles.associateBy { it.id }; val fresh = LinkedHashMap<String, Article>()
                for ((src, r) in results) r.onFailure { fails[src.id] = it.message?.take(120) ?: "Error" }.onSuccess { f ->
                    f.items.forEach { i ->
                        val id = hashId(canonical(i.url)); if (id in known || id in fresh) return@forEach
                        val at = (i.published ?: now).coerceAtMost(now); if (now - at > 21 * DAY) return@forEach
                        val a = Article(id, src.id, i.publisher.ifBlank { src.name }, i.title, i.url, i.excerpt, i.image, at,
                            if (isArabic(i.title)) "ar" else if (src.lang == "ar" && isArabic(i.excerpt)) "ar" else "en", classify(i.title, i.excerpt, SOURCE_TOPIC[src.id]), author = i.author)
                        fresh[id] = a
                        if (i.html.length > 1500) platform.write("body_$id.json", json.encodeToString(Body(runCatching { Extractor.fragment(i.html, i.url) }.getOrDefault(emptyList()), i.html.length > 4000)))
                    }
                }
                // Merge into the live list, since the user may have read or saved something meanwhile
                _state.update { s ->
                    val merged = (s.articles + fresh.values).distinctBy { it.id }.sortedByDescending { it.published }
                    var n = 0; val kept = merged.filter { it.saved || (now - it.published < 21 * DAY && n++ < 1500) }
                    s.copy(articles = cluster(kept), failures = if (only == null) fails else s.failures - only + fails, lastRefresh = if (results.any { it.second.isSuccess }) now else s.lastRefresh)
                }
                platform.write("last", _state.value.lastRefresh.toString()); save("articles"); prune()
                val s = _state.value; val ids = fresh.keys
                val alerts = if (before.lastRefresh == 0L || only != null) emptyList() else alertsFor(s.articles.filter { it.id in ids }, s.articles, s.sources, s.settings, now)
                scope.launch { fillImages() }
                alerts
            } finally { _state.update { it.copy(refreshing = false) } }
        }
    }
    private fun prune() {
        val ids = _state.value.articles.map { it.id }.toSet()
        platform.files().filter { it.startsWith("body_") }.forEach { f -> if (f.removePrefix("body_").substringBefore('.').substringBefore('_') !in ids) platform.delete(f) }
        _state.update { s -> s.copy(cards = s.cards.filterKeys { it.substringBefore(':') in ids }, digests = s.digests.filterKeys { it.substringBefore(':') in ids }, briefs = s.briefs.filterValues { platform.now() - it.at < 3 * DAY }, ratings = s.ratings.filterKeys { it in ids }) }
        save("cards", "digests", "briefs", "ratings")
    }

    /** Many feeds leave out pictures. Look up the page's own preview image for the newest stories. */
    private suspend fun fillImages() {
        val need = _state.value.articles.filter { it.image == null && !it.imageChecked && "news.google.com" !in it.url }.take(60); if (need.isEmpty()) return
        val gate = Semaphore(5)
        need.chunked(15).forEach { batch ->
            val got = coroutineScope { batch.map { a -> async { gate.withPermit { a.id to withTimeoutOrNull(12_000) { runCatching { Extractor.ogImage(Net.get(a.url), a.url) }.getOrNull() } } } }.awaitAll() }.toMap()
            _state.update { s -> s.copy(articles = s.articles.map { if (it.id in got) it.copy(image = it.image ?: got[it.id], imageChecked = true) else it }) }
        }
        save("articles")
    }

    /** The full article: cached copy first, then the web page, then whatever the feed supplied. */
    suspend fun body(a: Article): Body = bodyGuard.withLock { bodyLocks.getOrPut(a.id) { scope.async { fetchBody(a) } } }.let { d ->
        val b = d.await(); if (!b.full) bodyGuard.withLock { bodyLocks.remove(a.id) }; b
    }
    private suspend fun fetchBody(a: Article): Body {
        val cached = platform.read("body_${a.id}.json")?.let { runCatching { json.decodeFromString<Body>(it) }.getOrNull() }
        if (cached?.full == true && cached.blocks.isNotEmpty()) return cached
        val fallback = cached ?: Body(if (a.excerpt.isBlank()) emptyList() else listOf(Block("p", a.excerpt)), false)
        if ("news.google.com" in a.url) return fallback
        val (blocks, img) = try { Extractor.page(Net.get(a.url), a.url) } catch (e: CancellationException) { throw e } catch (e: Exception) { return fallback }
        if (a.image == null && img != null) edit(a.id) { it.copy(image = img) }
        fun size(b: List<Block>) = b.sumOf { it.text.length }
        if (size(blocks) < maxOf(400, size(fallback.blocks))) return fallback
        return Body(blocks, true).also { platform.write("body_${a.id}.json", json.encodeToString(it)) }
    }
    private suspend fun text(a: Article) = body(a).blocks.filter { it.type != "img" }.joinToString("\n") { it.text }.ifBlank { a.excerpt }

    suspend fun digest(a: Article, lang: String): Digest {
        _state.value.digests["${a.id}:$lang"]?.let { return it }
        val d = ai.digest(a.title, text(a), lang); _state.update { it.copy(digests = it.digests + ("${a.id}:$lang" to d)) }; save("digests"); return d
    }
    suspend fun ask(a: Article, q: String, lang: String) = ai.ask(a.title, text(a), q, lang)

    suspend fun translated(a: Article, lang: String): List<Block> {
        val file = "body_${a.id}_$lang.json"; platform.read(file)?.let { runCatching { return json.decodeFromString<Body>(it).blocks } }
        val blocks = body(a).blocks; val idx = blocks.indices.filter { blocks[it].type !in setOf("img", "code") && blocks[it].text.isNotBlank() }
        val groups = mutableListOf(mutableListOf<Int>()); var size = 0
        idx.forEach { i -> if (size > 5000) { groups += mutableListOf<Int>(); size = 0 }; groups.last() += i; size += blocks[i].text.length }
        val gate = Semaphore(3)
        val done = coroutineScope { groups.filter { it.isNotEmpty() }.map { g -> async { gate.withPermit { g.zip(ai.translate(g.map { blocks[it].text }, lang)) } } }.awaitAll() }.flatten().toMap()
        val out = blocks.mapIndexed { i, b -> done[i]?.let { b.copy(text = it) } ?: b }
        platform.write(file, json.encodeToString(Body(out, true))); return out
    }

    /** Translates headlines in batches as they come on screen. Each headline is only ever sent once. */
    suspend fun translateCards(visible: List<Article>, lang: String) {
        // One headline at a time on the phone, so each shows up as soon as it is done
        do { val more = translateSome(visible, lang) } while (more && ai.onDevice)
    }
    private suspend fun translateSome(visible: List<Article>, lang: String): Boolean {
        val s = _state.value; if (!s.aiReady || !s.settings.autoTranslate) return false
        cardLock.withLock {
            val need = visible.filter { it.lang != lang && "${it.id}:$lang" !in _state.value.cards && "${it.id}:$lang" !in triedCards }.take(if (ai.onDevice) 1 else 12); if (need.isEmpty()) return false
            triedCards = triedCards + need.map { "${it.id}:$lang" }
            try {
                val got = ai.cards(need, lang); _state.update { st -> st.copy(cards = st.cards + got.mapKeys { "${it.key}:$lang" }, aiError = null) }; save("cards")
            } catch (e: CancellationException) { triedCards = triedCards - need.map { "${it.id}:$lang" }.toSet(); throw e } catch (e: Exception) { _state.update { it.copy(aiError = e.message) }; return false }
        }
        return true
    }

    /** Rates the main recent stories against the reader's interests. Each story is rated once, and only while the app is open. */
    suspend fun rate() {
        ready(); if (!_state.value.personal) return
        rateLock.withLock {
            val st = _state.value; val mine = st.settings.interests; val now = platform.now(); if (!st.personal) return
            val need = filterStories(st, FeedState().apply { sort = "covered" }, now).filter { now - it.all.first().published < 3 * DAY }.take(if (ai.onDevice) 24 else 120)
                .filter { s -> s.all.none { it.read || it.id in st.ratings } }.map { it.lead }
            if (need.isEmpty()) return
            _state.update { it.copy(rating = true) }
            try {
                for (batch in need.chunked(if (ai.onDevice) 6 else 40)) {
                    val got = ai.rate(batch, mine); if (_state.value.settings.interests != mine) return
                    _state.update { s -> if (s.settings.interests == mine) s.copy(ratings = s.ratings + got, aiError = null) else s }; save("ratings")
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { _state.update { it.copy(aiError = e.message) } } finally { _state.update { it.copy(rating = false) } }
        }
    }

    suspend fun brief(stories: List<Story>, lang: String, force: Boolean = false): Brief {
        val old = _state.value.briefs[lang]; if (!force && old != null && platform.now() - old.at < 6 * 3600_000L) return old
        val b = ai.brief(stories, lang, platform.now()); _state.update { it.copy(briefs = it.briefs + (lang to b)) }; save("briefs"); return b
    }
    suspend fun backup(): String {
        ready(); val s = _state.value; val saved = s.articles.filter { it.saved }
        return encodeBackup(Backup(settings = s.settings, sources = s.sources, saved = saved, bodies = saved.mapNotNull { a -> load<Body>("body_${a.id}")?.let { a.id to it } }.toMap()))
    }
    /** Adds a backup to what is already here. Nothing on this device is removed. Returns how many saved stories it held, or null if the file is not a backup. */
    suspend fun restore(text: String): Int? {
        ready(); val b = decodeBackup(text) ?: return null
        // Waits for a running refresh, which would otherwise overwrite part of this
        refreshLock.withLock {
            b.bodies.forEach { (id, body) -> if (platform.read("body_$id.json") == null) platform.write("body_$id.json", json.encodeToString(body)) }
            _state.update { s ->
                val old = b.sources.associateBy { it.id }; val urls = s.sources.map { it.feedUrl }.toSet(); val ids = s.sources.map { it.id }.toSet()
                val sources = s.sources.map { x -> old[x.id]?.let { x.copy(enabled = it.enabled, notify = it.notify) } ?: x } + b.sources.filter { !it.builtIn && it.id !in ids && it.feedUrl !in urls }.distinctBy { it.feedUrl }.map { it.copy(group = "Custom") }
                val saved = b.saved.associateBy { it.id }; val have = s.articles.map { it.id }.toSet()
                s.copy(sources = sources, articles = cluster((s.articles.map { if (it.id in saved) it.copy(saved = true) else it } + saved.values.filter { it.id !in have }).sortedByDescending { it.published }))
            }
        }
        settings { now -> b.settings.copy(
            provider = if (b.settings.provider == "local" && platform.local == null) now.provider else b.settings.provider,
            // A key saved here must not start going to an address that came from a file
            baseUrl = if (hasKey("openai")) now.baseUrl else b.settings.baseUrl) }
        save("sources", "articles"); flush(); return b.saved.size
    }
    companion object { const val DAY = 86_400_000L }
}
