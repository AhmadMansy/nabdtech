package app.nabd

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.*

@Composable fun ReaderScreen(repo: Repo, id: String, nav: Nav) {
    val st by repo.state.collectAsState(); val lang = LocalLang.current; val now = rememberNow(repo); val scope = rememberCoroutineScope()
    val a = st.articles.firstOrNull { it.id == id }
    if (a == null) { if (st.loaded) Column { IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Back", "رجوع")) }; Empty(t("This story has expired", "انتهت صلاحية هذا الخبر"), t("Older stories are cleared after three weeks unless you save them.", "تُحذف الأخبار القديمة بعد ثلاثة أسابيع ما لم تحفظها.")) }; return }
    var body by remember(id) { mutableStateOf<Body?>(null) }; var translated by remember(id, lang) { mutableStateOf<List<Block>?>(null) }
    var wantTranslation by remember(id, lang) { mutableStateOf(false) }; var trError by remember(id, lang) { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(id) { repo.markRead(id); body = repo.body(a) }
    LaunchedEffect(id, wantTranslation) { if (wantTranslation && translated == null) try { trError = null; translated = repo.translated(a, lang) } catch (e: CancellationException) { throw e } catch (e: Exception) { trError = e.message; wantTranslation = false } }
    val coverage = remember(st.articles, a.cluster) { st.articles.filter { it.cluster == a.cluster && it.id != id && it.sourceName != a.sourceName }.distinctBy { it.sourceName } }
    val similar by produceState(emptyList<Article>(), id, st.articles.size) { value = withContext(Dispatchers.Default) { related(a, st.articles) } }
    val text = textFor(st, a, lang); val following = st.settings.stories.any { it.title == a.title }; val setup = { nav.stack.clear(); nav.tab = Tab.Settings }
    val progress by remember { derivedStateOf { val i = list.layoutInfo; if (i.totalItemsCount == 0) 0f else ((i.visibleItemsInfo.lastOrNull()?.index ?: 0) + 1f) / i.totalItemsCount } }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl; val bar = MaterialTheme.colorScheme.primary

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).drawBehind { val w = size.width * progress; drawRect(bar, Offset(if (rtl) size.width - w else 0f, size.height - 2.dp.toPx()), Size(w, 2.dp.toPx())) }, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("Back", "رجوع")) }; Spacer(Modifier.weight(1f))
            IconButton({ repo.settings { s -> s.copy(stories = if (following) s.stories.filter { it.title != a.title } else s.stories + StoryFollow(a.title, repo.platform.now())) } }) {
                Icon(if (following) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationAdd, if (following) t("Stop following story", "إلغاء متابعة القصة") else t("Follow this story", "تابع هذه القصة"), tint = if (following) bar else LocalContentColor.current) }
            SaveButton(a, LocalContentColor.current) { repo.toggleSaved(id) }
            IconButton({ repo.platform.share(a.title, a.url) }) { Icon(Icons.Rounded.Share, t("Share", "مشاركة")) }
            IconButton({ repo.platform.openUrl(a.url) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, t("Open original", "فتح الأصل")) }
        }
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                @Composable fun col(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 20.dp), content = content)
                item("img") { Art(a, Modifier.widthIn(max = 760.dp).fillMaxWidth().aspectRatio(16 / 9f).shared("img_$id")) }
                item("title") { col {
                    Spacer(Modifier.height(18.dp)); Text(text.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium.forText(text.title)); Spacer(Modifier.height(10.dp)); Meta(a, outlets(coverage + a), now)
                    if (a.author.isNotBlank() && a.author != a.sourceName) Text(a.author, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { a.topics.mapNotNull(::topic).forEach { tp -> Pill(t(tp.en, tp.ar), false, Color(tp.color)) { nav.feed.topic = tp.id; nav.stack.clear(); nav.tab = Tab.Feed } } }
                } }
                item("sum") { col { Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) { Box(Modifier.padding(16.dp)) { Summary(repo, a, st.settings.autoSummary, setup) } } } }
                if (a.lang != lang && st.aiReady) item("tr") { col {
                    TextButton({ wantTranslation = !wantTranslation }, Modifier.padding(top = 8.dp)) { Icon(Icons.Rounded.Translate, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (wantTranslation) t("Show original", "عرض الأصل") else t("Translate full article", "ترجمة المقال كاملاً")) }
                    if (wantTranslation && translated == null) PulseLine(Modifier.fillMaxWidth().height(32.dp), true); trError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                } }
                val b = body
                if (b == null) item("load") { col { Spacer(Modifier.height(28.dp)); PulseLine(Modifier.fillMaxWidth().height(44.dp), true) } }
                else {
                    val blocks = (if (wantTranslation) translated else null) ?: b.blocks
                    val shown = blocks.filterIndexed { i, x -> !(x.type == "img" && i < 3 && a.image != null) && !(i < 2 && x.type == "h" && x.text == a.title) }
                    items(shown.size) { i -> col { BlockView(shown[i]) } }
                    if (!b.full) item("partial") { col { Spacer(Modifier.height(16.dp)); Text(t("This site only shares a preview here. Open the original to read the rest.", "يشارك هذا الموقع معاينة فقط. افتح الأصل لقراءة الباقي."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall); Button({ repo.platform.openUrl(a.url) }, Modifier.padding(top = 10.dp)) { Text(t("Open original", "فتح الأصل")) } } }
                }
                if (st.aiReady) item("ask") { col { AskBox(repo, a, scope) } }
                if (coverage.isNotEmpty()) { item("ch") { col { Section(t("Same story, other sources", "القصة نفسها في مصادر أخرى")) } }; items(coverage, { "c" + it.id }) { c -> col { MiniRow(c, textFor(st, c, lang), now) { nav.open(c.id) } } } }
                if (similar.isNotEmpty()) { item("rh") { col { Section(t("Related news", "أخبار ذات صلة")) } }; items(similar, { "r" + it.id }) { c -> col { MiniRow(c, textFor(st, c, lang), now) { nav.open(c.id) } } } }
            }
        }
    }
}

@Composable fun MiniRow(a: Article, text: CardText, now: Long, onOpen: () -> Unit) = Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onOpen).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Art(a, Modifier.size(84.dp, 64.dp).clip(MaterialTheme.shapes.small)); Column(Modifier.weight(1f)) { Text(text.title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall.forText(text.title), maxLines = 3, overflow = TextOverflow.Ellipsis); Meta(a, 1, now) }
}

@Composable private fun BlockView(b: Block) { val type = MaterialTheme.typography; val full = Modifier.fillMaxWidth()
    when (b.type) {
        "h" -> Text(b.text, full.padding(top = 26.dp), style = type.titleLarge.forText(b.text))
        "img" -> AsyncImage(b.url, b.text.ifBlank { null }, full.padding(top = 18.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.FillWidth)
        "quote" -> { val c = MaterialTheme.colorScheme.secondary; val rtl = isArabic(b.text); CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) { Text(b.text, full.padding(top = 18.dp).drawBehind { drawRect(c, Offset(if (rtl) size.width - 3.dp.toPx() else 0f, 0f), Size(3.dp.toPx(), size.height)) }.padding(start = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = type.bodyLarge) } }
        "code" -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Text(b.text, full.padding(top = 18.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small).horizontalScroll(rememberScrollState()).padding(14.dp), style = type.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr), softWrap = false) }
        "li" -> CompositionLocalProvider(LocalLayoutDirection provides if (isArabic(b.text)) LayoutDirection.Rtl else LayoutDirection.Ltr) { Row(full.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Box(Modifier.padding(top = 13.dp).size(5.dp).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)); Text(b.text, Modifier.weight(1f), style = type.bodyLarge) } }
        else -> Text(b.text, full.padding(top = 16.dp), style = type.bodyLarge.forText(b.text))
    }
}

@Composable private fun AskBox(repo: Repo, a: Article, scope: CoroutineScope) {
    var q by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; val log = remember { mutableStateListOf<Pair<String, String>>() }; val lang = LocalLang.current
    fun send() { val x = q.trim(); if (x.isEmpty() || busy) return; q = ""; busy = true; scope.launch { val r = try { repo.ask(a, x, lang) } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "Error" }; log += x to r; busy = false } }
    Section(t("Ask about this article", "اسأل عن هذا المقال"))
    log.forEach { (x, r) -> Text(x, Modifier.fillMaxWidth().padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary); Text(r, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium) }
    if (log.isNotEmpty()) TextButton({ repo.platform.openUrl("https://sanabelapps.com/contact/") }) { Text(t("Report a problem with an answer", "أبلغ عن مشكلة في إجابة"), style = MaterialTheme.typography.labelMedium) }
    if (busy) PulseLine(Modifier.fillMaxWidth().height(32.dp), true)
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text(t("What does this mean for developers?", "ماذا يعني هذا للمطورين؟")) }, shape = MaterialTheme.shapes.medium, singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }), trailingIcon = { IconButton({ send() }, enabled = q.isNotBlank() && !busy) { Icon(Icons.AutoMirrored.Rounded.Send, t("Send", "إرسال")) } })
}
