package app.nabd

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

fun Modifier.graphicsClip(s: Shape) = this.clip(s)

enum class Tab(val en: String, val ar: String, val icon: ImageVector) {
    Feed("News", "الأخبار", Icons.Rounded.Newspaper), Brief("Today", "اليوم", Icons.Rounded.WbSunny), Following("Following", "المتابعة", Icons.Rounded.NotificationsActive),
    Saved("Saved", "محفوظ", Icons.Rounded.Bookmark), Sources("Sources", "المصادر", Icons.Rounded.RssFeed), Settings("Settings", "الإعدادات", Icons.Rounded.Settings),
}
class Nav {
    var tab by mutableStateOf(Tab.Feed); val stack = mutableStateListOf<String>(); val feed = FeedState()
    fun open(id: String) { if (stack.lastOrNull() != id) { feed.keep = feed.keep + id; stack += id } }
    val canGoBack get() = stack.isNotEmpty() || tab != Tab.Feed
    fun back(): Boolean { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else if (tab != Tab.Feed) tab = Tab.Feed else return false; return true }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable fun NabdApp(repo: Repo, nav: Nav) {
    val st by repo.state.collectAsState()
    LaunchedEffect(st.loaded) { if (st.loaded && repo.platform.now() - st.lastRefresh > 10 * 60_000) repo.refreshNow() }
    LaunchedEffect(st.loaded, st.lastRefresh, st.personal, st.settings.interests, st.settings.provider) { if (st.personal) repo.rate() }
    NabdTheme(st.settings) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { BoxWithConstraints(Modifier.safeDrawingPadding()) {
        val wide = maxWidth >= 840.dp
        SharedTransitionLayout { CompositionLocalProvider(LocalShared provides this) {
            AnimatedContent(nav.stack.lastOrNull(), transitionSpec = { (fadeIn(tween(260)) + slideInVertically(tween(320)) { it / 14 }) togetherWith fadeOut(tween(180)) }) { id ->
                CompositionLocalProvider(LocalVisibility provides this) {
                    if (id != null) ReaderScreen(repo, id, nav)
                    else if (wide) Row { NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) { Spacer(Modifier.weight(1f)); Tab.entries.forEach { x -> NavigationRailItem(nav.tab == x, { nav.tab = x }, { Icon(x.icon, null) }, label = { Text(t(x.en, x.ar)) }) }; Spacer(Modifier.weight(1f)) }; Box(Modifier.weight(1f)) { TabContent(repo, nav, true) } }
                    else Column { Box(Modifier.weight(1f)) { TabContent(repo, nav, false) }
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, windowInsets = WindowInsets(0)) { Tab.entries.filter { it != Tab.Settings }.forEach { x -> NavigationBarItem(nav.tab == x, { nav.tab = x }, { Icon(x.icon, null) }, label = { Text(t(x.en, x.ar), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible) }) } } }
                }
            }
        } }
    } } }
}
@Composable private fun TabContent(repo: Repo, nav: Nav, wide: Boolean) = AnimatedContent(nav.tab, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }) { x -> when (x) {
    Tab.Feed -> FeedScreen(repo, nav.feed, nav, wide); Tab.Brief -> BriefScreen(repo, nav); Tab.Following -> FollowingScreen(repo, nav); Tab.Saved -> SavedScreen(repo, nav); Tab.Sources -> SourcesScreen(repo); Tab.Settings -> SettingsScreen(repo)
} }
