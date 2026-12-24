package app.nabd

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything worth moving to another device. API keys are left out on purpose: the file is readable by anyone who has it. */
@Serializable data class Backup(val app: String = "", val version: Int = 0, val settings: Settings = Settings(), val sources: List<Source> = emptyList(), val saved: List<Article> = emptyList(), val bodies: Map<String, Body> = emptyMap())

private const val VERSION = 1
private val backupJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val SAFE_ID = Regex("[A-Za-z0-9-]{1,64}")
private fun web(u: String) = u.startsWith("https://") || u.startsWith("http://")

fun encodeBackup(b: Backup) = backupJson.encodeToString(b.copy(app = "nabd", version = VERSION))

/** Reads a backup, dropping anything that could not have come from Nabd. Null if it is not a backup at all. */
fun decodeBackup(text: String): Backup? {
    val b = runCatching { backupJson.decodeFromString<Backup>(text) }.getOrNull()?.takeIf { it.app == "nabd" && it.version in 1..VERSION } ?: return null
    // Ids become file names, so they have to be plain
    val saved = b.saved.filter { SAFE_ID.matches(it.id) && web(it.url) }.map { it.copy(saved = true) }; val ids = saved.map { it.id }.toSet()
    return b.copy(settings = b.settings.copy(refreshMinutes = b.settings.refreshMinutes.coerceIn(15, 180)), sources = b.sources.filter { it.builtIn || web(it.feedUrl) }, saved = saved, bodies = b.bodies.filterKeys { it in ids })
}
