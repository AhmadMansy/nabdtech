package app.nabd

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

@OptIn(ExperimentalSharedTransitionApi::class) val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalVisibility = compositionLocalOf<AnimatedVisibilityScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable fun Modifier.shared(key: String): Modifier {
    val s = LocalShared.current ?: return this; val v = LocalVisibility.current ?: return this
    return with(s) { this@shared.sharedElement(rememberSharedContentState(key), v) }
}

private val BEAT = floatArrayOf(0f, 0f, 0f, -.12f, 0f, 0f, .15f, -1f, .7f, 0f, 0f, -.25f, -.1f, 0f, 0f, 0f)

/** The app's signature: a heartbeat trace. It runs while something is loading and rests otherwise. */
@Composable fun PulseLine(modifier: Modifier, running: Boolean, color: Color = MaterialTheme.colorScheme.primary, beats: Int = 3) {
    val sweep = if (running) rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing))).value else 1f
    Canvas(modifier) {
        val step = size.width / (beats * BEAT.size); val mid = size.height * .58f; val amp = size.height * .5f; val path = Path()
        for (i in 0..beats * BEAT.size) { val y = mid + BEAT[i % BEAT.size] * amp; if (i == 0) path.moveTo(0f, y) else path.lineTo(i * step, y) }
        val head = sweep * size.width * 1.3f
        val brush = if (running) Brush.horizontalGradient(0f to color.copy(alpha = .12f), (head / size.width - .3f).coerceIn(0f, .98f) to color.copy(alpha = .15f), (head / size.width).coerceIn(.01f, .99f) to color, 1f to color.copy(alpha = .12f)) else SolidColor(color)
        drawPath(path, brush, style = Stroke(size.height * .07f + 1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The article's picture, over drawn artwork that shows whenever a feed has no image or it fails to load. */
@Composable fun Art(a: Article, modifier: Modifier, contentScale: ContentScale = ContentScale.Crop, bias: Float = 0f, mark: Float = 0f) {
    val base = Color(topic(a.topics.firstOrNull().orEmpty())?.color ?: 0xFF1F5F52); val seed = a.id.hashCode(); var loaded by remember(a.image) { mutableStateOf(false) }; val fade by animateFloatAsState(if (loaded) 1f else 0f, tween(450))
    Box(modifier.clipToBounds().background(lerp(base, Color(0xFF0B1210), .45f)).drawBehind {
        val c = Offset(size.width * (.2f + (seed and 0xff) / 420f), size.height * (.25f + (seed shr 8 and 0xff) / 500f))
        for (i in 7 downTo 1) drawCircle(base.copy(alpha = .10f), size.maxDimension * .13f * i, c)
        for (i in 1..7) drawCircle(Color.White.copy(alpha = .13f), size.maxDimension * .13f * i, c, style = Stroke(1.2f))
    }) {
        if (!loaded) PulseLine(Modifier.fillMaxWidth().fillMaxHeight(.4f).align(BiasAlignment(0f, mark)), false, Color.White.copy(alpha = .75f), 1)
        if (a.image != null) AsyncImage(a.image, null, Modifier.fillMaxSize().graphicsLayer { alpha = fade }, contentScale = contentScale, alignment = BiasAlignment(0f, bias), onSuccess = { loaded = true }, onError = { loaded = false })
    }
}

@Composable fun Meta(a: Article, sources: Int, now: Long, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, forYou: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (forYou) Icon(Icons.Rounded.AutoAwesome, t("Matches your interests", "يوافق اهتماماتك"), Modifier.size(14.dp), color)
        Text(a.sourceName, Modifier.weight(1f, false), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("·", color = color, style = MaterialTheme.typography.labelMedium)
        Text(ago(a.published, now), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        if (sources > 1) Coverage(sources)
    }
}
@Composable fun Coverage(n: Int) = Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shape = CircleShape) {
    Text(t("$n sources", "$n مصادر"), Modifier.padding(horizontal = 8.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1)
}

@Composable fun SaveButton(a: Article, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (a.saved) 1.15f else 1f, spring(Spring.DampingRatioHighBouncy))
    IconButton(onClick) { Icon(if (a.saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (a.saved) t("Remove from saved", "إزالة من المحفوظات") else t("Save", "حفظ"), Modifier.graphicsLayer { scaleX = scale; scaleY = scale }, if (a.saved) MaterialTheme.colorScheme.primary else tint) }
}

@Composable fun HeroCard(s: Story, text: CardText, now: Long, height: Dp, onOpen: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(height).clip(MaterialTheme.shapes.large).clickable(onClick = onOpen)) {
        Art(s.lead, Modifier.fillMaxSize().shared("img_${s.lead.id}"), mark = -.65f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, .3f to Color(0x33060B0A), .6f to Color(0xB3060B0A), 1f to Color(0xF5060B0A))))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text.title, Modifier.fillMaxWidth(), color = Color.White, style = MaterialTheme.typography.headlineSmall.forText(text.title), maxLines = 4, overflow = TextOverflow.Ellipsis)
            Meta(s.lead, s.sources, now, Color(0xFFD5DEDA), s.forYou)
        }
    }
}

/** Compact story. The arrow opens the summary in place; tapping anywhere else opens the full page. */
@Composable fun StoryRow(s: Story, text: CardText, now: Long, onOpen: () -> Unit, onSave: () -> Unit, expandedContent: (@Composable () -> Unit)?) {
    var open by remember(s.lead.id) { mutableStateOf(false) }; val turn by animateFloatAsState(if (open) 180f else 0f)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.clickable(onClick = onOpen).animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))) {
            Row(Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text.title, Modifier.weight(1f).heightIn(min = 72.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (s.lead.read) .6f else 1f), style = MaterialTheme.typography.titleMedium.forText(text.title), maxLines = if (open) 8 else 4, overflow = TextOverflow.Ellipsis)
                Art(s.lead, Modifier.size(104.dp, 80.dp).shared("img_${s.lead.id}").clip(MaterialTheme.shapes.small))
            }
            if (open && expandedContent != null) Box(Modifier.padding(12.dp)) { expandedContent() }
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Meta(s.lead, s.sources, now, forYou = s.forYou) }
                SaveButton(s.lead, onClick = onSave)
                if (expandedContent != null) IconButton({ open = !open }) { Icon(Icons.Rounded.ExpandMore, if (open) t("Collapse", "طي") else t("Show summary", "عرض الملخص"), Modifier.graphicsLayer { rotationZ = turn }, MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable fun Pill(text: String, selected: Boolean, color: Color? = null, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainer)
    val fg by animateColorAsState(if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface)
    Surface(onClick, shape = CircleShape, color = bg, contentColor = fg) {
        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (color != null) Box(Modifier.size(8.dp).background(color, CircleShape)); Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable fun Empty(title: String, text: String, action: String? = null, onAction: () -> Unit = {}) = Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
    PulseLine(Modifier.size(150.dp, 44.dp), false, MaterialTheme.colorScheme.outline, 1)
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Text(text, Modifier.widthIn(max = 420.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    if (action != null) Button(onAction, Modifier.padding(top = 6.dp)) { Text(action) }
}

@Composable fun Section(title: String, note: String? = null, modifier: Modifier = Modifier) = Column(modifier.padding(top = 20.dp, bottom = 6.dp)) {
    Text(title, style = MaterialTheme.typography.titleLarge)
    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** AI summary with loading, error and finished states. Used in the reader, swipe cards and expanded rows. */
@Composable fun Summary(repo: Repo, a: Article, auto: Boolean, onSetup: () -> Unit, compact: Boolean = false) {
    val st by repo.state.collectAsState(); val lang = LocalLang.current; val d = st.digests["${a.id}:$lang"]
    var ask by remember(a.id, lang) { mutableStateOf(auto) }; var error by remember(a.id, lang) { mutableStateOf<String?>(null) }; var tries by remember(a.id) { mutableStateOf(0) }
    LaunchedEffect(a.id, lang, ask, tries, st.aiReady) {
        if (d == null && ask && st.aiReady) { error = null; try { repo.digest(a, lang) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Error" } }
    }
    Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            d != null -> {
                Text(d.summary, Modifier.fillMaxWidth(), style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium))
                (if (compact) d.points.take(3) else d.points).forEachIndexed { i, p ->
                    val shown = remember(a.id) { MutableTransitionState(false) }; shown.targetState = true
                    AnimatedVisibility(shown, enter = fadeIn(tween(300, i * 80)) + slideInVertically(tween(300, i * 80)) { it / 2 }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Box(Modifier.padding(top = 9.dp).size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape)); Text(p, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                if (!compact && d.why.isNotBlank()) Column { Text(t("Why it matters", "لماذا يهمك"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall); Text(d.why, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium) }
            }
            error != null -> { Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall); TextButton({ tries++ }) { Text(t("Try again", "حاول مجدداً")) } }
            ask && st.aiReady -> { PulseLine(Modifier.fillMaxWidth().height(36.dp), true); Text(t("Reading the article and summarising", "جارٍ قراءة المقال وتلخيصه"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> {
                // Some feeds only send a headline, so borrow the opening lines of the article itself
                val lead by produceState("", a.id) { if (compact && a.excerpt.isBlank()) value = clip(repo.body(a).blocks.filter { it.type == "p" }.joinToString(" ") { it.text }, 420) }
                val shown = textFor(st, a, lang).excerpt.ifBlank { lead }
                if (compact) Text(shown.ifBlank { t("Open the story to read it.", "افتح الخبر لقراءته.") }, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium.forText(shown), maxLines = 9, overflow = TextOverflow.Ellipsis)
                if (st.aiReady) FilledTonalButton({ ask = true }) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(t("Summarise", "لخّص المقال")) }
                else if (!compact) TextButton(onSetup, contentPadding = PaddingValues(0.dp)) { Text(t("Set up AI summaries", "إعداد الملخصات الذكية")) }
            }
        }
    }
}
fun textFor(s: State, a: Article, lang: String): CardText = (if (a.lang != lang && s.settings.autoTranslate) s.cards["${a.id}:$lang"] else null) ?: CardText(a.title, a.excerpt)
