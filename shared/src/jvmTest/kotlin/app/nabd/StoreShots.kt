package app.nabd

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/** Draws the README and Google Play pictures from the real screens. The stories and outlets are invented. Runs only with NABD_STORE=1. */
@OptIn(ExperimentalCoroutinesApi::class)
class StoreShots {
    private class Device(dir: File, override val isDesktop: Boolean, base: Platform = LiveTest.Mem(dir)) : Platform by base {
        override val version = "1.2.0"
        override val local = if (isDesktop) null else object : LocalAi {
            override val state = kotlinx.coroutines.flow.MutableStateFlow(LocalState(setOf(LOCAL_MODELS.first().id), free = 40_000_000_000, ramGb = 12))
            override fun refresh() {}; override fun download(id: String, mobileData: Boolean) {}; override fun cancel() {}; override fun delete(id: String) {}
            override suspend fun complete(model: String, system: String, user: String): String = awaitCancellation()
        }
    }
    private class S(val id: String, val image: String?, val topic: String, val hours: Double, val en: Pair<String, String>, val ar: Pair<String, String>, val more: Int = 0)
    private val outlets = mapOf("en" to listOf("Byte Courier", "The Daily Kernel", "Signal Post", "Orbit Notes"), "ar" to listOf("بريد البايت", "نواة اليوم", "نشرة الإشارة", "دفتر المدار"))
    private val news = listOf(
        S("chip", "chip", "chips", 1.0, "New laptop chip runs a full day on one charge" to "The first machines arrive in March, with twice the memory speed of last year's model.", "معالج جديد يشغّل الحاسوب المحمول يوماً كاملاً بشحنة واحدة" to "تصل أولى الأجهزة في مارس بضعف سرعة ذاكرة طراز العام الماضي.", 3),
        S("net", "network", "ai", 2.0, "Small open model matches larger rivals at Arabic" to "The team released the weights, the training recipe and a public test set.", "نموذج صغير مفتوح يضاهي نماذج أكبر منه في العربية" to "نشر الفريق أوزان النموذج وطريقة تدريبه ومجموعة اختبار عامة.", 2),
        S("lock", "lock", "security", 3.0, "Router makers patch a flaw found by two students" to "Updates are out for eleven models. Automatic installs begin on Monday.", "مصنّعو أجهزة الراوتر يصلحون ثغرة اكتشفها طالبان" to "صدرت التحديثات لأحد عشر طرازاً، ويبدأ التثبيت التلقائي يوم الاثنين.", 1),
        S("code", "code", "dev", 4.0, "Build tool cuts compile times in half with shared caching" to "Large projects see the biggest gains, and existing setups keep working.", "أداة بناء تختصر زمن الترجمة إلى النصف بذاكرة مشتركة" to "المشاريع الكبيرة هي الأكثر استفادة، والإعدادات الحالية تعمل كما هي."),
        S("phone", "phones", "mobile", 5.0, "Repairable phone goes on sale with ten-year parts promise" to "Owners can swap the battery, screen and cameras at home.", "هاتف قابل للإصلاح يصل الأسواق بوعد قطع غيار لعشر سنوات" to "يمكن للمالك تبديل البطارية والشاشة والكاميرات في المنزل.", 1),
        S("orbit", "orbit", "startups", 7.0, "Startup sends its first weather satellite into orbit" to "It will share free storm data with coastal towns.", "شركة ناشئة ترسل أول قمر صناعي للطقس إلى المدار" to "سيشارك بيانات العواصف مجاناً مع المدن الساحلية."),
        S("dunes", "dunes", "policy", 9.0, "Desert solar farm will power a new data centre" to "The plan sets public limits on water use.", "مزرعة شمسية في الصحراء تغذي مركز بيانات جديداً" to "تضع الخطة حدوداً معلنة لاستهلاك المياه."),
        S("notes", null, "dev", 11.0, "Ten years of one open-source project, in charts" to "What its maintainers learned about saying no.", "عشر سنوات من مشروع مفتوح المصدر في رسوم بيانية" to "ما تعلمه القائمون عليه عن قول لا."),
    )
    private val js = kotlinx.serialization.json.Json { encodeDefaults = true }

    private fun fill(dir: File, lang: String) {
        val ar = lang == "ar"; val now = System.currentTimeMillis(); val names = outlets.getValue(lang)
        val all = news.flatMapIndexed { i, s -> val (t, x) = if (ar) s.ar else s.en
            (0..s.more).map { n -> Article(if (n == 0) s.id else "${s.id}$n", DEFAULT_SOURCES[n].id, names[(i + n) % 4], t, "https://example.com/${s.id}$n", x, s.image?.takeIf { n == 0 }?.let { javaClass.getResource("/demo/$it.jpg")!!.toString() }, now - (s.hours * 3600_000).toLong() - n * 1500_000L, lang, listOf(s.topic), s.id, saved = n == 0 && s.id in setOf("net", "orbit"), imageChecked = true) } }
        fun put(name: String, v: String) = File(dir, name).writeText(v)
        put("articles.json", js.encodeToString(all)); put("last", "$now")
        val text = if (ar) listOf("أعلنت الشركة اليوم معالجاً جديداً للحواسيب المحمولة يعمل يوماً كاملاً بشحنة واحدة، وتقول إن أولى الأجهزة ستصل في مارس.", "في اختباراتها، شغّل الحاسوب الفيديو لمدة 26 ساعة، وبقيت المروحة صامتة أثناء التصفح والكتابة.", "وتضاعفت سرعة الذاكرة مقارنة بطراز العام الماضي، وهو ما يفيد من يشغّلون نماذج الذكاء الاصطناعي على أجهزتهم.")
            else listOf("The company today announced a laptop chip that it says runs for a full day on one charge. The first machines arrive in March.", "In its own tests, the laptop played video for 26 hours, and the fan stayed silent while browsing and writing.", "Memory is twice as fast as last year's model, which helps people who run AI models on their own machine.")
        put("body_chip.json", js.encodeToString(Body(text.map { Block("p", it) }, true)))
        put("digests.json", js.encodeToString(mapOf("chip:$lang" to if (ar) Digest("معالج جديد للحواسيب المحمولة يعمل يوماً كاملاً بشحنة واحدة. تصل أولى الأجهزة في مارس.", listOf("26 ساعة من تشغيل الفيديو في اختبارات الشركة", "ذاكرة أسرع بمرتين من طراز العام الماضي", "المروحة صامتة أثناء التصفح والكتابة"), "عمر بطارية أطول يعني عملاً بلا شاحن، وذاكرة أسرع تفيد النماذج المحلية.")
            else Digest("A new laptop chip runs for a full day on one charge. The first machines arrive in March.", listOf("26 hours of video in the company's own tests", "Memory twice as fast as last year's model", "The fan stays silent while browsing and writing"), "Longer battery life means working without a charger, and faster memory helps local AI."))))
        put("briefs.json", js.encodeToString(mapOf(lang to Brief(if (ar) "يوم للأجهزة الأطول عمراً والنماذج المفتوحة. والتحديثات الأمنية تستحق دقيقتك اليوم." else "A day for longer-lasting hardware and open models. The router updates deserve your two minutes today.", news.take(5).map { s -> val (t, x) = if (ar) s.ar else s.en; BriefItem(s.id, t, x) }, now - 600_000))))
    }

    @Test fun draw(): Unit = runBlocking(Dispatchers.Main) {
        if (System.getenv("NABD_STORE") != "1") return@runBlocking
        val root = File(".."); val ink = Color(0xFF0B1210); val coral = Color(0xFFFF7355)
        suspend fun render(file: File, w: Int, h: Int, density: Float, lang: String, desktop: Boolean, wait: Long, set: (Repo, Nav) -> Unit, scroll: Int = 0, view: @Composable (Repo, Nav) -> Unit) {
            val dir = File("build/store/${file.parentFile.parentFile.name}-$lang-${file.nameWithoutExtension}").apply { deleteRecursively(); mkdirs() }; fill(dir, lang)
            val repo = Repo(Device(dir, desktop)); repo.ready(); repo.settings { it.copy(lang = lang, theme = "dark", autoSummary = false) }; val nav = Nav(); set(repo, nav)
            val scene = ImageComposeScene(w, h, Density(density)) { view(repo, nav) }; val t0 = System.nanoTime()
            suspend fun run(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { scene.render(System.nanoTime() - t0); delay(16) } }
            run(wait); repeat(scroll) { scene.sendPointerEvent(PointerEventType.Scroll, Offset(w / 2f, h * .7f), Offset(0f, 4f)); run(50) }; if (scroll > 0) run(900)
            file.parentFile.mkdirs(); file.writeBytes(scene.render(System.nanoTime() - t0).encodeToData(EncodedImageFormat.PNG)!!.bytes); scene.close(); repo.scope.cancel()
        }
        val glow = Brush.radialGradient(listOf(Color(0xFF1F5F52), ink), Offset(200f, 0f), 1700f)
        coroutineScope { for (lang in listOf("en", "ar")) { val ar = lang == "ar"; val store = File(root, "store/graphics/${if (ar) "ar" else "en-US"}")
            fun phone(name: String, en: String, arabic: String, scroll: Int = 0, set: (Repo, Nav) -> Unit = { _, _ -> }) = launch {
                render(File(store, "phoneScreenshots/$name.png"), 1080, 2160, 2.75f, lang, false, 9000, set, scroll) { repo, nav -> NabdTheme(repo.state.collectAsState().value.settings) {
                    Column(Modifier.fillMaxSize().background(glow).padding(top = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(92.dp).padding(horizontal = 22.dp), Alignment.Center) { Text(if (ar) arabic else en, color = Color.White, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center) }
                        Spacer(Modifier.height(20.dp)); val d = LocalDensity.current
                        Box(Modifier.width(322.dp).weight(1f).clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)).background(Color(0xFF2A3A36)).padding(start = 5.dp, end = 5.dp, top = 5.dp).clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))) { CompositionLocalProvider(LocalDensity provides Density(d.density * .8f)) { NabdApp(repo, nav) } }
                    }
                } }
            }
            phone("1-news", "Tech news without the noise", "أخبار التقنية بلا ضجيج")
            phone("2-reader", "The key facts first, then the story", "أهم النقاط أولاً، ثم الخبر") { _, n -> n.open("chip") }
            phone("3-today", "Your day in tech, in two minutes", "يومك التقني في دقيقتين") { _, n -> n.tab = Tab.Brief }
            phone("4-cards", "One story at a time", "خبر واحد في كل مرة") { r, _ -> r.settings { it.copy(cardsMode = true) } }
            phone("5-following", "Follow words, topics and stories", "تابع كلمات ومواضيع وقصصاً") { r, n -> r.settings { it.copy(keywords = if (ar) listOf("نموذج", "هاتف") else listOf("model", "phone"), topicAlerts = listOf("security")) }; n.tab = Tab.Following }
            phone("6-on-device", "AI that can stay on your phone", "ذكاء اصطناعي يبقى على هاتفك", 2) { r, n -> r.settings { it.copy(provider = "local") }; n.tab = Tab.Settings }
            launch { render(File(root, "docs/screenshots/desktop-$lang.png"), 1600, 850, 1.25f, lang, true, 9000, { _, _ -> }) { r, n -> NabdApp(r, n) } }
            launch { render(File(store, "featureGraphic.png"), 1024, 500, 1f, lang, false, 800, { _, _ -> }) { repo, _ -> NabdTheme(repo.state.collectAsState().value.settings) { Column(Modifier.fillMaxSize().background(glow), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(if (ar) "نبض التقنية" else "NabdTech", color = Color.White, style = MaterialTheme.typography.displaySmall.copy(fontSize = 92.sp, lineHeight = 120.sp))
                Canvas(Modifier.size(560.dp, 120.dp)) { val p = Path(); val u = size.width / 108f
                    listOf(0 to 58, 36 to 58, 42 to 51, 48 to 60, 55 to 45, 64 to 70, 70 to 58, 77 to 53, 82 to 58, 108 to 58).forEachIndexed { i, (x, y) -> val o = Offset(x * u, size.height / 2 + (y - 58) * u * .85f); if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
                    drawPath(p, coral, style = androidx.compose.ui.graphics.drawscope.Stroke(7f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                Text(if (ar) "أخبار التقنية والذكاء الاصطناعي، بلا ضجيج" else "Tech and AI news, without the noise", color = Color(0xFFD5DEDA), style = MaterialTheme.typography.headlineLarge)
            } } } }
        } }
    }
}
