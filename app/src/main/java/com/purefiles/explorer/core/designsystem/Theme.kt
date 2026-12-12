package com.purefiles.explorer.core.designsystem

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.data.Library
import com.purefiles.explorer.data.LibraryState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.purefiles.explorer.data.Appearance

val LocalAppearance = compositionLocalOf { Appearance() }
val accents = listOf(0xA6E87A, 0x64D8CB, 0x82B1FF, 0xC5A3FF, 0xF6A2C9, 0xFFB36B)
private val categories = listOf(0xA6E87A,0xC5A3FF,0xF6A2C9,0x82B1FF,0x79DDB1,0x8EDBA2,0xF2C078)
fun color(rgb: Int) = Color(rgb or 0xff000000.toInt())

fun readable(input: Color, surface: Color): Color {
    val bg = surface.luminance()
    val end = if (bg > .18f) Color.Black else Color.White
    for (i in 0..20) {
        val candidate = lerp(input, end, i / 20f)
        val lum = candidate.luminance()
        if ((maxOf(bg, lum) + .05f) / (minOf(bg, lum) + .05f) >= 4.5f) return candidate
    }
    return end
}

@Composable
fun categoryColor(index: Int): Color {
    val colors = MaterialTheme.colorScheme
    return if (LocalAppearance.current.colorful) readable(color(categories[index]), colors.surface)
        else colors.primary
}

@Composable
fun PureFilesTheme(style: Appearance = Appearance(), content: @Composable () -> Unit) {
    val dark = style.mode < 2 || style.mode == 3 && isSystemInDarkTheme()
    val background = if (!dark) color(0xF6F7FB) else if (style.mode == 0) Color.Black else color(0x121212)
    val base = if (!dark) Color.White else color(if (style.mode == 0) 0x151515 else 0x1D1D1D)
    val text = color(if (dark) 0xF2F2F2 else 0x17191E)
    val raw = if (style.dynamic && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(LocalContext.current).primary
        else dynamicLightColorScheme(LocalContext.current).primary
    } else color(if (!dark && style.rgb == accents.first()) 0x32651B else style.rgb)
    val surface = if (style.tinted) lerp(base, raw, .055f) else base
    val accent = readable(readable(raw, surface), background)
    val container = if (!style.dynamic && !style.tinted && style.rgb == accents.first() && style.mode == 0)
        color(0x20321A) else lerp(base, accent, .10f)
    val onAccent = if (accent.luminance() > .179f) Color.Black else Color.White
    val colors = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        background = background, surface = surface, surfaceContainer = surface,
        surfaceContainerHigh = if (dark) color(0x252525) else Color.White,
        surfaceVariant = if (dark) color(0x202020) else color(0xE9EBF1),
        primary = accent, onPrimary = if (accent == color(0xA6E87A)) color(0x102009) else onAccent, surfaceTint = accent,
        primaryContainer = container, onPrimaryContainer = text, secondary = accent,
        secondaryContainer = container, onSecondaryContainer = text, onSecondary = onAccent,
        outline = color(if (dark) 0x686868 else 0x858585),
        onBackground = text, onSurface = text, onSurfaceVariant = color(if (dark) 0xA0A0A0 else 0x535863),
    )
    CompositionLocalProvider(LocalAppearance provides style) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

@Composable
fun ComponentActivity.SavedTheme(content: @Composable () -> Unit) {
    val flow = remember { Library(application).state }
    val state by flow.collectAsStateWithLifecycle(LibraryState())
    PureFilesTheme(state.style) {
        val light = MaterialTheme.colorScheme.background.luminance() > .5f
        LaunchedEffect(light) {
            val bars = if (light) SystemBarStyle.light(0, 0) else SystemBarStyle.dark(0)
            enableEdgeToEdge(bars, bars)
        }
        content()
    }
}
