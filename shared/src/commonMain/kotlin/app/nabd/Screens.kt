package app.nabd

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable private fun Page(title: String, note: String? = null, content: LazyListScope.() -> Unit) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item { Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) { Text(title, style = MaterialTheme.typography.headlineMedium); if (note != null) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) } }
    content()
}
private val W get() = Modifier.widthIn(max = 760.dp).fillMaxWidth()

@Composable fun BriefScreen(repo: Repo, nav: Nav) {
    val st by repo.state.collectAsState(); val lang = LocalLang.current; val now = rememberNow(repo); val scope = rememberCoroutineScope(); val brief = st.briefs[lang]
    val top by produceState<List<Story>?>(null, st.articles, st.settings, st.ratings, st.personal) { value = withContext(Dispatchers.Default) { mainStories(st, now) } }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }
    fun make(force: Boolean) { if (top.isNullOrEmpty() || busy) return; busy = true; error = null; scope.launch { try {
        // An online service rates new stories in seconds, so wait for it. The phone's own model is too slow for that.
        if (!repo.ai.onDevice) repo.rate()
        repo.brief(withContext(Dispatchers.Default) { mainStories(repo.state.value, repo.platform.now()) }, lang, force) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message } finally { busy = false } } }
    LaunchedEffect(st.aiReady, lang, top != null, st.settings.interests) { if (st.aiReady && st.settings.autoSummary) make(false) }
    Page(t("Today in tech", "التقنية اليوم"), if (st.personal) t("Picked for your interests and by how many sources cover them", "مختارة حسب اهتماماتك وعدد المصادر التي نشرتها") else t("The stories most of your sources are covering", "أكثر القصص تداولاً بين مصادرك")) {
        if (busy) item { PulseLine(W.height(56.dp), true) }
        error?.let { e -> item { Text(e, W, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
        if (brief != null) {
            item { Text(brief.intro, W.padding(vertical = 8.dp), style = MaterialTheme.typography.titleLarge) }
            itemsIndexed(brief.items) { i, b -> BriefRow(i, st.articles.firstOrNull { it.id == b.id }, b.headline, b.line) { nav.open(b.id) } }
            item { Row(W, verticalAlignment = Alignment.CenterVertically) { Text(t("Written ${ago(brief.at, now)} ago", "كُتب ${ago(brief.at, now)}"), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium); TextButton({ make(true) }, enabled = !busy && st.aiReady) { Text(t("Rewrite now", "أعد الكتابة")) } } }
        } else if (!busy) {
            itemsIndexed(top.orEmpty()) { i, s -> val x = textFor(st, s.lead, lang); BriefRow(i, s.lead, x.title, clip(x.excerpt, 170)) { nav.open(s.lead.id) } }
            if (top?.isEmpty() == true) item { Empty(t("Nothing to brief yet", "لا يوجد موجز بعد"), t("Refresh the feed and your briefing will appear here.", "حدّث الأخبار وسيظهر موجزك هنا.")) }
            else if (st.aiReady) item { Button({ make(true) }) { Text(t("Write my briefing", "اكتب موجزي")) } }
        }
    }
}
private fun mainStories(st: State, now: Long) = filterStories(st, FeedState(), now).filter { now - it.all.first().published < 36 * 3600_000L }.take(9)
@Composable private fun BriefRow(i: Int, a: Article?, title: String, line: String, open: () -> Unit) = Row(W.clickable(enabled = a != null, onClick = open).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Text("${i + 1}", Modifier.width(26.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineMedium)
    Column(Modifier.weight(1f)) { Text(title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium.forText(title)); if (line.isNotBlank()) Text(line, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
    if (a != null) Art(a, Modifier.size(72.dp).clipSmall())
}
@Composable private fun Modifier.clipSmall() = this.then(Modifier.graphicsClip(MaterialTheme.shapes.small))

@OptIn(ExperimentalLayoutApi::class)
@Composable fun FollowingScreen(repo: Repo, nav: Nav) {
    val st by repo.state.collectAsState(); val s = st.settings; val lang = LocalLang.current; val now = rememberNow(repo)
    val hits by produceState(emptyList<Article>(), st.articles, s) { value = withContext(Dispatchers.Default) {
        val sim = Similarity(st.articles); st.articles.filter { a -> s.keywords.any { matchesKeyword(a, it) } || a.topics.any { it in s.topicAlerts } || s.stories.any { followsStory(a, it, sim) } || st.sources.any { it.notify && it.id == a.sourceId } }.distinctBy { it.cluster }.take(40) } }
    Page(t("Following", "المتابعة"), t("You get a notification when something new matches", "يصلك إشعار عند ظهور خبر جديد مطابق")) {
        item { Column(W) { Section(t("Words and names", "كلمات وأسماء"), t("A product, company or person, in English or Arabic", "منتج أو شركة أو شخص، بالعربية أو الإنجليزية")); WordList(s.keywords, t("Claude, Kotlin, Nvidia", "كلود، كوتلن، إنفيديا")) { v -> repo.settings { it.copy(keywords = v) } } } }
        item { Column(W) { Section(t("Topics", "مواضيع")); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { TOPICS.forEach { tp -> val on = tp.id in s.topicAlerts; Pill(t(tp.en, tp.ar), on, Color(tp.color)) { repo.settings { it.copy(topicAlerts = if (on) it.topicAlerts - tp.id else it.topicAlerts + tp.id) } } } } } }
        if (s.stories.isNotEmpty()) item { Column(W) { Section(t("Stories", "قصص")); s.stories.forEach { f -> Row(verticalAlignment = Alignment.CenterVertically) { Text(f.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); IconButton({ repo.settings { it.copy(stories = it.stories - f) } }) { Icon(Icons.Rounded.Close, t("Stop following", "إلغاء المتابعة")) } } } } }
        item { Column(W) { Interests(repo, st) { nav.tab = Tab.Settings } } }
        item { Column(W) { Section(t("Hide stories containing", "إخفاء الأخبار التي تحتوي على")); WordList(s.muted, t("crypto, deals", "عملات رقمية، عروض")) { v -> repo.settings { it.copy(muted = v) } } } }
        item { Section(t("Matching now", "مطابق الآن"), modifier = W) }
        if (hits.isEmpty()) item { Text(t("Nothing yet. Add a word or pick a topic above.", "لا شيء بعد. أضف كلمة أو اختر موضوعاً أعلاه."), W, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        items(hits, { it.id }) { a -> Box(W) { MiniRow(a, textFor(st, a, lang), now) { nav.open(a.id) } } }
    }
}
@Composable private fun Interests(repo: Repo, st: State, setup: () -> Unit) {
    val saved = st.settings.interests; var text by rememberSaveable(saved) { mutableStateOf(saved) }
    Section(t("Your interests", "اهتماماتك"), t("Describe what you like and what bores you. AI moves matching stories up in News and Today. This doesn't send notifications.", "صف ما يعجبك وما لا يهمك. يرفع الذكاء الاصطناعي الأخبار المطابقة في الأخبار واليوم، دون إرسال إشعارات."))
    OutlinedTextField(text, { text = it.take(500) }, Modifier.fillMaxWidth(), placeholder = { Text(t("I build Android apps and like small AI models. Less about funding and gadgets.", "أطوّر تطبيقات أندرويد وتهمني نماذج الذكاء الاصطناعي الصغيرة. قلّل أخبار التمويل والأجهزة.")) }, minLines = 2, maxLines = 6, shape = MaterialTheme.shapes.medium)
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Button({ val v = text.trim(); text = v; repo.settings { it.copy(interests = v) } }, enabled = text.trim() != saved) { Text(t("Save", "حفظ")) }
        if (saved.isNotEmpty()) TextButton({ text = ""; repo.settings { it.copy(interests = "") } }) { Text(t("Clear", "مسح")) }
        if (!st.aiReady) TextButton(setup) { Text(t("Set up AI", "إعداد الذكاء الاصطناعي")) }
    }
    Text(when {
        !st.aiReady -> t("This needs an AI service, which is off or not set up yet.", "يحتاج هذا إلى خدمة ذكاء اصطناعي، وهي متوقفة أو غير مُعدّة بعد.")
        st.rating -> t("Rating your stories…", "جارٍ تقييم أخبارك…")
        st.settings.provider == "local" -> t("Rated on this phone. Nothing leaves the device.", "يتم التقييم على هذا الهاتف، ولا يغادره شيء.")
        else -> t("This text, headlines and opening lines are sent to your AI service, which bills your account.", "يُرسل هذا النص مع العناوين والأسطر الأولى إلى خدمة الذكاء الاصطناعي، وتُحسب التكلفة على حسابك.")
    }, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    st.aiError?.let { Text(it, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun WordList(words: List<String>, hint: String, set: (List<String>) -> Unit) {
    var q by remember { mutableStateOf("") }; fun add() { val n = q.split(',', '،').map { it.trim() }.filter { it.length > 1 }; if (n.isNotEmpty()) set((words + n).distinctBy { it.lowercase() }); q = "" }
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text(hint) }, singleLine = true, shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }), trailingIcon = { IconButton({ add() }, enabled = q.isNotBlank()) { Icon(Icons.Rounded.Add, t("Add", "إضافة")) } })
    if (words.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { words.forEach { w -> InputChip(true, { set(words - w) }, { Text(w) }, trailingIcon = { Icon(Icons.Rounded.Close, t("Remove", "إزالة"), Modifier.size(16.dp)) }) } }
}

@Composable fun SavedScreen(repo: Repo, nav: Nav) {
    val st by repo.state.collectAsState(); val lang = LocalLang.current; val now = rememberNow(repo); val saved = st.articles.filter { it.saved }
    Page(t("Saved", "المحفوظات")) {
        if (saved.isEmpty()) item { Empty(t("Nothing saved yet", "لا محفوظات بعد"), t("Tap the bookmark on any story to keep it here for good.", "اضغط علامة الحفظ على أي خبر ليبقى هنا.")) }
        items(saved, { it.id }) { a -> Box(W.animateItem()) { StoryRow(Story(a, listOf(a), 0.0), textFor(st, a, lang), now, { nav.open(a.id) }, { repo.toggleSaved(a.id) }, null) } }
    }
}

@Composable fun SourcesScreen(repo: Repo) {
    val st by repo.state.collectAsState(); val scope = rememberCoroutineScope(); var q by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var found by remember { mutableStateOf<Found?>(null) }
    fun find() { if (q.isBlank() || busy) return; busy = true; found = null; scope.launch { found = try { withContext(Dispatchers.Default) { Discovery.find(q) } } catch (e: CancellationException) { throw e } catch (e: Exception) { Found.None("unreachable") }; busy = false } }
    Page(t("Sources", "المصادر"), t("Turn sources on or off, or add your own", "فعّل المصادر أو أوقفها، أو أضف مصدرك")) {
        item { Column(W.padding(top = 10.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text(t("Add a source", "أضف مصدراً")) }, placeholder = { Text(t("Website, RSS, YouTube, @handle or any words", "موقع أو RSS أو يوتيوب أو @حساب أو كلمات")) }, singleLine = true, shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { find() }), trailingIcon = { IconButton({ find() }, enabled = q.isNotBlank() && !busy) { Icon(Icons.Rounded.Search, t("Find", "بحث")) } })
            Text(t("Also works with r/subreddit, Bluesky, Mastodon and GitHub links.", "يعمل أيضاً مع r/subreddit وروابط بلوسكاي وماستودون وGitHub."), Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (busy) PulseLine(Modifier.fillMaxWidth().height(44.dp), true)
        } }
        when (val f = found) {
            is Found.None -> item { Text(if (f.reason == "nofeed") t("No feed found there. Try the site's RSS link.", "لم نجد خلاصة هناك. جرّب رابط RSS للموقع.") else t("That source didn't answer. Check the address, or try again in a minute.", "لم يستجب هذا المصدر. تحقق من العنوان أو حاول بعد دقيقة."), W, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            is Found.XAccount -> item { Text(if (f.list.isEmpty()) t("X doesn't offer free feeds, and no similar Bluesky account was found for @${f.handle}. You can paste a feed link from an X-to-RSS service instead.", "لا يوفر X خلاصات مجانية، ولم نجد حساباً مشابهاً على بلوسكاي لـ @${f.handle}. يمكنك لصق رابط من خدمة تحوّل X إلى RSS.")
                else t("X doesn't offer free feeds. These Bluesky accounts have similar names; check it's the right person before adding. You can also paste a feed link from an X-to-RSS service.", "لا يوفر X خلاصات مجانية. هذه حسابات بأسماء مشابهة على بلوسكاي؛ تأكد من الشخص قبل الإضافة. يمكنك أيضاً لصق رابط من خدمة تحوّل X إلى RSS."), W, style = MaterialTheme.typography.bodyMedium) }
            else -> Unit
        }
        val options = when (val f = found) { is Found.Ok -> f.list; is Found.XAccount -> f.list; else -> emptyList() }
        items(options) { c -> val added = st.sources.any { it.feedUrl == c.feedUrl }
            Surface(W, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) { Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(c.name, style = MaterialTheme.typography.titleMedium); if (c.note.isNotBlank()) Text(c.note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) }; Button({ repo.addSource(c) }, enabled = !added) { Text(if (added) t("Added", "أُضيف") else t("Add", "إضافة")) } }
                c.samples.forEach { Text(it, Modifier.fillMaxWidth().padding(top = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            } } }
        val mine = st.sources.groupBy { it.group }.toList().sortedBy { if (it.first == "Custom") 0 else 1 }
        mine.forEach { (g, list) ->
            item("g$g") { Section(when (g) { "Custom" -> t("Added by you", "أضفتها أنت"); "Tech" -> t("Tech news", "أخبار التقنية"); "Developers" -> t("Developers", "المطورون"); "Security" -> t("Security", "الأمن"); "AI" -> t("AI", "الذكاء الاصطناعي"); else -> t("Arabic", "العربية") }, modifier = W) }
            items(list, { it.id }) { src -> Row(W, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(src.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); val err = st.failures[src.id]; Text(if (err != null) t("Couldn't update: $err", "تعذر التحديث: $err") else hostOf(src.feedUrl), color = if (err != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                IconButton({ repo.editSource(src.id) { it.copy(notify = !it.notify) } }, enabled = src.enabled) { Icon(if (src.notify) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone, if (src.notify) t("Turn off alerts", "إيقاف التنبيهات") else t("Alert me about every story", "نبهني بكل خبر"), tint = if (src.notify) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                if (!src.builtIn) IconButton({ repo.removeSource(src.id) }) { Icon(Icons.Rounded.DeleteOutline, t("Remove", "إزالة")) }
                Switch(src.enabled, { on -> repo.editSource(src.id) { it.copy(enabled = on) } })
            } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun SettingsScreen(repo: Repo) {
    val st by repo.state.collectAsState(); val s = st.settings; val scope = rememberCoroutineScope(); var models by remember(s.provider) { mutableStateOf<List<String>>(emptyList()) }; var msg by remember(s.provider) { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    @Composable fun choice(opts: List<Pair<String, String>>, sel: String, set: (String) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { opts.forEach { (id, n) -> Pill(n, id == sel) { set(id) } } }
    @Composable fun toggle(title: String, note: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, style = MaterialTheme.typography.bodyMedium); Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }; Switch(on, set) }
    Page(t("Settings", "الإعدادات")) {
        item { Column(W) {
            Section(t("Language", "اللغة")); choice(listOf("en" to "English", "ar" to "العربية"), s.lang) { v -> repo.settings { it.copy(lang = v) } }
            Section(t("Appearance", "المظهر")); choice(listOf("system" to t("Match device", "مثل الجهاز"), "light" to t("Light", "فاتح"), "dark" to t("Dark", "داكن")), s.theme) { v -> repo.settings { it.copy(theme = v) } }
            Section(t("Check for news every", "التحقق من الأخبار كل"), t("Your device may stretch this to save battery", "قد يؤخرها جهازك لتوفير البطارية")); choice(listOf("15" to t("15 min", "15 دقيقة"), "30" to t("30 min", "30 دقيقة"), "60" to t("1 hour", "ساعة"), "180" to t("3 hours", "3 ساعات")), "${s.refreshMinutes}") { v -> repo.settings { it.copy(refreshMinutes = v.toInt()) } }
            Section(t("AI service", "خدمة الذكاء الاصطناعي"), if (s.provider == "local") t("Writes summaries, briefings and translations on this phone. It is free, and article text never leaves the device.", "يكتب الملخصات والموجز والترجمة على هذا الهاتف مجاناً، ولا يغادر نص المقال الجهاز.") else t("Writes summaries, briefings and translations. Article text is sent to the service you choose, and it bills your own account.", "تكتب الملخصات والموجز والترجمة. يُرسل نص المقال إلى الخدمة التي تختارها وتُحسب التكلفة على حسابك."))
            choice(listOf("none" to t("Off", "إيقاف"), "claude" to "Claude", "gemini" to "Gemini", "openai" to t("OpenAI-compatible", "متوافق مع OpenAI")) + listOfNotNull(repo.platform.local?.let { "local" to t("On this phone", "على هذا الهاتف") }), s.provider) { v -> repo.settings { it.copy(provider = v) } }
            if (s.provider == "local") repo.platform.local?.let { LocalModels(it, s.model) { id -> repo.settings { it.copy(models = it.models + ("local" to id)) } } }
            else if (s.provider != "none") {
                var key by remember(s.provider) { mutableStateOf("") }; var has by remember(s.provider) { mutableStateOf(repo.hasKey(s.provider)) }
                if (s.provider == "openai") OutlinedTextField(s.baseUrl, { v -> repo.settings { it.copy(baseUrl = v.trim()) } }, Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text(t("Service address", "عنوان الخدمة")) }, singleLine = true)
                OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text(if (has) t("Key saved. Paste a new one to replace it", "المفتاح محفوظ. الصق مفتاحاً جديداً لاستبداله") else t("API key", "مفتاح API")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                Text(when (s.provider) { "claude" -> "platform.claude.com"; "gemini" -> "aistudio.google.com"; else -> t("The address must start with https://. Leave the key empty for a model on your own network", "يجب أن يبدأ العنوان بـ https://. اترك المفتاح فارغاً لنموذج على شبكتك") }, Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(s.model, { v -> repo.settings { it.copy(models = it.models + (it.provider to v.trim())) } }, Modifier.fillMaxWidth().padding(top = 10.dp), label = { Text(t("Model", "النموذج")) }, singleLine = true)
                if (s.provider == "claude") Text(t("Opus writes best. claude-haiku-5-5 costs far less if you translate a lot.", "‏Opus الأفضل كتابةً، و claude-haiku-5-5 أقل تكلفة بكثير عند كثرة الترجمة."), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val ok = t("Connected. Pick a model below or keep the current one.", "تم الاتصال. اختر نموذجاً أدناه أو أبقِ الحالي.")
                    Button({ if (key.isNotBlank()) { repo.setKey(s.provider, key); key = ""; has = true }; busy = true; msg = null; scope.launch { try { models = repo.ai.models(); msg = ok } catch (e: CancellationException) { throw e } catch (e: Exception) { msg = e.message } finally { busy = false } } }, enabled = !busy && (key.isNotBlank() || has || s.provider == "openai")) { Text(t("Save and test", "احفظ واختبر")) }
                    if (has) TextButton({ repo.setKey(s.provider, ""); has = false; models = emptyList(); msg = null }) { Text(t("Remove key", "إزالة المفتاح")) }
                }
                if (busy) PulseLine(Modifier.fillMaxWidth().height(36.dp), true); msg?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall) }
                if (models.isNotEmpty()) Column(Modifier.padding(top = 8.dp)) { choice(models.take(24).map { it to it }, s.model) { v -> repo.settings { it.copy(models = it.models + (it.provider to v)) } } }
            }
            if (s.provider != "none") {
                toggle(t("Summarise automatically", "تلخيص تلقائي"), t("When you open or expand a story. Off means only when you ask.", "عند فتح خبر أو توسيعه. الإيقاف يعني عند الطلب فقط."), s.autoSummary) { v -> repo.settings { it.copy(autoSummary = v) } }
                toggle(t("Translate headlines", "ترجمة العناوين"), t("Shows every story in your language, as you scroll", "يعرض كل الأخبار بلغتك أثناء التصفح"), s.autoTranslate) { v -> repo.settings { it.copy(autoTranslate = v) } }
            }
            BackupSection(repo)
            About(repo.platform)
        } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun About(p: Platform) {
    Section(t("About NabdTech", "عن نبض التقنية"), t("A free reader by SanabelApps, with its source code available. Every story belongs to the publisher named on it.", "قارئ مجاني من سنابل، وشيفرته المصدرية متاحة. كل خبر ملك للناشر المذكور عليه.") + if (p.version.isBlank()) "" else " " + t("Version ${p.version}.", "الإصدار ${p.version}."))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(t("Contact us", "تواصل معنا") to "https://sanabelapps.com/contact/", t("Privacy", "الخصوصية") to "https://sanabelapps.com/apps/nabdtech/privacy/", t("Source code", "الشيفرة المصدرية") to "https://github.com/AhmadMansy/nabdtech")
            .forEach { (name, url) -> TextButton({ p.openUrl(url) }) { Text(name) } }
    }
}

@Composable private fun BackupSection(repo: Repo) {
    var msg by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }; val ar = LocalLang.current == "ar"
    fun say(en: String, arabic: String) { msg = if (ar) arabic else en }
    // The app's own scope, so a restore finishes even if the person leaves this screen
    fun run(block: suspend () -> Unit) { busy = true; msg = null; repo.scope.launch { try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { say("That didn't work. ${e.message.orEmpty()}", "تعذر ذلك. ${e.message.orEmpty()}") } finally { busy = false } } }
    Section(t("Backup", "النسخ الاحتياطي"), t("Your sources, settings and saved stories in one file, to keep or move to another device. API keys are not included.", "مصادرك وإعداداتك وأخبارك المحفوظة في ملف واحد، للاحتفاظ به أو نقله إلى جهاز آخر. لا يتضمن مفاتيح API."))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton({ run { if (repo.platform.saveFile("nabdtech-backup.json", repo.backup())) say("Backup saved.", "حُفظت النسخة الاحتياطية.") } }, enabled = !busy) { Text(t("Save backup", "حفظ نسخة")) }
        OutlinedButton({ run { repo.platform.openFile()?.let { text -> val n = repo.restore(text); if (n == null) say("This file isn't a NabdTech backup.", "هذا الملف ليس نسخة احتياطية من نبض التقنية.") else say("Restored your sources, settings and saved stories ($n).", "استُعيدت مصادرك وإعداداتك وأخبارك المحفوظة ($n).") } } }, enabled = !busy) { Text(t("Restore", "استعادة")) }
    }
    msg?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall) }
}
