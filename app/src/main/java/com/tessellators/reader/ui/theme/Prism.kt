package com.tessellators.reader.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tessellators.reader.R
import kotlin.math.sqrt
import kotlin.random.Random

/** Follows the app theme, which can differ from the system's that drawable-night follows. */
val darkSurface: Boolean @Composable get() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** The open book cut into tiles. */
@Composable
fun BrandMark(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clipToBounds(), Alignment.Center) {
        // The launcher drawable keeps a wide margin around the mark.
        Image(
            painterResource(if (darkSurface) R.drawable.ic_mark_dark else R.drawable.ic_mark_light), null,
            Modifier.requiredSize(size),
        )
    }
}

/** A soft glow at the top of the app's own screens, never behind a page. */
fun Modifier.prismGlow(dark: Boolean): Modifier = drawBehind {
    val strength = if (dark) 0.20f else 0.13f
    fun glow(color: Color, x: Float, y: Float, radius: Float, alpha: Float) = drawRect(
        Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), Offset(size.width * x, y), size.width * radius)
    )
    glow(Prism.Violet, 0.1f, 0f, 0.95f, strength)
    glow(Prism.Pink, 0.95f, size.width * 0.05f, 0.75f, strength * 0.7f)
}

/** How far a PDF has been read, in the colours of the mark. */
@Composable
fun PrismProgress(progress: Float, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(
        modifier
            .height(4.dp)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) }
            .drawBehind {
                val round = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = round)
                val end = (size.width * progress).coerceIn(size.height, size.width)
                clipPath(Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, end, size.height), round)) }) {
                    drawRect(Brush.horizontalGradient(listOf(Prism.Violet, Prism.Pink, Prism.Gold)))
                }
            }
    )
}

/** Triangles in the colours of the mark. The same [seed] always gives the same pattern. */
private fun Modifier.tessellation(seed: Int, tile: Dp): Modifier = drawWithCache {
    val side = tile.toPx()
    val column = side * sqrt(3f) / 2
    val gap = side * 0.05f
    val random = Random(seed)
    val colors = listOf(Prism.Violet, Prism.Violet, Prism.Pink, Prism.Pink, Prism.Gold, Color.White)
    val paths = colors.map { Path() }
    for (x in 0..(size.width / column).toInt()) {
        for (y in -1..(size.height / side * 2).toInt() + 1) {
            // Some tiles stay empty, so the pattern breathes.
            val color = random.nextInt(colors.size + 2)
            if (color >= colors.size) continue
            val left = x * column + gap
            val right = (x + 1) * column - gap
            val middle = y * side / 2
            val half = side / 2 - gap
            paths[color].run {
                val pointsRight = (x + y) % 2 == 0
                val base = if (pointsRight) left else right
                val tip = if (pointsRight) right else left
                moveTo(base, middle - half)
                lineTo(base, middle + half)
                lineTo(tip, middle)
                close()
            }
        }
    }
    onDrawBehind {
        clipPath(Path().apply { addRect(Rect(Offset.Zero, size)) }) {
            paths.forEachIndexed { i, path -> drawPath(path, colors[i]) }
        }
    }
}

/** Stands in for a first page that is not known, as with password-protected files. */
@Composable
fun TessellatedCover(seed: Int, modifier: Modifier = Modifier) {
    Box(modifier.background(Prism.Ink)) { Box(Modifier.fillMaxSize().tessellation(seed, 20.dp)) }
}
