package com.tessellators.reader.ui.reader

import kotlin.math.pow

/**
 * Maps one continuous level (1 = brightest, 0 = darkest) to window brightness and, below the
 * system minimum, to a black overlay.
 */
object Dimming {
    const val MAX_OVERLAY_ALPHA = 0.85f

    /** Share of the range that is overlay only. */
    const val OVERLAY_RANGE = 0.35f

    /** Eyes are far more sensitive to change in the dark, so brightness follows a gamma curve. */
    private const val GAMMA = 2.2f

    fun brightness(level: Float): Float =
        ((level.coerceIn(0f, 1f) - OVERLAY_RANGE) / (1f - OVERLAY_RANGE)).coerceIn(0f, 1f).pow(GAMMA)

    fun overlayAlpha(level: Float): Float =
        (1f - level.coerceIn(0f, 1f) / OVERLAY_RANGE).coerceIn(0f, 1f) * MAX_OVERLAY_ALPHA

    /** Level that shows [brightness] (0..1) without an overlay, so the first swipe starts where the screen is. */
    fun levelFor(brightness: Float): Float =
        OVERLAY_RANGE + (1f - OVERLAY_RANGE) * brightness.coerceIn(0f, 1f).pow(1f / GAMMA)
}
