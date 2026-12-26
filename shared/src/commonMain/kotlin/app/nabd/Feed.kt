package app.nabd

import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.pager.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.absoluteValue

/** Feed choices. Held above the screens so they survive opening an article. */
class FeedState {
    var topic by mutableStateOf<String?>(null); var sort by mutableStateOf("top"); var lang by mutableStateOf("all"); var unread by mutableStateOf(false)
    var group by mutableStateOf("none"); var source by mutableStateOf<String?>(null); var query by mutableStateOf(""); var searching by mutableStateOf(false)
    val grid = LazyStaggeredGridState(); var card by mutableStateOf(0)
    // Stories stay put after being read until the filters change or new ones arrive
    var keep by mutableStateOf(emptySet<String>())
    val filters get() = listOf(lang != "all", unread, group != "none", source != null).count { it }
}

fun filterStories(st: State, f: FeedState, now: Long): List<Story> {
    val s = st.settings; val on = st.sources.filter { it.enabled }.map { it.id }.toSet(); val q = f.query.trim()
    val list = st.articles.filter { a -> (a.sourceId in on) && (f.lang == "all" || a.lang == f.lang) && (f.source == null || a.sourceId == f.source) &&
        (q.isEmpty() || a.title.contains(q, true) || a.excerpt.contains(q, true) || a.sourceName.contains(q, true) || (st.cards["${a.id}:${s.lang}"]?.title?.contains(q, true) == true)) && s.muted.none { matchesKeyword(a, it) } }
    val out = stories(list, now, s, if (st.personal && f.sort != "covered") st.ratings else emptyMap()).filter { x -> (f.topic == null || x.all.any { f.topic in it.topics }) && (!f.unread || x.all.none { it.read } || x.lead.id in f.keep) }
    return if (f.sort == "new") out.sortedByDescending { it.all.first().published } else out.sortedByDescending { it.score }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun FeedScreen(repo: Repo, f: FeedState, nav: Nav, wide: Boolean) {
    val st by repo.state.collectAsState(); val now = rememberNow(repo); val lang = LocalLang.current; var sheet by remember { mutableStateOf(false) }
    val list by produceState<List<Story>?>(null, st.articles, st.sources, st.settings, st.ratings, st.personal, f.topic, f.sort, f.lang, f.unread, f.source, f.query, now / 600_000) {
        if (value != null && f.query.isNotEmpty()) delay(150); value = withContext(Dispatchers.Default) { filterStories(st, f, now) }
    }
    val items = list.orEmpty()
    Column(Modifier.fillMaxSize()) {
        FeedHeader(repo, st, f, nav, now, wide) { sheet = true }
        AnimatedVisibility(st.aiError != null) { Notice(st.aiError.orEmpty()) { nav.tab = Tab.Settings } }
        when {
            list == null || (st.articles.isEmpty() && st.refreshing) || !st.loaded -> Loading(st)
            st.articles.isEmpty() -> Empty(t("No news yet", "لا أخبار بعد"), t("Check your connection, then refresh to collect the latest from your sources.", "تحقق من الاتصال ثم حدّث لجمع آخر الأخبار من مصادرك."), t("Refresh", "تحديث")) { repo.refreshNow() }
            items.isEmpty() -> Empty(t("Nothing matches", "لا نتائج مطابقة"), t("Try another topic or clear your filters.", "جرّب موضوعاً آخر أو امسح عوامل التصفية."), t("Clear filters", "مسح التصفية")) { f.topic = null; f.lang = "all"; f.unread = false; f.source = null; f.query = ""; f.searching = false }
            st.settings.cardsMode -> SwipeCards(repo, st, items, f, nav, now)
            else -> PullToRefreshBox(st.refreshing, { repo.refreshNow() }, Modifier.fillMaxSize()) { Magazine(repo, st, items, f, nav, now, wide) }
        }
    }
    if (sheet) FilterSheet(st, f) { sheet = false }
    // Translate what is on screen, plus a little ahead
    LaunchedEffect(items, lang, st.settings.cardsMode, st.aiReady) {
        if (!st.aiReady) return@LaunchedEffect
        snapshotFlow { if (st.settings.cardsMode) f.card else f.grid.firstVisibleItemIndex }.debounce(350).collectLatest { i -> repo.translateCards(items.drop(maxOf(0, i - 1)).take(14).map { it.lead }, lang) }
    }
}

@Composable private fun Notice(text: String, onClick: () -> Unit) = Surface(onClick, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
    Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

@Composable private fun Loading(st: State) = Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    PulseLine(Modifier.fillMaxWidth(.8f).height(72.dp), true)
    Spacer(Modifier.height(16.dp)); Text(t("Collecting the latest from ${st.sources.count { it.enabled }} sources", "نجمع آخر الأخبار من ${st.sources.count { it.enabled }} مصدراً"), style = MaterialTheme.typography.titleMedium)
    Text("${(st.progress * 100).toInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable private fun FeedHeader(repo: Repo, st: State, f: FeedState, nav: Nav, now: Long, wide: Boolean, onFilter: () -> Unit) {
    val cards = st.settings.cardsMode
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(f.searching, Modifier.weight(1f)) { search ->
                if (search) OutlinedTextField(f.query, { f.query = it }, Modifier.fillMaxWidth(), placeholder = { Text(t("Search your news", "ابحث في أخبارك")) }, singleLine = true, shape = MaterialTheme.shapes.medium,
                    trailingIcon = { IconButton({ f.query = ""; f.searching = false }) { Icon(Icons.Rounded.Close, t("Close search", "إغلاق البحث")) } })
                else Row(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = !st.refreshing, onClickLabel = t("Refresh", "تحديث")) { repo.refreshNow() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // The full name always stays on one line: on narrow phones or with large text, the time moves below it.
                    BoxWithConstraints(Modifier.weight(1f)) {
                        val title = @Composable { Text(t("NabdTech", "نبض التقنية"), style = MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(8.sp, MaterialTheme.typography.headlineMedium.fontSize)) }
                        val time = @Composable { if (st.lastRefresh > 0) Text(ago(st.lastRefresh, now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                        if (maxWidth < 66.dp + 112.dp * LocalDensity.current.fontScale) Column { title(); if (st.refreshing) PulseLine(Modifier.size(52.dp, 14.dp), true, beats = 1) else time() }
                        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { title(); Column { PulseLine(Modifier.size(52.dp, 20.dp), st.refreshing, beats = 1); time() } }
                    }
                }
            }
            if (!f.searching) IconButton({ f.searching = true }) { Icon(Icons.Rounded.Search, t("Search", "بحث")) }
            if (repo.platform.isDesktop) IconButton({ repo.refreshNow() }, enabled = !st.refreshing) { Icon(Icons.Rounded.Refresh, t("Refresh", "تحديث")) }
            IconButton({ repo.settings { it.copy(cardsMode = !it.cardsMode) }; f.card = 0 }) { Icon(if (cards) Icons.Rounded.ViewAgenda else Icons.Rounded.Style, if (cards) t("Magazine view", "عرض المجلة") else t("Swipe cards", "بطاقات التمرير")) }
            IconButton(onFilter) { BadgedBox({ if (f.filters > 0) Badge { Text("${f.filters}") } }) { Icon(Icons.Rounded.Tune, t("Filter and group", "تصفية وتجميع")) } }
            if (!wide) IconButton({ nav.tab = Tab.Settings }) { Icon(Icons.Rounded.Settings, t("Settings", "الإعدادات")) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Pill(t("All", "الكل"), f.topic == null) { f.topic = null; f.card = 0 } }
            items(TOPICS) { tp -> Pill(t(tp.en, tp.ar), f.topic == tp.id, Color(tp.color)) { f.topic = if (f.topic == tp.id) null else tp.id; f.card = 0 } }
        }
    }
}

@Composable private fun Magazine(repo: Repo, st: State, items: List<Story>, f: FeedState, nav: Nav, now: Long, wide: Boolean) {
    val lang = LocalLang.current
    val groups: List<Pair<String?, List<Story>>> = remember(items, f.group, lang) { when (f.group) {
        "topic" -> items.groupBy { it.lead.topics.firstOrNull() }.map { (k, v) -> (topic(k.orEmpty())?.let { if (lang == "ar") it.ar else it.en } ?: if (lang == "ar") "أخرى" else "Everything else") to v }
        "source" -> items.groupBy { it.lead.sourceName }.map { it.key to it.value }.sortedByDescending { it.second.size }
        "day" -> items.groupBy { (now - it.all.first().published) / Repo.DAY }.toList().sortedBy { it.first }.map { (d, v) -> (when (d) { 0L -> if (lang == "ar") "آخر 24 ساعة" else "Last 24 hours"; 1L -> if (lang == "ar") "أمس" else "A day ago"; else -> if (lang == "ar") "قبل $d أيام" else "$d days ago" }) to v }
        else -> listOf(null to items)
    } }
    LazyVerticalStaggeredGrid(if (wide) StaggeredGridCells.Adaptive(330.dp) else StaggeredGridCells.Fixed(1), Modifier.fillMaxSize(), f.grid, PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalItemSpacing = 12.dp, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        groups.forEach { (name, list) ->
            if (name != null) item("h_$name", span = StaggeredGridItemSpan.FullLine) { Section(name, t("${list.size} stories", "${list.size} خبراً")) }
            itemsIndexed(list, { _, s -> s.lead.cluster }, { i, _ -> if (i % 6 == 0) 0 else 1 }) { i, s ->
                val text = textFor(st, s.lead, lang)
                Box(Modifier.animateItem()) {
                    if (i % 6 == 0) HeroCard(s, text, now, if (i == 0 && name == null) 340.dp else 260.dp) { nav.open(s.lead.id) }
                    else StoryRow(s, text, now, { nav.open(s.lead.id) }, { repo.toggleSaved(s.lead.id) }) { Summary(repo, s.lead, st.settings.autoSummary, { nav.tab = Tab.Settings }, compact = true) }
                }
            }
        }
    }
}

@Composable private fun SwipeCards(repo: Repo, st: State, items: List<Story>, f: FeedState, nav: Nav, now: Long) {
    val lang = LocalLang.current; val pager = rememberPagerState(f.card.coerceIn(0, items.lastIndex)) { items.size }
    LaunchedEffect(f.topic) { if (f.card == 0) pager.scrollToPage(0) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { f.card = it } }
    LaunchedEffect(pager.settledPage, items) { val a = items.getOrNull(pager.settledPage)?.lead ?: return@LaunchedEffect; delay(1500); f.keep = f.keep + a.id; repo.markRead(a.id) }
    VerticalPager(pager, Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp), pageSpacing = 12.dp, key = { items[it].lead.cluster }) { p ->
        val s = items[p]; val a = s.lead; val text = textFor(st, a, lang)
        Surface(Modifier.fillMaxSize().graphicsLayer { val o = ((pager.currentPage - p) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f); scaleX = 1 - .06f * o; scaleY = 1 - .06f * o; alpha = 1 - .35f * o }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.clickable { nav.open(a.id) }) {
                val off = (pager.currentPage - p) + pager.currentPageOffsetFraction
                Box(Modifier.fillMaxWidth().weight(.4f).clip(MaterialTheme.shapes.large)) { Art(a, Modifier.fillMaxSize().shared("img_${a.id}").graphicsLayer { translationY = off * size.height * .25f; scaleX = 1.12f; scaleY = 1.12f }) }
                Column(Modifier.weight(.6f).padding(18.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Meta(a, s.sources, now, forYou = s.forYou); Text(text.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall.forText(text.title))
                        Summary(repo, a, st.settings.autoSummary && pager.settledPage == p, { nav.tab = Tab.Settings }, compact = true)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button({ nav.open(a.id) }) { Text(t("Read in full", "اقرأ كاملاً")) }; Spacer(Modifier.weight(1f))
                        SaveButton(a) { repo.toggleSaved(a.id) }; IconButton({ repo.platform.share(a.title, a.url) }) { Icon(Icons.Rounded.Share, t("Share", "مشاركة")) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable private fun FilterSheet(st: State, f: FeedState, close: () -> Unit) = ModalBottomSheet(close) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        @Composable fun row(title: String, opts: List<Pair<String, String>>, sel: String, set: (String) -> Unit) { Text(title, Modifier.padding(top = 14.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { opts.forEach { (id, n) -> Pill(n, sel == id) { set(id) } } } }
        row(t("Order", "الترتيب"), if (st.personal) listOf("top" to t("For you", "لك"), "covered" to t("Top stories", "الأهم"), "new" to t("Newest first", "الأحدث")) else listOf("top" to t("Top stories", "الأهم"), "new" to t("Newest first", "الأحدث")), if (!st.personal && f.sort == "covered") "top" else f.sort) { f.sort = it }
        row(t("Group by", "التجميع حسب"), listOf("none" to t("No groups", "بلا تجميع"), "topic" to t("Topic", "الموضوع"), "source" to t("Source", "المصدر"), "day" to t("Day", "اليوم")), f.group) { f.group = it }
        row(t("Article language", "لغة المقال"), listOf("all" to t("Both", "الكل"), "en" to "English", "ar" to "العربية"), f.lang) { f.lang = it }
        row(t("Show", "عرض"), listOf("all" to t("Everything", "الكل"), "unread" to t("Unread only", "غير المقروء")), if (f.unread) "unread" else "all") { f.unread = it == "unread" }
        row(t("Source", "المصدر"), listOf("" to t("All sources", "كل المصادر")) + st.sources.filter { it.enabled }.map { it.id to it.name }, f.source.orEmpty()) { f.source = it.ifEmpty { null } }
    }
}

@Composable fun rememberNow(repo: Repo): Long { var n by remember { mutableStateOf(repo.platform.now()) }; val last = repo.state.collectAsState().value.lastRefresh; LaunchedEffect(last) { while (true) { n = repo.platform.now(); delay(60_000) } }; return n }
fun Repo.refreshNow() { if (!state.value.refreshing) scope.launchSafe { val alerts = refresh(); if (platform.isDesktop && alerts.isNotEmpty()) platform.notify(alerts, state.value.settings.lang) } }
fun CoroutineScope.launchSafe(block: suspend () -> Unit) = launch {
    try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { println("Background task failed: ${e.message}") }
}
