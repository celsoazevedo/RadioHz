package com.celsoazevedo.radiohz.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.data.model.Theme
import com.celsoazevedo.radiohz.data.wallpaperAvailable

/** The contrast levels every theme has, chosen by Android's contrast setting (Android 14+). */
enum class ContrastLevel {
    Standard,
    Medium,
    High;

    companion object {
        /**
         * The level for Android's contrast value, from -1 to 1: Android's Standard, Medium and High
         * are 0, 0.5 and 1. Values in between go to the nearest level, below 0 to Standard.
         */
        fun of(contrast: Float): ContrastLevel =
            when {
                contrast < 0.25f -> Standard
                contrast < 0.75f -> Medium
                else -> High
            }
    }
}

/** Light, dark, or dark with pure black backgrounds. */
enum class SchemeStyle {
    Light,
    Dark,
    Black,
}

/**
 * How much shows of what is dimmed because it cannot be used: Material's opacity for disabled
 * content, which Material keeps internal.
 */
const val DISABLED_ALPHA = 0.38f

/**
 * The app's Material theme (docs/design-system.md, colour): [theme]'s colours, or the phone's with
 * [wallpaperColours], in [mode], with black backgrounds when [pureBlack] is on and the colours are
 * dark, at the contrast level the phone asks for; the system font in the design's type scale. The
 * recording red is the error role, the same in every theme and in the wallpaper colours.
 */
@Composable
fun RadioHzTheme(
    theme: Theme = Theme.Blue,
    mode: Mode = Mode.System,
    pureBlack: Boolean = false,
    wallpaperColours: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark =
        when (mode) {
            Mode.System -> isSystemInDarkTheme()
            Mode.Light -> false
            Mode.Dark -> true
        }
    val style =
        when {
            !dark -> SchemeStyle.Light
            pureBlack -> SchemeStyle.Black
            else -> SchemeStyle.Dark
        }
    val contrast = contrastLevel()
    val context = LocalContext.current
    val colorScheme =
        remember(theme, wallpaperColours, contrast, style, context) {
            colorSchemeOf(context, theme, wallpaperColours, contrast, style)
        }
    MaterialTheme(
        colorScheme = colorScheme,
        motionScheme = Motion.scheme,
        typography = RadioHzTypography,
    ) {
        FocusRings(content)
    }
}

/**
 * The colour scheme for [theme], or with [wallpaperColours] the phone's colours, as
 * [wallpaperColorScheme] makes them, on Android 12 and later; below, [theme]'s (docs/settings.md,
 * rules).
 */
internal fun colorSchemeOf(
    context: Context,
    theme: Theme,
    wallpaperColours: Boolean,
    contrast: ContrastLevel,
    style: SchemeStyle,
): ColorScheme {
    if (!wallpaperColours || !wallpaperAvailable()) return themeColorScheme(theme, contrast, style)
    // On Android 14 and later the phone's colours already follow its contrast setting.
    val phone =
        if (style == SchemeStyle.Light) dynamicLightColorScheme(context)
        else dynamicDarkColorScheme(context)
    return wallpaperColorScheme(phone, contrast, style)
}

/**
 * The wallpaper colours from the [phone]'s colours: with black backgrounds in [SchemeStyle.Black],
 * and with Blue's recording red at [contrast], so recording looks the same in every theme. Android
 * makes the phone's colours to Material's contrast targets, but a phone maker may change them, and
 * the red is the app's: if any pairing the screens use would fall short ([ColourPairings]), Blue is
 * used instead, as on phones without wallpaper colours.
 */
internal fun wallpaperColorScheme(
    phone: ColorScheme,
    contrast: ContrastLevel,
    style: SchemeStyle,
): ColorScheme {
    val blue = themeColorScheme(Theme.Blue, contrast, style)
    val wallpaper =
        (if (style == SchemeStyle.Black) phone.pureBlack() else phone).copy(
            error = blue.error,
            onError = blue.onError,
            errorContainer = blue.errorContainer,
            onErrorContainer = blue.onErrorContainer,
        )
    return if (wallpaper.isReadable()) wallpaper else blue
}

/**
 * This dark scheme with pure black backgrounds: page surfaces become black and each container takes
 * the surface one step darker, so cards and bars stay near-black and the layout still reads. Text
 * and accent colours stay as they are. The themes' own black schemes at standard contrast are this
 * rule applied to their dark schemes; it is used for the phone's wallpaper colours.
 */
internal fun ColorScheme.pureBlack(): ColorScheme =
    copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = surfaceContainerLowest,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceContainerLow,
        surfaceContainerHighest = surfaceContainerHigh,
        surfaceBright = surfaceContainerHighest,
    )

/** The contrast level Android's contrast setting asks for; Standard before Android 14. */
@Composable
private fun contrastLevel(): ContrastLevel =
    if (Build.VERSION.SDK_INT >= 34) systemContrastLevel() else ContrastLevel.Standard

@RequiresApi(34)
@Composable
private fun systemContrastLevel(): ContrastLevel {
    val context = LocalContext.current
    val uiModeManager = remember(context) { context.getSystemService(UiModeManager::class.java) }
    var contrast by remember(uiModeManager) { mutableFloatStateOf(uiModeManager.contrast) }
    DisposableEffect(uiModeManager) {
        val listener = UiModeManager.ContrastChangeListener { contrast = it }
        uiModeManager.addContrastChangeListener(context.mainExecutor, listener)
        onDispose { uiModeManager.removeContrastChangeListener(listener) }
    }
    return ContrastLevel.of(contrast)
}
