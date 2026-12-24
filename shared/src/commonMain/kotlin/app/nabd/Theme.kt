package app.nabd

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nabd.res.*
import org.jetbrains.compose.resources.Font

/** Arabic text runs right to left even when it opens with a Latin product name. */
fun TextStyle.forText(s: String) = if (isArabic(s)) copy(textDirection = TextDirection.Rtl) else this

val LocalLang = staticCompositionLocalOf { "en" }
@Composable @ReadOnlyComposable fun t(en: String, ar: String) = if (LocalLang.current == "ar") ar else en

private val Light = lightColorScheme(
    primary = Color(0xFFD63F22), onPrimary = Color.White, primaryContainer = Color(0xFFFFE1D9), onPrimaryContainer = Color(0xFF5B1506),
    secondary = Color(0xFF1F5F52), onSecondary = Color.White, secondaryContainer = Color(0xFFD5E8E1), onSecondaryContainer = Color(0xFF0C3A31),
    background = Color(0xFFF1F4F2), onBackground = Color(0xFF10201C), surface = Color(0xFFF1F4F2), onSurface = Color(0xFF10201C),
    surfaceVariant = Color(0xFFE1E8E4), onSurfaceVariant = Color(0xFF51625C), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFCFB),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFE8EEEB), surfaceContainerHighest = Color(0xFFDEE6E2), outline = Color(0xFF7B8C86), outlineVariant = Color(0xFFCFD9D4), error = Color(0xFFB3261E),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFFF7355), onPrimary = Color(0xFF3B0B00), primaryContainer = Color(0xFF5A1C0C), onPrimaryContainer = Color(0xFFFFDAD0),
    secondary = Color(0xFF8CCFBD), onSecondary = Color(0xFF06382D), secondaryContainer = Color(0xFF1D4239), onSecondaryContainer = Color(0xFFC4EBDF),
    background = Color(0xFF0B1210), onBackground = Color(0xFFE5EDE9), surface = Color(0xFF0B1210), onSurface = Color(0xFFE5EDE9),
    surfaceVariant = Color(0xFF22302B), onSurfaceVariant = Color(0xFF9FB1AA), surfaceContainerLowest = Color(0xFF070C0B), surfaceContainerLow = Color(0xFF101917),
    surfaceContainer = Color(0xFF15201D), surfaceContainerHigh = Color(0xFF1C2925), surfaceContainerHighest = Color(0xFF26342F), outline = Color(0xFF6D7F78), outlineVariant = Color(0xFF2B3A35), error = Color(0xFFFFB4AB),
)

@Composable fun NabdTheme(s: Settings, content: @Composable () -> Unit) {
    val plex = FontFamily(Font(Res.font.plex_regular, FontWeight.Normal), Font(Res.font.plex_medium, FontWeight.Medium), Font(Res.font.plex_semibold, FontWeight.SemiBold), Font(Res.font.plex_bold, FontWeight.Bold))
    fun st(size: Int, line: Int, w: FontWeight) = TextStyle(fontFamily = plex, fontSize = size.sp, lineHeight = line.sp, fontWeight = w, textDirection = TextDirection.Content)
    val type = Typography(
        displaySmall = st(34, 44, FontWeight.Bold), headlineLarge = st(29, 40, FontWeight.Bold), headlineMedium = st(25, 35, FontWeight.Bold), headlineSmall = st(21, 31, FontWeight.Bold),
        titleLarge = st(19, 28, FontWeight.SemiBold), titleMedium = st(16, 24, FontWeight.SemiBold), titleSmall = st(14, 21, FontWeight.SemiBold),
        bodyLarge = st(17, 30, FontWeight.Normal), bodyMedium = st(15, 24, FontWeight.Normal), bodySmall = st(13, 20, FontWeight.Normal),
        labelLarge = st(14, 20, FontWeight.Medium), labelMedium = st(12, 18, FontWeight.Medium), labelSmall = st(11, 16, FontWeight.Medium),
    )
    val dark = when (s.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalLang provides s.lang, LocalLayoutDirection provides if (s.lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
        MaterialTheme(if (dark) Dark else Light, Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(20.dp)), type, content)
    }
}

@Composable fun ago(at: Long, now: Long): String {
    val m = ((now - at) / 60000).coerceAtLeast(0)
    return when {
        m < 1 -> t("now", "الآن"); m < 60 -> t("${m}m", "قبل $m د"); m < 1440 -> t("${m / 60}h", "قبل ${m / 60} س"); else -> t("${m / 1440}d", "قبل ${m / 1440} ي")
    }
}
