package com.uniautopilot.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Navy = Color(0xFF0B1220)
val Charcoal = Color(0xFF131A28)
val Surface1 = Color(0xFF1A2335)
val Surface2 = Color(0xFF222E45)
val Emerald = Color(0xFF10B981)
val Teal = Color(0xFF14B8A6)
val DeepEmerald = Color(0xFF065F46)
val DeepTeal = Color(0xFF0F4C57)
val Gold = Color(0xFFF5C451)
val OnGold = Color(0xFF2B2000)
val TextHi = Color(0xFFEAF0F8)
val TextLo = Color(0xFFA9B8CE)
val Danger = Color(0xFFFB7185)
val Amber = Color(0xFFFBBF24)

val MissionBrush = Brush.linearGradient(listOf(DeepEmerald, DeepTeal))
val WarnBrush = Brush.linearGradient(listOf(Color(0xFF4A2530), Color(0xFF3A2A18)))
val ReportBrush = Brush.linearGradient(listOf(Color(0xFF3B3216), Color(0xFF1F2A3F)))

private val scheme = darkColorScheme(
    primary = Emerald, onPrimary = Color(0xFF03241A), secondary = Teal, onSecondary = Color(0xFF00252A),
    tertiary = Gold, onTertiary = OnGold, background = Navy, onBackground = TextHi,
    surface = Charcoal, onSurface = TextHi, surfaceVariant = Surface1, onSurfaceVariant = TextLo,
    error = Danger, onError = Color(0xFF3B0A14), outline = Color(0xFF4A5A78), outlineVariant = Color(0xFF2E3B55),
    primaryContainer = DeepEmerald, onPrimaryContainer = Color(0xFFD1FAE5),
    secondaryContainer = DeepTeal, onSecondaryContainer = Color(0xFFCCFBF1),
    surfaceContainerLow = Charcoal, surfaceContainer = Surface1, surfaceContainerHigh = Surface2, surfaceContainerHighest = Surface2,
)

private val type = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
)

/** The app is dark-only by design (navy/charcoal premium look). */
@Composable
fun UniTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}

/** True when the user disabled animations in Android settings (animator duration scale = 0). */
@Composable
fun rememberReducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
