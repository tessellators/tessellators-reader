package com.tessellators.reader.ui.text

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle as TextSpan
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.tessellators.reader.R
import com.tessellators.reader.text.Alignment as BlockAlignment
import com.tessellators.reader.text.Block
import com.tessellators.reader.text.BlockKind
import com.tessellators.reader.text.RichText
import com.tessellators.reader.text.SpanStyle
import com.tessellators.reader.ui.reader.Match
import com.tessellators.reader.ui.theme.Inter

/** Everything a block needs to know about the page it is on. */
@Immutable
class TextLook(
    val ink: TextInk,
    /** 1 is the normal text size. The phone's own font size counts on top. */
    val scale: Float,
    val width: Dp,
    val height: Dp,
    val knownPicture: (String) -> Bitmap?,
    val picture: suspend (name: String, width: Int) -> Bitmap?,
    val onLink: (String) -> Unit,
) {
    val body = TextStyle(
        fontFamily = Inter,
        fontSize = (17 * scale).sp,
        lineHeight = 1.6.em,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
        color = ink.text,
        textDirection = TextDirection.Content,
    )
    private val sizes = listOf(1.75f, 1.45f, 1.22f, 1.08f, 1f, 1f)

    fun heading(level: Int) = body.copy(
        fontSize = body.fontSize * sizes[level - 1],
        fontWeight = if (level <= 2) FontWeight.Bold else FontWeight.SemiBold,
        lineHeight = 1.3.em,
        color = if (level == 6) ink.quiet else ink.text,
    )

    val code = body.copy(
        fontFamily = FontFamily.Monospace, fontSize = body.fontSize * 0.85f, lineHeight = 1.5.em, textDirection = TextDirection.Ltr,
    )
    val table = body.copy(fontSize = body.fontSize * 0.92f, lineHeight = 1.45.em)
}

/** Space above a block: more before a new thought, less inside of one. */
private fun spaceAbove(block: Block, previous: Block?): Dp = when {
    previous == null -> 0.dp
    block.chapter -> 88.dp
    block.tight && previous.kind == block.kind && block.kind in CONTINUED -> 0.dp
    previous.kind == BlockKind.AlertTitle -> 6.dp
    block.kind == BlockKind.Heading -> if (previous.kind == BlockKind.Heading) 16.dp else if (block.level <= 2) 40.dp else 30.dp
    previous.kind == BlockKind.Heading -> 12.dp
    block.kind == BlockKind.Rule || previous.kind == BlockKind.Rule -> 28.dp
    block.tight && previous.nest.isNotEmpty() -> 7.dp
    block.kind in ROOMY || previous.kind in ROOMY -> 20.dp
    else -> 16.dp
}

private val CONTINUED = setOf(BlockKind.Code, BlockKind.Table)
private val ROOMY = setOf(BlockKind.Code, BlockKind.Table, BlockKind.Image)

@Composable
fun BlockView(block: Block, previous: Block?, next: Block?, look: TextLook, matches: List<Match>, current: Match?) {
    val space = spaceAbove(block, previous)
    val em = with(LocalDensity.current) { look.body.fontSize.toDp() }
    // Deep nesting must not push the text off the screen.
    val widths = remember(block, look, em) {
        val wanted = block.nest.map { if (it <= Block.QUOTE) 18.dp else em * (it * 0.62f) + 8.dp }
        val total = wanted.fold(0.dp, Dp::plus)
        val most = look.width * 0.45f
        if (total > most) wanted.map { it * (most / total) } else wanted
    }
    val indent = widths.fold(0.dp, Dp::plus)
    val shared = block.nest.zip(previous?.nest.orEmpty()).takeWhile { (a, b) -> a == b }.size
    Box(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                var x = 0f
                block.nest.forEachIndexed { i, level ->
                    if (level <= Block.QUOTE) {
                        // One line from the first to the last block of a quote. It covers the round end of the block above.
                        val top = if (i < shared) -3.dp.toPx() else space.toPx()
                        val color = if (level == Block.QUOTE) look.ink.line else look.ink.alerts[-1 - level]
                        drawRoundRect(color, Offset(x, top), Size(3.dp.toPx(), size.height - top), CornerRadius(1.5.dp.toPx()))
                    }
                    x += widths[i].toPx()
                }
            }
            .padding(top = space)
    ) {
        block.marker?.let { marker ->
            val last = widths.lastOrNull() ?: 0.dp
            Marker(marker, look, Modifier.padding(start = indent - last).width(last).padding(end = 8.dp), em)
        }
        Box(Modifier.padding(start = indent).fillMaxWidth()) {
            when (block.kind) {
                BlockKind.Paragraph -> Text(
                    rich(block.texts[0], 0, look, matches, current), Modifier.fillMaxWidth(),
                    style = look.body, textAlign = block.align.firstOrNull().text,
                )
                BlockKind.Heading -> Text(
                    rich(block.texts[0], 0, look, matches, current), Modifier.fillMaxWidth().semantics { heading() },
                    style = look.heading(block.level), textAlign = block.align.firstOrNull().text,
                )
                BlockKind.AlertTitle -> Text(
                    rich(block.texts[0], 0, look, matches, current),
                    style = look.body.copy(fontWeight = FontWeight.SemiBold, color = look.ink.alerts[block.level]),
                )
                BlockKind.Rule -> Box(Modifier.align(Alignment.Center).width(72.dp).height(2.dp).background(look.ink.line))
                BlockKind.Code -> Code(
                    block, look, matches, current,
                    joinsPrevious = block.tight && previous?.kind == BlockKind.Code,
                    joinsNext = next?.kind == BlockKind.Code && next.tight,
                )
                BlockKind.Table -> Table(block, look, matches, current)
                BlockKind.Image -> Picture(block, look, look.width - indent)
            }
        }
    }
}

private val BlockAlignment?.text get() = when (this) {
    BlockAlignment.Center -> TextAlign.Center
    BlockAlignment.End -> TextAlign.End
    BlockAlignment.Start, null -> TextAlign.Start
}

@Composable
private fun Marker(marker: String, look: TextLook, modifier: Modifier, em: Dp) {
    if (marker != Block.TODO && marker != Block.DONE) {
        Text(marker, modifier, style = look.body, color = look.ink.quiet, textAlign = TextAlign.End, softWrap = false, maxLines = 1)
        return
    }
    val done = marker == Block.DONE
    val label = stringResource(if (done) R.string.task_done else R.string.task_open)
    Box(modifier.height(em * 1.5f).semantics { contentDescription = label }, Alignment.CenterEnd) {
        val shape = RoundedCornerShape(4.dp)
        val color = if (done) look.ink.link else look.ink.quiet
        Box(
            Modifier.size(em).clip(shape).then(if (done) Modifier.background(color) else Modifier.border(1.5.dp, color, shape)),
            Alignment.Center,
        ) {
            if (done) Icon(painterResource(R.drawable.ic_task_done), null, Modifier.size(em * 0.8f), tint = look.ink.paper)
        }
    }
}

@Composable
private fun rich(rich: RichText, part: Int, look: TextLook, matches: List<Match>, current: Match?): AnnotatedString =
    remember(rich, part, look, matches, current) {
        buildAnnotatedString {
            append(rich.text)
            for (s in rich.spans) {
                if (s.style == SpanStyle.Link) {
                    val target = s.target ?: continue
                    val style = TextSpan(color = look.ink.link, textDecoration = TextDecoration.Underline)
                    addLink(LinkAnnotation.Clickable(target, TextLinkStyles(style)) { look.onLink(target) }, s.start, s.end)
                } else {
                    addStyle(s.style.look(look.ink), s.start, s.end)
                }
            }
            for (m in matches) if (m.part == part && m.start + m.length <= rich.text.length) {
                addStyle(TextSpan(background = if (m === current) look.ink.currentMatch else look.ink.match), m.start, m.start + m.length)
            }
        }
    }

private fun SpanStyle.look(ink: TextInk) = when (this) {
    SpanStyle.Bold -> TextSpan(fontWeight = FontWeight.Bold)
    SpanStyle.Italic -> TextSpan(fontStyle = FontStyle.Italic)
    SpanStyle.Underline -> TextSpan(textDecoration = TextDecoration.Underline)
    SpanStyle.Strike -> TextSpan(textDecoration = TextDecoration.LineThrough, color = ink.quiet)
    SpanStyle.Code -> TextSpan(fontFamily = FontFamily.Monospace, fontSize = 0.9.em, background = ink.panel)
    SpanStyle.Mark -> TextSpan(background = ink.mark)
    SpanStyle.Super -> TextSpan(baselineShift = BaselineShift.Superscript, fontSize = 0.72.em)
    SpanStyle.Sub -> TextSpan(baselineShift = BaselineShift.Subscript, fontSize = 0.72.em)
    SpanStyle.Link -> TextSpan(color = ink.link)
}

/** Long lines scroll sideways, because a wrapped line of code is hard to read. */
@Composable
private fun Code(
    block: Block, look: TextLook, matches: List<Match>, current: Match?, joinsPrevious: Boolean, joinsNext: Boolean,
) {
    val top = if (joinsPrevious) 0.dp else 12.dp
    val bottom = if (joinsNext) 0.dp else 12.dp
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(top, top, bottom, bottom))
            .background(look.ink.panel)
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = if (joinsPrevious) 0.dp else 14.dp, bottom = if (joinsNext) 0.dp else 14.dp)
    ) {
        Text(rich(block.texts[0], 0, look, matches, current), style = look.code, softWrap = false)
    }
}

/** Columns are as wide as their content up to a limit. A table wider than the screen scrolls sideways. */
@Composable
private fun Table(block: Block, look: TextLook, matches: List<Match>, current: Match?) {
    val columns = block.level
    val shape = RoundedCornerShape(12.dp)
    val line = look.ink.line
    val widest = look.width * 0.7f
    Box(Modifier.clip(shape).border(1.dp, line, shape).horizontalScroll(rememberScrollState())) {
        val rowTops = remember(block) { FloatArray(block.texts.size / columns + 1) }
        Layout(
            content = {
                block.texts.forEachIndexed { i, cell ->
                    val header = block.header && i < columns
                    Text(
                        rich(cell, i, look, matches, current),
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        style = if (header) look.table.copy(fontWeight = FontWeight.SemiBold) else look.table,
                        textAlign = block.align[i % columns].text,
                    )
                }
            },
            modifier = Modifier.drawBehind {
                if (block.header) drawRect(look.ink.panel, size = Size(size.width, rowTops[1]))
                for (i in 1 until rowTops.size - 1) drawLine(line, Offset(0f, rowTops[i]), Offset(size.width, rowTops[i]), 1.dp.toPx())
            },
        ) { cells, _ ->
            val widths = IntArray(columns)
            cells.forEachIndexed { i, c ->
                widths[i % columns] = maxOf(widths[i % columns], minOf(c.maxIntrinsicWidth(Constraints.Infinity), widest.roundToPx()))
            }
            val placed = cells.mapIndexed { i, c -> c.measure(Constraints.fixedWidth(widths[i % columns])) }
            var y = 0
            val heights = placed.chunked(columns).mapIndexed { row, r ->
                rowTops[row] = y.toFloat()
                r.maxOf { it.height }.also { y += it }
            }
            rowTops[heights.size] = y.toFloat()
            layout(widths.sum(), y) {
                placed.forEachIndexed { i, p ->
                    p.place(widths.take(i % columns).sum(), rowTops[i / columns].toInt())
                }
            }
        }
    }
}

@Composable
private fun Picture(block: Block, look: TextLook, room: Dp) {
    val picture = block.picture ?: return
    val about = block.texts[0].text
    val name = picture.name
    if (name == null) {
        // It is somewhere else, and nothing is ever fetched.
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).background(look.ink.panel).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_image), null, tint = look.ink.quiet)
            Text(
                about.ifEmpty { stringResource(R.string.picture_missing) }, Modifier.padding(start = 12.dp),
                style = look.table, color = look.ink.quiet,
            )
        }
        return
    }
    val ratio = picture.width.toFloat() / picture.height
    val width = minOf(picture.width.dp, room, look.height * 0.85f * ratio)
    val pixels = with(LocalDensity.current) { width.roundToPx() }
    val bitmap by produceState(look.knownPicture(name), name, look) { if (value == null) value = look.picture(name, pixels) }
    Box(Modifier.fillMaxWidth(), Alignment.Center) {
        // The space is reserved from the start, so nothing moves when the picture arrives.
        Box(Modifier.width(width).aspectRatio(ratio.coerceIn(0.01f, 100f))) {
            val shown = bitmap
            if (shown == null) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp)).background(look.ink.panel))
            } else {
                val light = look.ink.pictureLight
                Image(
                    shown.asImageBitmap(), about.ifEmpty { null },
                    // Drawings with a clear background are made for white paper.
                    Modifier.fillMaxSize().then(if (shown.hasAlpha() && light < 1f) Modifier.background(Color(light, light, light)) else Modifier),
                    contentScale = ContentScale.FillBounds,
                    colorFilter = if (light < 1f) ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(light, light, light, 1f) }) else null,
                )
            }
        }
    }
}
