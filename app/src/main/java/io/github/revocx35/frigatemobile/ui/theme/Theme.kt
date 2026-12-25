package io.github.revocx35.frigatemobile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import io.github.revocx35.frigatemobile.data.ThemeMode

// The app's own colors ("slate and signal"): the launcher icon's blue on cool slate surfaces. Used when the user turns
// wallpaper colors off, and on Android < 12, which has no Material You.
private val Light = lightColorScheme(
    primary = Color(0xFF2A56C6), onPrimary = Color.White, primaryContainer = Color(0xFFDCE1FF), onPrimaryContainer = Color(0xFF00174B),
    secondary = Color(0xFF555E71), onSecondary = Color.White, secondaryContainer = Color(0xFFD9E2F8), onSecondaryContainer = Color(0xFF121B2B),
    tertiary = Color(0xFF006A62), onTertiary = Color.White, tertiaryContainer = Color(0xFF9EF2E6), onTertiaryContainer = Color(0xFF00201D),
    background = Color(0xFFF8F9FC), onBackground = Color(0xFF191C21), surface = Color(0xFFF8F9FC), onSurface = Color(0xFF191C21),
    surfaceVariant = Color(0xFFDFE2EB), onSurfaceVariant = Color(0xFF43474F), outline = Color(0xFF737780), outlineVariant = Color(0xFFC3C6CF),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F3F7), surfaceContainer = Color(0xFFECEEF2),
    surfaceContainerHigh = Color(0xFFE6E8EC), surfaceContainerHighest = Color(0xFFE0E2E7), surfaceDim = Color(0xFFD8DADF), surfaceBright = Color(0xFFF8F9FC),
    inverseSurface = Color(0xFF2E3036), inverseOnSurface = Color(0xFFEFF0F6), inversePrimary = Color(0xFFB4C5FF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB4C5FF), onPrimary = Color(0xFF002A77), primaryContainer = Color(0xFF0F3EA7), onPrimaryContainer = Color(0xFFDCE1FF),
    secondary = Color(0xFFBDC6DC), onSecondary = Color(0xFF273141), secondaryContainer = Color(0xFF3D4758), onSecondaryContainer = Color(0xFFD9E2F8),
    tertiary = Color(0xFF82D5CA), onTertiary = Color(0xFF003732), tertiaryContainer = Color(0xFF005049), onTertiaryContainer = Color(0xFF9EF2E6),
    background = Color(0xFF111318), onBackground = Color(0xFFE1E2E9), surface = Color(0xFF111318), onSurface = Color(0xFFE1E2E9),
    surfaceVariant = Color(0xFF43474F), onSurfaceVariant = Color(0xFFC3C6CF), outline = Color(0xFF8D9199), outlineVariant = Color(0xFF43474F),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF191C21), surfaceContainer = Color(0xFF1D2025),
    surfaceContainerHigh = Color(0xFF272A2F), surfaceContainerHighest = Color(0xFF32353A), surfaceDim = Color(0xFF111318), surfaceBright = Color(0xFF37393F),
    inverseSurface = Color(0xFFE1E2E9), inverseOnSurface = Color(0xFF2E3036), inversePrimary = Color(0xFF2A56C6),
)

/** Colors for states Material has no role for. [live]: a camera's picture is moving. */
@Immutable
data class StatusColors(val online: Color, val offline: Color, val alert: Color, val detection: Color) {
    val live: Color get() = online
}

private val LightStatus = StatusColors(online = Color(0xFF1E7D32), offline = Color(0xFFBA1A1A), alert = Color(0xFFC62828), detection = Color(0xFF9A5B00))
private val DarkStatus = StatusColors(online = Color(0xFF7FD98A), offline = Color(0xFFFFB4AB), alert = Color(0xFFFF8A80), detection = Color(0xFFFFC56B))

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

/** Times and durations line up and don't jump while they change. */
val TabularNumbers = TextStyle(fontFeatureSettings = "tnum")

private val AppTypography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Medium),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Medium),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Medium),
    )
}

/** Picture overlays (names, state, buttons) sit on video, so they keep these colors in both themes. */
object OnPicture {
    val content = Color.White
    /** Bright enough to read as a light on any picture. */
    val live = Color(0xFF3DDC84)
    val alert = Color(0xFFFF5449)
    /** White on it reads at 5:1 or more, also over a white picture. */
    val scrim = Color.Black.copy(alpha = 0.6f)
    val button = Color.Black.copy(alpha = 0.6f)
}

@Composable
fun FrigateTheme(mode: ThemeMode = ThemeMode.System, wallpaperColors: Boolean = true, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    // Read unconditionally: with the read inside the branch, switching wallpaper colors reset every screen below
    // (back to the Cameras tab; Compose BOM 2026.09). ownColorsCanReplaceWallpaperColors checks it.
    val context = LocalContext.current
    val scheme: ColorScheme = remember(context, dark, wallpaperColors) {
        when {
            wallpaperColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dark -> Dark
            else -> Light
        }
    }
    CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
