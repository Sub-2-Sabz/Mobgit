package io.github.sub2sabz.mobgit.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF000000)
private val Paper = Color(0xFFFFFFFF)

private val Dark = darkColorScheme(
    primary = Paper, onPrimary = Ink, primaryContainer = Color(0xFF2A2A2A), onPrimaryContainer = Paper,
    secondary = Color(0xFFCFCFCF), onSecondary = Ink, secondaryContainer = Color(0xFF262626), onSecondaryContainer = Paper,
    tertiary = Color(0xFFBDBDBD), background = Ink, onBackground = Paper, surface = Ink, onSurface = Paper,
    surfaceVariant = Color(0xFF1C1C1C), onSurfaceVariant = Color(0xFFA8A8A8),
    surfaceContainerLowest = Ink, surfaceContainerLow = Color(0xFF0D0D0D), surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF181818), surfaceContainerHighest = Color(0xFF202020),
    outline = Color(0xFF5A5A5A), outlineVariant = Color(0xFF2C2C2C),
)
private val Light = lightColorScheme(
    primary = Ink, onPrimary = Paper, primaryContainer = Color(0xFFE6E6E6), onPrimaryContainer = Ink,
    secondary = Color(0xFF333333), onSecondary = Paper, secondaryContainer = Color(0xFFEBEBEB), onSecondaryContainer = Ink,
    tertiary = Color(0xFF444444), background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink,
    surfaceVariant = Color(0xFFF0F0F0), onSurfaceVariant = Color(0xFF5C5C5C),
    surfaceContainerLowest = Paper, surfaceContainerLow = Color(0xFFF7F7F7), surfaceContainer = Color(0xFFF3F3F3),
    surfaceContainerHigh = Color(0xFFEEEEEE), surfaceContainerHighest = Color(0xFFE8E8E8),
    outline = Color(0xFF9A9A9A), outlineVariant = Color(0xFFDDDDDD),
)

/** The only colours in the app: they carry meaning in diffs and status. */
object Signal {
    val added = Color(0xFF3DA35D)
    val removed = Color(0xFFD64545)
    val changed = Color(0xFFC98A1B)
}

@Composable
fun MobgitTheme(mode: Int, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val context = LocalContext.current
    val colors = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val base = Typography()
    MaterialTheme(
        colorScheme = colors,
        typography = base.copy(
            headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
            headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
            titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        ),
        content = content,
    )
}
