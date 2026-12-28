package com.tessellators.reader.ui.text

import androidx.compose.ui.graphics.Color
import com.tessellators.reader.ui.reader.PageMode

/** The colours of a text in one page mode. The papers are those that the modes give a white PDF page. */
data class TextInk(
    val paper: Color,
    val text: Color,
    val quiet: Color,
    val link: Color,
    /** Behind code and table headers. */
    val panel: Color,
    val line: Color,
    val mark: Color,
    val match: Color,
    val currentMatch: Color,
    /** Note, tip, important, warning, caution. */
    val alerts: List<Color>,
    /** Pictures are dimmed a little on dark paper so they do not glare. */
    val pictureLight: Float = 1f,
) {
    companion object {
        private val LightAlerts = listOf(0xFF1F5FBF, 0xFF1C6B3C, 0xFF6544D8, 0xFF7D5200, 0xFFB91F39).map(::Color)
        private val DarkAlerts = listOf(0xFF8AB4F8, 0xFF7BD6A0, 0xFFBBA8FF, 0xFFF0C060, 0xFFFF8E9B).map(::Color)

        fun of(mode: PageMode): TextInk = when (mode) {
            PageMode.Original -> TextInk(
                paper = Color.White, text = Color(0xFF15151F), quiet = Color(0xFF544F63), link = Color(0xFF6544D8),
                panel = Color(0xFFF3F1F9), line = Color(0xFFD9D4E6), mark = Color(0xFFFFF0B8),
                match = Color(0xFFFFDC9A), currentMatch = Color(0xFFF0A030), alerts = LightAlerts,
            )
            PageMode.Paper -> TextInk(
                paper = Color(0xFFF4ECD8), text = Color(0xFF2A241B), quiet = Color(0xFF5E5444), link = Color(0xFF5B3CC4),
                panel = Color(0xFFEAE0C8), line = Color(0xFFD5C7A8), mark = Color(0xFFF5DF9C),
                match = Color(0xFFF7CE80), currentMatch = Color(0xFFEFA136),
                alerts = listOf(0xFF1D56AB, 0xFF1A6036, 0xFF5B3CC4, 0xFF714A00, 0xFFA91A32).map(::Color),
            )
            PageMode.Dark -> TextInk(
                paper = Color(0xFF121212), text = Color(0xFFECEAF2), quiet = Color(0xFFB9B3C9), link = Color(0xFFBBA8FF),
                panel = Color(0xFF1F1D27), line = Color(0xFF3A3645), mark = Color(0xFF4D4318),
                match = Color(0xFF5A4310), currentMatch = Color(0xFF8A5F0C), alerts = DarkAlerts, pictureLight = 0.9f,
            )
            PageMode.Calm -> TextInk(
                paper = Color.Black, text = Color(0xFFD8CFC0), quiet = Color(0xFFA79E8F), link = Color(0xFFAE9BEF),
                panel = Color(0xFF15130F), line = Color(0xFF332F28), mark = Color(0xFF3B3314),
                match = Color(0xFF4A380F), currentMatch = Color(0xFF6B4A0B),
                alerts = listOf(0xFF7FA5E3, 0xFF6FBF90, 0xFFAE9BEF, 0xFFD6AB55, 0xFFE5808C).map(::Color), pictureLight = 0.75f,
            )
        }
    }
}
