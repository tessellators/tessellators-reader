package com.tessellators.reader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DimmingTest {
    @Test fun fullLevelIsFullBrightnessWithoutOverlay() {
        assertEquals(1f, Dimming.brightness(1f), 0f)
        assertEquals(0f, Dimming.overlayAlpha(1f), 0f)
    }

    @Test fun systemMinimumIsReachedBeforeTheOverlayStarts() {
        assertEquals(0f, Dimming.brightness(Dimming.OVERLAY_RANGE), 1e-6f)
        assertEquals(0f, Dimming.overlayAlpha(Dimming.OVERLAY_RANGE), 1e-6f)
    }

    @Test fun lowestLevelIsMaximumOverlay() {
        assertEquals(0f, Dimming.brightness(0f), 0f)
        assertEquals(Dimming.MAX_OVERLAY_ALPHA, Dimming.overlayAlpha(0f), 0f)
    }

    @Test fun neverGetsBrighterWhileSwipingDown() {
        for ((low, high) in (0..100).map { it / 100f }.zipWithNext()) {
            assertTrue(Dimming.brightness(low) <= Dimming.brightness(high))
            assertTrue(Dimming.overlayAlpha(low) >= Dimming.overlayAlpha(high))
        }
    }

    @Test fun levelForInvertsBrightness() {
        for (b in listOf(0f, 0.1f, 0.5f, 1f)) assertEquals(b, Dimming.brightness(Dimming.levelFor(b)), 1e-3f)
    }

    @Test fun outOfRangeLevelsAreClamped() {
        assertEquals(1f, Dimming.brightness(2f), 0f)
        assertEquals(Dimming.MAX_OVERLAY_ALPHA, Dimming.overlayAlpha(-1f), 0f)
    }
}
