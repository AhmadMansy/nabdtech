package app.nabd

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp

private fun size(bytes: Long) = if (bytes >= 1_000_000_000) "${bytes / 1_000_000_000}.${bytes / 100_000_000 % 10} GB" else "${bytes / 1_000_000} MB"

/** Pick, download and delete the models that run on this device. */
@Composable fun LocalModels(local: LocalAi, selected: String, select: (String) -> Unit) {
    val st by local.state.collectAsState(); var mobile by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf<LocalModel?>(null) }
    LaunchedEffect(Unit) { local.refresh() }
    val soft = MaterialTheme.colorScheme.onSurfaceVariant; val small = MaterialTheme.typography.bodySmall
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LOCAL_MODELS.forEach { m ->
            val have = m.id in st.installed; val busy = st.downloading == m.id; val short = st.short(m); val part = st.partial[m.id] ?: 0
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = if (have && m.id == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) { Column(Modifier.padding(14.dp)) {
                Text(m.name, style = MaterialTheme.typography.titleMedium)
                Text(t(m.en, m.ar) + " · " + size(m.bytes), color = soft, style = small)
                if (!have && st.ramGb in 1 until m.ramGb) Text(t("Made for phones with ${m.ramGb} GB of memory or more. Yours has ${st.ramGb} GB, so it may be slow or stop.", "مناسب لهواتف بذاكرة ${m.ramGb} غيغابايت أو أكثر. ذاكرة هاتفك ${st.ramGb}، فقد يكون بطيئاً أو يتوقف."), Modifier.padding(top = 6.dp), style = small)
                when {
                    busy -> {
                        LinearProgressIndicator({ (st.done.toFloat() / m.bytes).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(when { st.waiting -> if (mobile) t("Waiting for a connection", "بانتظار الاتصال") else t("Waiting for Wi-Fi", "بانتظار الواي فاي"); st.done >= m.bytes -> t("Checking the file", "جارٍ فحص الملف"); else -> t("${size(st.done)} of ${size(m.bytes)}", "${size(st.done)} من ${size(m.bytes)}") }, Modifier.weight(1f), color = soft, style = small)
                            TextButton({ local.cancel() }) { Text(t("Pause", "إيقاف مؤقت")) }
                        }
                    }
                    have -> Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (m.id == selected) Text(t("In use", "قيد الاستخدام"), Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                        else { FilledTonalButton({ select(m.id) }) { Text(t("Use", "استخدم")) }; Spacer(Modifier.weight(1f)) }
                        TextButton({ deleting = m }) { Text(t("Delete", "حذف")) }
                    }
                    short > 0 -> Text(t("Free up ${size(short)} on this phone to download it.", "وفّر ${size(short)} على هذا الهاتف لتنزيله."), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = small)
                    else -> Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ select(m.id); local.download(m.id, mobile) }, enabled = st.downloading == null) { Text(if (part > 0) t("Resume", "استئناف") else t("Download", "تنزيل")) }
                        if (part > 0) TextButton({ deleting = m }) { Text(t("Delete", "حذف")) }
                    }
                }
            } }
        }
        st.error?.let { Text(when (it) { LocalIssue.Space -> t("There isn't enough free space for this model.", "لا توجد مساحة كافية لهذا النموذج."); LocalIssue.Network -> t("The download stopped. Resume when your connection is back.", "توقف التنزيل. استأنفه عند عودة الاتصال."); LocalIssue.Damaged -> t("The downloaded file was damaged and has been removed. Try again.", "كان الملف تالفاً وحُذف. حاول مجدداً.") }, color = MaterialTheme.colorScheme.error, style = small) }
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(t("Allow mobile data", "السماح ببيانات الهاتف"), style = MaterialTheme.typography.bodyMedium); Text(t("Off means models download on Wi-Fi only", "الإيقاف يعني التنزيل عبر الواي فاي فقط"), color = soft, style = small) }; Switch(mobile, { mobile = it }, enabled = st.downloading == null) }
        Text(t("Slower than an online service, and long sessions warm the phone. Check important details against the article.", "أبطأ من الخدمات عبر الإنترنت، والاستخدام الطويل يسخّن الهاتف. راجع التفاصيل المهمة في المقال."), color = soft, style = small)
    }
    deleting?.let { m -> AlertDialog({ deleting = null }, { TextButton({ local.delete(m.id); deleting = null }) { Text(t("Delete", "حذف")) } }, dismissButton = { TextButton({ deleting = null }) { Text(t("Cancel", "إلغاء")) } },
        title = { Text(t("Delete ${m.name}?", "حذف ${m.name}؟")) }, text = { Text(t("This frees the space it uses. You can download it again later.", "سيؤدي هذا إلى تحرير المساحة. يمكنك تنزيله مجدداً لاحقاً.")) }) }
}
