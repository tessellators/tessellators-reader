package com.tessellators.reader.ui.reader

import android.app.Activity
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tessellators.reader.ReaderApp
import com.tessellators.reader.settings.Settings as ReaderSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Window changes the reader makes. Each one is undone when the reader is left. */

@Composable
fun ReaderSystemBars(activity: Activity, hidden: Boolean, darkPages: Boolean, darkTheme: Boolean) {
    DisposableEffect(hidden, darkPages, darkTheme) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hidden) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        setBarIcons(activity, dark = darkPages)
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            setBarIcons(activity, dark = darkTheme)
        }
    }
}

/** Light icons on a [dark] background and the other way round. */
fun setBarIcons(activity: Activity, dark: Boolean) {
    WindowCompat.getInsetsController(activity.window, activity.window.decorView).run {
        isAppearanceLightStatusBars = !dark
        isAppearanceLightNavigationBars = !dark
    }
}

@Composable
fun LockedRotation(activity: Activity, locked: Boolean) {
    DisposableEffect(locked) {
        if (locked) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        onDispose {
            // A rotation recreates the activity; only release the lock when the reader is really left.
            if (locked && !activity.isChangingConfigurations) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}

/**
 * The brightness of one page mode while reading. [level] null leaves it to the system. A swipe only changes
 * the window and one rectangle; the screen is not composed again.
 */
@Stable
class Dimmer(private val activity: Activity, private val save: (PageMode, Float) -> Unit) {
    var level by mutableStateOf<Float?>(null)
        private set
    var shownLevel by mutableFloatStateOf(1f)
        private set
    var active by mutableStateOf(false)
        private set
    var indicator by mutableStateOf(false)
        internal set
    private var mode = PageMode.Original

    internal fun follow(mode: PageMode, stored: Float?) {
        this.mode = mode
        if (active) return
        level = stored
        activity.setReaderBrightness(stored)
    }

    fun start() {
        active = true
        shownLevel = level ?: activity.systemDimLevel()
    }

    fun by(delta: Float) {
        shownLevel = (shownLevel + delta).coerceIn(0f, 1f)
        level = shownLevel
        activity.setReaderBrightness(shownLevel)
    }

    fun end() {
        active = false
        save(mode, shownLevel)
    }

    companion object {
        /** Share of the width, from the left edge, where a swipe dims. */
        const val ZONE = 0.15f

        /** Share of the screen height that covers the whole range. */
        const val TRAVEL = 0.75f
    }
}

@Composable
fun rememberDimmer(activity: Activity, app: ReaderApp, settings: ReaderSettings, mode: PageMode): Dimmer {
    val dimmer = remember(activity) {
        Dimmer(activity) { of, level -> app.scope.launch { app.settings.setDimLevel(of, level) } }
    }
    val stored = settings.dimLevels[mode]
    LaunchedEffect(dimmer, mode, stored) { dimmer.follow(mode, stored) }
    DisposableEffect(activity) { onDispose { activity.setReaderBrightness(null) } }
    LaunchedEffect(dimmer.active) {
        if (dimmer.active) dimmer.indicator = true else { delay(INDICATOR_MS); dimmer.indicator = false }
    }
    return dimmer
}

private const val INDICATOR_MS = 800L

/** With TalkBack on, controls stay visible: finding them must not depend on a timed tap. */
@Composable
fun rememberTouchExploration(activity: Activity): Boolean {
    val manager = remember { activity.getSystemService(AccessibilityManager::class.java) }
    var on by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}

/** [level] null leaves the brightness to the system. */
fun Activity.setReaderBrightness(level: Float?) {
    val value = if (level == null) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else Dimming.brightness(level)
    if (window.attributes.screenBrightness != value) {
        window.attributes = window.attributes.apply { screenBrightness = value }
    }
}

/** Where a first swipe starts. An estimate: phones map this setting to light in their own way. */
fun Activity.systemDimLevel(): Float =
    Dimming.levelFor(Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)

/** Reading the level while drawing means a swipe redraws one rectangle and recomposes nothing. */
fun Modifier.dimOverlay(level: () -> Float?): Modifier = drawBehind {
    val alpha = level()?.let(Dimming::overlayAlpha) ?: 0f
    if (alpha > 0f) drawRect(Color.Black, alpha = alpha)
}

fun Modifier.drawLevel(color: Color, level: () -> Float): Modifier = drawBehind {
    val filled = size.height * level().coerceIn(0f, 1f)
    drawRect(color, Offset(0f, size.height - filled), Size(size.width, filled))
}
