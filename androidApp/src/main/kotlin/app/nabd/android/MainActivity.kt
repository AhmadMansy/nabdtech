package app.nabd.android

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import app.nabd.*
import kotlinx.coroutines.launch

class NabdApplication : Application() {
    val repo by lazy { Repo(AndroidPlatform(this)) }
    override fun onCreate() { super.onCreate(); repo.scope.launch { repo.ready(); repo.platform.scheduleRefresh(repo.state.value.settings.refreshMinutes) } }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_BACKGROUND) (repo.platform as AndroidPlatform).local?.unload() }
}
class NavModel : ViewModel() { val nav = Nav() }

class MainActivity : ComponentActivity() {
    private val model by viewModels<NavModel>()
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val platform get() = (application as NabdApplication).repo.platform as AndroidPlatform
    private val saveTo = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { platform.onPicked(it) }
    // Any type, because many file apps don't label .json files
    private val openFrom = registerForActivityResult(ActivityResultContracts.OpenDocument()) { platform.onPicked(it) }
    override fun onCreate(state: Bundle?) {
        enableEdgeToEdge(); super.onCreate(state); val repo = (application as NabdApplication).repo
        platform.askSave = { saveTo.launch(it) }; platform.askOpen = { openFrom.launch(arrayOf("*/*")) }
        if (state == null) handle(intent)
        setContent {
            val st by repo.state.collectAsState(); val s = st.settings; val dark = s.theme == "dark" || s.theme == "system" && androidx.compose.foundation.isSystemInDarkTheme()
            SideEffect { WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
            BackHandler(model.nav.canGoBack) { model.nav.back() }
            // Ask only once the user follows something, so the reason is obvious
            val follows = s.keywords.isNotEmpty() || s.topicAlerts.isNotEmpty() || s.stories.isNotEmpty() || st.sources.any { it.notify }
            LaunchedEffect(follows) { if (follows && Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
            NabdApp(repo, model.nav)
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    private fun handle(i: Intent) { i.getStringExtra("article")?.let { model.nav.stack.clear(); model.nav.open(it) } }
    override fun onStop() { super.onStop(); val repo = (application as NabdApplication).repo; repo.scope.launch { repo.flush() } }
}
