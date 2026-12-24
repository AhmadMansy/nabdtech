package app.nabd

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/** Renders real screens to build/shots with the news LiveTest collected. Runs only with NABD_SHOTS=1. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreensTest {
    @Test fun shots(): Unit = runBlocking(Dispatchers.Main) {
        if (System.getenv("NABD_SHOTS") != "1") return@runBlocking
        val out = File("build/shots").apply { deleteRecursively(); mkdirs() }
        suspend fun shot(name: String, wide: Boolean = false, wait: Long = 9000, set: (Repo, Nav) -> Unit = { _, _ -> }, act: suspend (ImageComposeScene, suspend (Long) -> Unit) -> Unit = { _, _ -> }) {
            val dir = File("build/shot_$name"); File("build/live").copyRecursively(dir, true); File(dir, "last").writeText("${System.currentTimeMillis()}")
            val repo = Repo(LiveTest.Mem(dir)); repo.ready(); val nav = Nav(); set(repo, nav); delay(100)
            val scene = ImageComposeScene(if (wide) 1280 else 720, if (wide) 800 else 1560, Density(if (wide) 1f else 2f)) { NabdApp(repo, nav) }
            val t0 = System.nanoTime(); suspend fun run(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { scene.render(System.nanoTime() - t0); delay(16) } }
            run(wait); act(scene, ::run); File(out, "$name.png").writeBytes(scene.render(System.nanoTime() - t0).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close(); repo.scope.cancel(); dir.deleteRecursively()
        }
        fun lead(r: Repo) = stories(r.state.value.articles, r.platform.now(), r.state.value.settings).sortedByDescending { it.score }
        val ar = { r: Repo -> r.settings { it.copy(lang = "ar", theme = "dark") } }
        coroutineScope {
            launch { shot("01feed") }
            launch { shot("02cards", set = { r, _ -> r.settings { it.copy(cardsMode = true) } }) }
            launch { shot("03reader", set = { r, n -> n.open(lead(r).first { it.sources > 1 && it.lead.lang == "en" }.lead.id) }) }
            launch { shot("04readerEnd", set = { r, n -> n.open(lead(r).first { it.sources > 1 && it.lead.lang == "en" }.lead.id) }) { s, run -> repeat(45) { s.sendPointerEvent(PointerEventType.Scroll, Offset(300f, 900f), Offset(0f, 12f)); run(60) }; run(600) } }
            launch { shot("05brief", set = { _, n -> n.tab = Tab.Brief }) }
            launch { shot("06following", set = { r, n -> r.settings { it.copy(keywords = listOf("Claude", "Kotlin"), topicAlerts = listOf("security")) }; n.tab = Tab.Following }) }
            launch { shot("07sources", set = { _, n -> n.tab = Tab.Sources }) }
            launch { shot("08settings", set = { r, n -> r.settings { it.copy(provider = "claude") }; n.tab = Tab.Settings }) }
            launch { shot("09arFeed", set = { r, _ -> ar(r) }) }
            launch { shot("10arReader", set = { r, n -> ar(r); n.open(r.state.value.articles.first { it.lang == "ar" && it.image != null }.id) }) }
            launch { shot("11arSettings", set = { r, n -> ar(r); n.tab = Tab.Settings }) }
            val end: suspend (ImageComposeScene, suspend (Long) -> Unit) -> Unit = { s, run -> repeat(20) { s.sendPointerEvent(PointerEventType.Scroll, Offset(300f, 900f), Offset(0f, 12f)); run(60) }; run(400) }
            launch { shot("12backup", set = { _, n -> n.tab = Tab.Settings }, act = end) }
            launch { shot("12arBackup", set = { r, n -> ar(r); n.tab = Tab.Settings }, act = end) }
            launch { shot("13wide", wide = true) }
            launch { shot("14wideAr", wide = true, set = { r, _ -> ar(r) }) }
        }
    }
}
