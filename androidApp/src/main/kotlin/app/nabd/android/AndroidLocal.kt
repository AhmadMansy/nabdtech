package app.nabd.android

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.*
import androidx.work.*
import app.nabd.*
import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private const val WORK = "model"
private const val TAG = "NabdLocal"

/** Downloads models and runs them with LiteRT-LM. One request at a time: a phone has room for a single model in memory. */
class AndroidLocal(private val app: Context) : LocalAi {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO); private val work by lazy { WorkManager.getInstance(app) }
    private val ram = ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem.let { (it / 1e9).roundToInt() }
    private val _state = MutableStateFlow(scan(LocalState(ramGb = ram))); override val state = _state.asStateFlow()

    init {
        // WorkManager remembers the download across restarts, so it is the one source of truth for progress
        scope.launch { work.getWorkInfosForUniqueWorkFlow(WORK).collect { list ->
            val w = list.firstOrNull(); val id = w?.tags?.firstOrNull { it.startsWith("m:") }?.drop(2); val active = w != null && !w.state.isFinished
            _state.update { s -> scan(s).let { it.copy(downloading = id.takeIf { active }, waiting = active && w!!.state != WorkInfo.State.RUNNING, done = if (active) maxOf(w!!.progress.getLong("done", 0), it.partial[id] ?: 0) else 0,
                error = w?.outputData?.getString("error")?.takeIf { w.state == WorkInfo.State.FAILED }?.let { e -> LocalIssue.valueOf(e) }) } }
        } }
    }
    private fun scan(s: LocalState): LocalState { val dir = folder(app)
        return s.copy(installed = LOCAL_MODELS.filter { File(dir, it.file).length() == it.bytes }.map { it.id }.toSet(), partial = LOCAL_MODELS.associate { it.id to File(dir, it.file + ".part").length() }.filterValues { it > 0 }, free = dir.usableSpace) }
    override fun refresh() { _state.update(::scan) }

    override fun download(id: String, mobileData: Boolean) {
        work.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ModelWorker>().addTag("m:$id").setInputData(workDataOf("id" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (mobileData) NetworkType.CONNECTED else NetworkType.UNMETERED).build()).setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS).build())
    }
    override fun cancel() { work.cancelUniqueWork(WORK) }
    override fun delete(id: String) { val m = localModel(id) ?: return
        scope.launch { lock.withLock { if (loaded == id) close(); folder(app).listFiles { f -> f.name.startsWith(m.file) }?.forEach { it.delete() } }; refresh() } }

    private val lock = Mutex(); private var engine: Engine? = null; private var loaded: String? = null; private var idle: Job? = null
    private fun close() { runCatching { engine?.close() }; engine = null; loaded = null }
    /** Frees about a gigabyte. Skipped while an answer is being written. */
    fun unload() { scope.launch { if (lock.tryLock()) try { close() } finally { lock.unlock() } } }

    private fun open(m: LocalModel): Engine {
        engine?.takeIf { loaded == m.id }?.let { return it }
        close(); val dir = folder(app); val path = File(dir, m.file).path
        // A bad graphics driver can crash the whole app. The marker survives that, and the next start goes straight to the processor.
        val marker = File(dir, m.file + ".gpu")
        fun start(b: Backend) = Engine(EngineConfig(modelPath = path, backend = b, maxNumTokens = 4096)).also { try { it.initialize() } catch (e: Throwable) { runCatching { it.close() }; throw e } }
        val t0 = System.currentTimeMillis()
        val e = if (marker.exists()) start(Backend.CPU()) else { marker.createNewFile(); try { start(Backend.GPU()).also { marker.delete() } } catch (e: Exception) { Log.w(TAG, "GPU unavailable, using CPU", e); start(Backend.CPU()) } }
        Log.i(TAG, "${m.id} ready in ${System.currentTimeMillis() - t0} ms, gpu=${!marker.exists()}")
        engine = e; loaded = m.id; return e
    }

    override suspend fun complete(model: String, system: String, user: String): String = withContext(Dispatchers.IO) {
        val m = localModel(model) ?: throw AiError("Choose a model in Settings")
        lock.withLock {
            idle?.cancel()
            try {
                val t0 = System.currentTimeMillis()
                open(m).createConversation(ConversationConfig(systemInstruction = Contents.of(system), samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0), maxOutputToken = 1400, thinkingConfig = ThinkingConfig(false)))
                    .use { talk(it, user) }.also { Log.i(TAG, "${user.length} chars in, ${it.length} out, ${System.currentTimeMillis() - t0} ms") }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "Model failed", e); close(); throw AiError("The model on this phone could not answer. ${e.message.orEmpty().take(140)}".trim()) }
            finally { idle = scope.launch { delay(90_000); unload() } }
        }
    }
    private suspend fun talk(c: Conversation, user: String): String {
        val out = StringBuffer(); val end = CompletableDeferred<Unit>()
        c.sendMessageStream(user, object : MessageCallback {
            override fun onMessage(message: Message) { out.append(message.toString()) }
            override fun onDone() { end.complete(Unit) }
            override fun onError(throwable: Throwable) { end.completeExceptionally(throwable) }
        })
        // When the reader moves on, stop the model and wait for it to let go before the conversation closes
        try { end.await() } catch (e: CancellationException) { withContext(NonCancellable) { c.cancelProcess(); withTimeoutOrNull(15_000) { runCatching { end.await() } } }; throw e }
        return out.toString()
    }
    companion object { fun folder(app: Context) = File(app.noBackupFilesDir, "models").apply { mkdirs() } }
}

/** Downloads one model, picking up where it stopped, and only keeps it if the hash matches. */
class ModelWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun getForegroundInfo(): ForegroundInfo = info(0)
    private fun info(percent: Int): ForegroundInfo {
        val ctx = applicationContext; val ar = (ctx as NabdApplication).repo.state.value.settings.lang == "ar"
        NotificationManagerCompat.from(ctx).createNotificationChannel(NotificationChannelCompat.Builder("model", NotificationManagerCompat.IMPORTANCE_LOW).setName(if (ar) "تنزيل النماذج" else "Model downloads").build())
        val n = NotificationCompat.Builder(ctx, "model").setSmallIcon(R.drawable.ic_note).setColor(0xFFD63F22.toInt()).setOngoing(true).setOnlyAlertOnce(true).setProgress(100, percent, percent == 0)
            .setContentTitle(if (ar) "جارٍ تنزيل ${localModel(inputData.getString("id")!!)?.name}" else "Downloading ${localModel(inputData.getString("id")!!)?.name}").build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(2, n)
    }
    private fun fail(e: LocalIssue) = Result.failure(workDataOf("error" to e.name))

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val m = localModel(inputData.getString("id").orEmpty()) ?: return@withContext Result.failure()
        val dir = AndroidLocal.folder(applicationContext); val target = File(dir, m.file); val part = File(dir, m.file + ".part")
        if (target.length() == m.bytes) return@withContext Result.success()
        if (m.bytes - part.length() + LOCAL_SPARE > dir.usableSpace) return@withContext fail(LocalIssue.Space)
        // Android may refuse this if the app is already in the background. The download still runs, in shorter stretches.
        runCatching { setForeground(info(0)) }
        try {
            if (part.length() > m.bytes) part.delete()
            if (part.length() < m.bytes) fetch(m, part)
            setProgress(workDataOf("done" to m.bytes))
            if (part.length() != m.bytes || hash(part) != m.sha256) { part.delete(); return@withContext fail(LocalIssue.Damaged) }
            if (part.renameTo(target)) Result.success() else fail(LocalIssue.Space)
        } catch (e: CancellationException) { throw e } catch (e: IOException) {
            Log.w(TAG, "Download interrupted at ${part.length()}", e)
            if (dir.usableSpace < LOCAL_SPARE / 4) fail(LocalIssue.Space) else if (runAttemptCount < 8) Result.retry() else fail(LocalIssue.Network)
        }
    }
    private suspend fun fetch(m: LocalModel, part: File) {
        val from = part.length(); val c = URL(m.url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 30_000; if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            var done = if (c.responseCode == 206) from else 0L; var shown = 0L
            FileOutputStream(part, done > 0).use { out -> c.inputStream.use { input -> val buf = ByteArray(256 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive(); val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); done += n
                    if (done > m.bytes) break
                    val now = System.currentTimeMillis(); if (now - shown > 700) { shown = now; setProgress(workDataOf("done" to done)); if (Build.VERSION.SDK_INT < 33 || NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) runCatching { setForeground(info((done * 100 / m.bytes).toInt())) } }
                }
            } }
            if (done < m.bytes) throw IOException("Connection closed early")
        } finally { c.disconnect() }
    }
    private suspend fun hash(f: File): String { val d = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(1 shl 20); while (true) { currentCoroutineContext().ensureActive(); val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; return d.digest().joinToString("") { "%02x".format(it) } }
}
