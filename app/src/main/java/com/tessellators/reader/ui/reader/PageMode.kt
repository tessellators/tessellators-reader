package com.tessellators.reader.ui.reader

/**
 * How pages are coloured. Each mode is a list of 4x5 colour matrices (0..255 offsets) applied in
 * order to the rendered layer, clamped in between, so switching never re-renders a page.
 */
enum class PageMode(val matrices: List<FloatArray>, val background: Int?) {
    /** Pages as authored on the app's own background. */
    Original(emptyList(), null),

    /** Warm paper for long reading in daylight: white becomes #F4ECD8, black #2A241B. */
    Paper(listOf(range(from = 0xF4ECD8, to = 0x2A241B)), 0xFFE6DCC4.toInt()),

    /** Inverted with hues kept. Slightly softened: white paper is #121212, black text #F2F2F2. */
    Dark(listOf(INVERT_KEEP_HUE, range(from = 0xF2F2F2, to = 0x121212)), 0xFF1E1E1E.toInt()),

    /** For OLED: white paper is #000000, black text #D8CFC0, nothing brighter than that. */
    Calm(listOf(INVERT_KEEP_HUE, range(from = 0xD8CFC0, to = 0x000000)), 0xFF000000.toInt());

    /** Chrome over light pages uses the light theme, over dark pages the dark one. */
    val dark: Boolean? get() = when (this) { Original -> null; Paper -> false; Dark, Calm -> true }

    /** Photos keep their colours in inverted modes, a little darker so they do not glare. */
    val photoLight: Float? get() = when (this) { Original, Paper -> null; Dark -> 0.9f; Calm -> 0.75f }

    companion object {
        fun of(name: String?): PageMode? = entries.firstOrNull { it.name == name }
    }
}

/** Default for documents without their own choice. */
enum class DefaultPageMode {
    MatchSystem, Original, Paper, Dark, Calm;

    fun resolve(systemDark: Boolean): PageMode = when (this) {
        MatchSystem -> if (systemDark) PageMode.Dark else PageMode.Original
        Original -> PageMode.Original
        Paper -> PageMode.Paper
        Dark -> PageMode.Dark
        Calm -> PageMode.Calm
    }
}

private const val LR = 0.213f
private const val LG = 0.715f
private const val LB = 0.072f

/** Invert, then rotate hue by 180 degrees: c' = 1 - 2 * luminance(c) + c. */
private val INVERT_KEEP_HUE: FloatArray
    get() = floatArrayOf(
        1 - 2 * LR, -2 * LG, -2 * LB, 0f, 255f,
        -2 * LR, 1 - 2 * LG, -2 * LB, 0f, 255f,
        -2 * LR, -2 * LG, 1 - 2 * LB, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    )

/** Maps white to [from] and black to [to], channel by channel. */
private fun range(from: Int, to: Int): FloatArray {
    val m = FloatArray(20)
    for (channel in 0..2) {
        val shift = 16 - 8 * channel
        val low = (to shr shift) and 0xFF
        val high = (from shr shift) and 0xFF
        m[channel * 5 + channel] = (high - low) / 255f
        m[channel * 5 + 4] = low.toFloat()
    }
    m[18] = 1f
    return m
}
