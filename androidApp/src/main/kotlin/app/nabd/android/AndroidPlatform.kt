package app.nabd.android

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.security.keystore.*
import android.util.AtomicFile
import android.util.Base64
import androidx.core.app.*
import androidx.work.*
import app.nabd.*
import kotlinx.coroutines.*
import java.io.File
import java.security.KeyStore
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

class AndroidPlatform(private val app: Context) : Platform {
    private val dir = File(app.filesDir, "nabd").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    override val isDesktop = false
    // The model engine has no 32-bit version
    override val local = if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) null else AndroidLocal(app)
    override val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()
    override fun now() = System.currentTimeMillis()
    override fun systemLang(): String = Locale.getDefault().language
    override fun read(name: String) = File(dir, name).takeIf { it.exists() }?.let { runCatching { AtomicFile(it).readFully().decodeToString() }.getOrNull() }
    override fun write(name: String, text: String) { val f = AtomicFile(File(dir, name)); val out = f.startWrite(); try { out.write(text.encodeToByteArray()); f.finishWrite(out) } catch (e: Exception) { f.failWrite(out); throw e } }
    override fun delete(name: String) { File(dir, name).delete() }
    override fun files() = dir.list()?.toList().orEmpty()

    // API keys are encrypted with a key that never leaves the phone's secure keystore.
    private fun master(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("nabd", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("nabd", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()); generateKey() }
    }
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun getSecret(name: String): String? = cache[name] ?: prefs.getString(name, null)?.let { raw -> runCatching {
        val (iv, data) = raw.split(':').map { Base64.decode(it, Base64.NO_WRAP) }
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, master(), GCMParameterSpec(128, iv)); doFinal(data).decodeToString() }
    }.getOrNull()?.also { cache[name] = it } }
    override fun setSecret(name: String, value: String) {
        cache.remove(name); if (value.isBlank()) { prefs.edit().remove(name).apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, master()) }; val data = c.doFinal(value.encodeToByteArray())
        prefs.edit().putString(name, Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }

    private fun start(i: Intent) = runCatching { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    override fun openUrl(url: String) { if (url.startsWith("http")) start(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    override fun share(title: String, url: String) { start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, "$title\n$url"), null)) }

    override fun notify(alerts: List<Alert>, lang: String) {
        if (alerts.isEmpty() || Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = NotificationManagerCompat.from(app); val ar = lang == "ar"
        nm.createNotificationChannel(NotificationChannelCompat.Builder("news", NotificationManagerCompat.IMPORTANCE_DEFAULT).setName(if (ar) "أخبار تتابعها" else "News you follow").build())
        fun open(id: String?) = PendingIntent.getActivity(app, id.hashCode(), Intent(app, MainActivity::class.java).setAction("open_$id").putExtra("article", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun base() = NotificationCompat.Builder(app, "news").setSmallIcon(R.drawable.ic_note).setColor(0xFFD63F22.toInt()).setAutoCancel(true).setGroup("news")
        alerts.take(5).forEach { (a, why) -> nm.notify(a.id.hashCode(), base().setContentTitle(a.title).setContentText(a.sourceName).setSubText(why).setStyle(NotificationCompat.BigTextStyle().bigText(clip(a.excerpt, 240).ifBlank { a.sourceName })).setContentIntent(open(a.id)).build()) }
        if (alerts.size > 1) nm.notify(1, base().setGroupSummary(true).setContentTitle(if (ar) "${alerts.size} أخبار جديدة تتابعها" else "${alerts.size} new stories you follow").setContentIntent(open(null)).build())
    }
    override fun scheduleRefresh(minutes: Int) {
        WorkManager.getInstance(app).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<RefreshWorker>(minutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).setInitialDelay(minutes.toLong(), TimeUnit.MINUTES).build())
    }

    // The system file picker belongs to the activity, which may be rebuilt while the picker is open. The waiting answer lives here instead.
    var askSave: ((String) -> Unit)? = null; var askOpen: (() -> Unit)? = null
    private var picked: CompletableDeferred<Uri?>? = null
    fun onPicked(uri: Uri?) { picked?.complete(uri) }
    private suspend fun pick(show: () -> Unit): Uri? { picked?.complete(null); val d = CompletableDeferred<Uri?>(); picked = d; withContext(Dispatchers.Main) { show() }; return d.await() }
    override suspend fun saveFile(name: String, text: String): Boolean {
        val ask = askSave ?: return false; val uri = pick { ask(name) } ?: return false
        withContext(Dispatchers.IO) { (app.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("Can't write there")).use { it.write(text.encodeToByteArray()) } }; return true
    }
    override suspend fun openFile(): String? {
        val ask = askOpen ?: return null; val uri = pick(ask) ?: return null
        return withContext(Dispatchers.IO) {
            val size = app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0; if (size > MAX_BACKUP) return@withContext ""
            (app.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Can't read that file")).use { it.readBytes().decodeToString() }
        }
    }
}

/** The largest backup worth reading. Guards against picking a video by mistake. */
private const val MAX_BACKUP = 64L * 1024 * 1024

class RefreshWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        val repo = (applicationContext as NabdApplication).repo; val alerts = repo.refresh(); repo.flush(); repo.platform.notify(alerts, repo.state.value.settings.lang); Result.success()
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.retry() }
}
