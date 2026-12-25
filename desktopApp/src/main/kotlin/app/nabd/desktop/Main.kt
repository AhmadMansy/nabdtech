package app.nabd.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import app.nabd.*
import kotlinx.coroutines.*
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import java.nio.file.*
import java.nio.file.attribute.PosixFilePermissions
import java.util.*

class DesktopPlatform : Platform {
    private val dir = System.getProperty("user.home").let { h -> val os = System.getProperty("os.name").lowercase(); when { "mac" in os -> File(h, "Library/Application Support/Nabd"); "win" in os -> File(System.getenv("APPDATA") ?: h, "Nabd"); else -> File(h, ".local/share/nabd") } }.apply { mkdirs() }
    private val secrets = File(dir, "secrets.properties"); var tray: TrayState? = null; val minutes = MutableStateHolder(30)
    class MutableStateHolder(v: Int) { @Volatile var value = v }
    override val isDesktop = true
    override val version = System.getProperty("jpackage.app-version").orEmpty()
    override fun now() = System.currentTimeMillis()
    override fun systemLang(): String = Locale.getDefault().language
    override fun read(name: String) = File(dir, name).takeIf { it.exists() }?.readText()
    override fun write(name: String, text: String) { val tmp = File(dir, "$name.tmp"); tmp.writeText(text); Files.move(tmp.toPath(), File(dir, name).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
    override fun delete(name: String) { File(dir, name).delete() }
    override fun files() = dir.list()?.toList().orEmpty()
    private fun props() = Properties().apply { if (secrets.exists()) secrets.reader().use { load(it) } }
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Synchronized override fun getSecret(name: String): String? = cache[name] ?: props().getProperty(name)?.let { raw ->
        // Keys saved by version 1.0 on Windows were plain text. Encrypt them the first time they are read.
        (if (Vault.isLocked(raw)) Vault.open(raw) else raw.also { if (Vault.available) setSecret(name, raw) })?.also { cache[name] = it }
    }
    // On Windows the keys are encrypted for this user account. Elsewhere the file is only readable by this account, but not encrypted.
    @Synchronized override fun setSecret(name: String, value: String) {
        cache.remove(name); val p = props(); if (value.isBlank()) p.remove(name) else p.setProperty(name, Vault.lock(value))
        if (!secrets.exists()) secrets.createNewFile(); runCatching { Files.setPosixFilePermissions(secrets.toPath(), PosixFilePermissions.fromString("rw-------")) }
        secrets.writer().use { p.store(it, null) }
    }
    private suspend fun choose(save: Boolean, name: String?) = withContext(Dispatchers.Main) {
        val f = java.awt.FileDialog(null as java.awt.Frame?, "NabdTech", if (save) java.awt.FileDialog.SAVE else java.awt.FileDialog.LOAD); f.file = name ?: "*.json"; f.isVisible = true
        f.file?.let { File(f.directory, it) }.also { f.dispose() }
    }
    override suspend fun saveFile(name: String, text: String): Boolean { val f = choose(true, name) ?: return false; withContext(Dispatchers.IO) { f.writeText(text) }; return true }
    override suspend fun openFile(): String? { val f = choose(false, null) ?: return null; return withContext(Dispatchers.IO) { if (f.length() > 64L * 1024 * 1024) "" else f.readText() } }

    private val wake = File(dir, "wake"); private var lock: java.nio.channels.FileLock? = null
    /** Two copies would overwrite each other's data. The first keeps running, and a second start only brings its window back. */
    fun claim(): Boolean {
        lock = try { java.io.RandomAccessFile(File(dir, "lock"), "rw").channel.tryLock() } catch (e: java.io.IOException) { return true }
        if (lock == null) wake.writeText("") else wake.delete(); return lock != null
    }
    fun woken() = wake.exists() && wake.delete()
    override fun openUrl(url: String) { if (url.startsWith("http")) runCatching { Desktop.getDesktop().browse(URI(url)) } }
    override fun share(title: String, url: String) { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection("$title\n$url"), null); tray?.sendNotification(Notification("NabdTech", "Link copied  |  تم نسخ الرابط")) }
    override fun notify(alerts: List<Alert>, lang: String) { alerts.take(3).forEach { (a, why) -> tray?.sendNotification(Notification("$why · ${a.sourceName}", a.title)) } }
    override fun scheduleRefresh(minutes: Int) { this.minutes.value = minutes }
}

/** Windows' own per-account encryption (DPAPI). Another account, or the file copied to another computer, cannot read the keys. */
private object Vault {
    private const val MARK = "dpapi:"
    val available = "win" in System.getProperty("os.name").lowercase()
    fun isLocked(s: String) = s.startsWith(MARK)
    fun lock(s: String) = if (available) MARK + Base64.getEncoder().encodeToString(com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(s.encodeToByteArray())) else s
    fun open(s: String): String? = runCatching { com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(s.removePrefix(MARK))).decodeToString() }.getOrNull()
}

object PulseIcon : Painter() {
    override val intrinsicSize = Size(128f, 128f)
    override fun DrawScope.onDraw() { drawRoundRect(Color(0xFF0B1210), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * .22f)); val u = size.width / 108f; val p = Path()
        listOf(16 to 58, 36 to 58, 42 to 51, 48 to 60, 55 to 28, 64 to 82, 70 to 58, 77 to 50, 82 to 58, 92 to 58).forEachIndexed { i, (x, y) -> if (i == 0) p.moveTo(x * u, y * u) else p.lineTo(x * u, y * u) }
        drawPath(p, Color(0xFFFF7355), style = Stroke(6 * u, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
}

fun main() {
    val platform = DesktopPlatform(); if (!platform.claim()) return
    val repo = Repo(platform); val nav = Nav()
    application {
        var open by remember { mutableStateOf(true) }; val tray = rememberTrayState(); platform.tray = tray; val st by repo.state.collectAsState(); val ar = st.settings.lang == "ar"
        LaunchedEffect(Unit) { repo.ready(); platform.minutes.value = repo.state.value.settings.refreshMinutes
            while (true) { delay(60_000); if (platform.now() - repo.state.value.lastRefresh > platform.minutes.value * 60_000L) repo.refreshNow() } }
        var front by remember { mutableStateOf(0) }; LaunchedEffect(Unit) { while (true) { delay(500); if (platform.woken()) { open = true; front++ } } }
        // Closing the window keeps the app in the menu bar so alerts still arrive
        fun quit() { runBlocking { withTimeoutOrNull(3000) { repo.flush() } }; exitApplication() }
        if (isTraySupported) Tray(PulseIcon, tray, if (ar) "نبض التقنية" else "NabdTech", onAction = { open = true }) { Item(if (ar) "فتح نبض التقنية" else "Open NabdTech") { open = true }; Item(if (ar) "تحديث الآن" else "Refresh now") { repo.refreshNow() }; Item(if (ar) "إنهاء" else "Quit") { quit() } }
        if (open) Window({ if (isTraySupported) open = false else quit() }, rememberWindowState(width = 1180.dp, height = 820.dp), title = if (ar) "نبض التقنية" else "NabdTech", icon = PulseIcon, onKeyEvent = { it.type == KeyEventType.KeyDown && it.key == Key.Escape && nav.back() }) {
            LaunchedEffect(front) { if (front > 0) { window.isMinimized = false; window.toFront() } }
            NabdApp(repo, nav)
        }
    }
}
