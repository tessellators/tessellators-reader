package com.tessellators.reader.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastTest {
    private val schemes = mapOf("light" to LightColors, "paper" to PaperColors, "dark" to DarkColors)

    private fun ColorScheme.surfaces() = listOf(
        background, surface, surfaceContainerLowest, surfaceContainerLow, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
    )

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun check(what: String, least: Float, color: (ColorScheme) -> Color) = schemes.forEach { (name, scheme) ->
        val worst = scheme.surfaces().minOf { contrast(color(scheme), it) }
        assertTrue("$what in $name: $worst", worst >= least)
    }

    @Test fun textIsReadable() {
        check("text", 4.5f) { it.onSurface }
        check("secondary text", 4.5f) { it.onSurfaceVariant }
        check("errors", 4.5f) { it.error }
        check("links and headings", 4.5f) { it.primary }
    }

    @Test fun outlinesAreVisible() = check("outline", 3f) { it.outline }
}
