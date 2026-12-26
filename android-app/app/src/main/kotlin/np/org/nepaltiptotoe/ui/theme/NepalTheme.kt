package np.org.nepaltiptotoe.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object NepalColors {
    val DeepSlate = Color(0xFF0B1320)
    val CardSurface = Color(0xFF131F31)
    val ElevatedSurface = Color(0xFF1A2940)
    val BorderSlate = Color(0xFF283B55)
    val KhumbuCyan = Color(0xFF38BDF8)
    val AlpineEmerald = Color(0xFF10B981)
    val PrayerGold = Color(0xFFF59E0B)
    val GlofCrimson = Color(0xFFEF4444)
    val FutureOrange = Color(0xFFF97316)
    val SnowText = Color(0xFFF8FAFC)
    val MutedText = Color(0xFF94A3B8)
}

private val NepalDarkScheme = darkColorScheme(
    primary = NepalColors.KhumbuCyan,
    onPrimary = Color(0xFF062033),
    secondary = NepalColors.AlpineEmerald,
    onSecondary = Color(0xFF04261B),
    tertiary = NepalColors.PrayerGold,
    onTertiary = Color(0xFF291800),
    error = NepalColors.GlofCrimson,
    onError = Color.White,
    background = NepalColors.DeepSlate,
    onBackground = NepalColors.SnowText,
    surface = NepalColors.CardSurface,
    onSurface = NepalColors.SnowText,
    surfaceVariant = NepalColors.ElevatedSurface,
    onSurfaceVariant = NepalColors.MutedText,
    outline = NepalColors.BorderSlate
)

private val NepalTypography = Typography(
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun NepalTipToToeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NepalDarkScheme,
        typography = NepalTypography,
        content = content
    )
}

fun parseHexColor(hex: String, fallback: Color = NepalColors.KhumbuCyan): Color = runCatching {
    val clean = hex.removePrefix("#")
    val parsed = clean.toLong(16)
    if (clean.length == 6) Color(0xFF000000L or parsed) else Color(parsed)
}.getOrDefault(fallback)
