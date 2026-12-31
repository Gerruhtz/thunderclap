package io.github.gerruhtz.thunderclap

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class Theme(val label: String) {
    Dark("Dark"),
    Oled("OLED (pure black)"),
    Light("Light"),
}

class Palette(
    val background: Color,
    val panel: Color,
    val text: Color,
    /** The accent where it is text itself, so it stays readable on [background]. */
    val accentText: Color,
    /** How much of [background] covers artwork that has text on top. */
    val veil: Float,
    /** The light that glass catches: how much, and on its edges. */
    val glass: Float,
    val edge: Color,
    val sheen: Color = Color.White,
) {
    val light: Boolean get() = text != Color.White
    val soft: Color get() = text.copy(alpha = 0.75f)
}

/** Selected things look the same in every theme. */
val Lightning = Color(0xFFFFD54A)
val OnLightning = Color(0xFF0E1020)

private val palettes = mapOf(
    Theme.Dark to Palette(Color(0xFF0E1020), Color(0xFF1B1F38), Color.White, Lightning, 0.45f, 0.08f, Color.White.copy(alpha = 0.35f)),
    Theme.Oled to Palette(Color.Black, Color(0xFF141414), Color.White, Lightning, 0.6f, 0.05f, Color.White.copy(alpha = 0.28f)),
    Theme.Light to Palette(Color(0xFFF1F3FA), Color.White, Color(0xFF14172B), Color(0xFF7A5600), 0.55f, 0.35f, Color.White.copy(alpha = 0.9f)),
)

private val LocalPalette = staticCompositionLocalOf { palettes.getValue(Theme.Dark) }

val palette: Palette @Composable get() = LocalPalette.current

@Composable
fun ThunderclapTheme(theme: Theme, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides palettes.getValue(theme)) {
        val colors = if (theme == Theme.Light) {
            lightColorScheme(primary = palette.accentText)
        } else {
            darkColorScheme(primary = Lightning, onPrimary = OnLightning)
        }
        MaterialTheme(colors, content = content)
    }
}
