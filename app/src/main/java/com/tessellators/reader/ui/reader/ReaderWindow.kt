package com.tessellators.reader.ui.reader

import android.app.Activity
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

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
