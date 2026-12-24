package app.nabd

import kotlinx.coroutines.flow.StateFlow

/** A model the phone can download and run by itself. The hash pins the exact file, so a changed or damaged download is refused. */
data class LocalModel(val id: String, val name: String, val en: String, val ar: String, val repo: String, val revision: String, val file: String, val bytes: Long, val sha256: String, val ramGb: Int) {
    val url get() = "https://huggingface.co/$repo/resolve/$revision/$file"
}

val LOCAL_MODELS = listOf(
    LocalModel("gemma-4-e2b", "Gemma 4 E2B", "Best writing and translation", "الأفضل في الكتابة والترجمة",
        "litert-community/gemma-4-E2B-it-litert-lm", "c6a1202a829ddd234650c1adaebfa7215c935c8b", "gemma-4-E2B-it.litertlm", 2481831936, "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", 8),
)
fun localModel(id: String) = LOCAL_MODELS.firstOrNull { it.id == id }

/** Room the phone keeps free on top of the model: the engine writes a cache beside it, and a full disk breaks other apps. */
const val LOCAL_SPARE = 400_000_000L

data class LocalState(
    val installed: Set<String> = emptySet(), val downloading: String? = null, val done: Long = 0, val waiting: Boolean = false,
    val partial: Map<String, Long> = emptyMap(), val free: Long = 0, val ramGb: Int = 0, val error: LocalIssue? = null,
) {
    /** Bytes still missing before this model fits. Zero or less means there is room. */
    fun short(m: LocalModel) = m.bytes - (partial[m.id] ?: 0) + LOCAL_SPARE - free
}
enum class LocalIssue { Space, Network, Damaged }

/** Runs models on this device. Only platforms that support it provide one. */
interface LocalAi {
    val state: StateFlow<LocalState>
    fun refresh()
    fun download(id: String, mobileData: Boolean)
    fun cancel()
    fun delete(id: String)
    suspend fun complete(model: String, system: String, user: String): String
}
