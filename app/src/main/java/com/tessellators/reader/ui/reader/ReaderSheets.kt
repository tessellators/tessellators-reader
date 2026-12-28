package com.tessellators.reader.ui.reader

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.pdf.PdfDocument
import com.tessellators.reader.R
import com.tessellators.reader.doc.cleanName
import com.tessellators.reader.doc.renderPage
import com.tessellators.reader.outline.OutlineItem
import kotlinx.coroutines.CancellationException

@Composable
private fun SheetTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp).semantics { heading() },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(
    items: List<OutlineItem>, page: Int, onOpen: (Int) -> Unit, onDismiss: () -> Unit,
    /** Off for texts, which have no pages. */
    numbers: Boolean = true,
) {
    val here = remember(items, page) { items.indexOfLast { it.page in 0..page } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        SheetTitle(stringResource(R.string.contents))
        val list = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, here - 3))
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(items) { index, item ->
                val color = if (index == here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                val label = if (numbers) stringResource(R.string.contents_page, item.title, item.page + 1) else item.title
                val open = { onOpen(item.page) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(
                            if (item.page >= 0) Modifier
                                .clickable(onClick = open)
                                .clearAndSetSemantics {
                                    contentDescription = label
                                    selected = index == here
                                    onClick { open(); true }
                                }
                            else Modifier
                        )
                        .heightIn(min = 48.dp)
                        .padding(start = 24.dp + 16.dp * item.level.coerceAtMost(5), end = 24.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.title,
                        style = if (item.level == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                        color = color,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 16.dp),
                    )
                    if (numbers && item.page >= 0) {
                        Text(
                            "${item.page + 1}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** All pages at a glance. Pages are drawn when they scroll into view and dropped afterwards. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesSheet(
    document: PdfDocument, mode: PageMode, page: Int, photosOf: suspend (Int) -> List<RectF>,
    onOpen: (Int) -> Unit, onDismiss: () -> Unit,
) {
    val effect = remember(mode) { mode.renderEffect()?.asComposeRenderEffect() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        SheetTitle(stringResource(R.string.pages))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            state = rememberLazyGridState(initialFirstVisibleItemIndex = page),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(document.pageCount, key = { it }) { number ->
                val bitmap by produceState<Bitmap?>(null, number) { value = document.renderPage(number, SMALL_PAGE_PX) }
                val photos by produceState(emptyList<RectF>(), number, mode) { if (mode.photoLight != null) value = photosOf(number) }
                val current = number == page
                val shape = RoundedCornerShape(8.dp)
                val label = stringResource(R.string.page_n, number + 1)
                val open = { onOpen(number) }
                Column(
                    Modifier
                        .clickable(onClick = open)
                        .clearAndSetSemantics {
                            contentDescription = label
                            selected = current
                            onClick { open(); true }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shown = bitmap
                    val ratio = if (shown != null) shown.width.toFloat() / shown.height else 0.707f
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio)
                            .clip(shape)
                            .border(
                                if (current) 2.dp else 1.dp,
                                if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape,
                            )
                    ) {
                        Box(Modifier.fillMaxSize().graphicsLayer { renderEffect = effect }.background(Color.White)) {
                            if (shown != null) Image(shown.asImageBitmap(), null, Modifier.fillMaxSize())
                        }
                        if (shown != null && photos.isNotEmpty()) {
                            val points by produceState(0, number) { value = document.widthOf(number) }
                            Image(shown.asImageBitmap(), null, Modifier.fillMaxSize().onlyAreas(photos, points))
                        }
                    }
                    Text(
                        "${number + 1}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

private const val SMALL_PAGE_PX = 320

private suspend fun PdfDocument.widthOf(page: Int): Int = try {
    getPageInfo(page).width
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    0
}

/** Draws only the given areas, which are in points of a page that is [pageWidth] points wide. */
private fun Modifier.onlyAreas(areas: List<RectF>, pageWidth: Int): Modifier = drawWithContent {
    if (pageWidth <= 0) return@drawWithContent
    val scale = size.width / pageWidth
    val path = Path()
    areas.forEach { path.addRect(Rect(it.left * scale, it.top * scale, it.right * scale, it.bottom * scale)) }
    clipPath(path) { this@drawWithContent.drawContent() }
}

@Composable
fun GoToPageDialog(pageCount: Int, onOpen: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val page = text.toIntOrNull()?.takeIf { it in 1..pageCount }
    fun go() { if (page != null) onOpen(page - 1) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.go_to_page)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { new -> text = new.filter(Char::isDigit).take(6) },
                label = { Text(stringResource(R.string.go_to_page_range, pageCount)) },
                isError = text.isNotEmpty() && page == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = ::go, enabled = page != null) { Text(stringResource(R.string.go)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Asks, and only then hands the address to another app. */
@Composable
fun LinkQuestion(uri: Uri, activity: Activity, onBlocked: () -> Unit, onNoApp: () -> Unit, onDone: () -> Unit) {
    LinkDialog(
        address = cleanName(uri.toString()),
        host = uri.host,
        onOpen = {
            onDone()
            when {
                uri.scheme?.lowercase() !in SAFE_SCHEMES -> onBlocked()
                !activity.open(uri) -> onNoApp()
            }
        },
        onDismiss = onDone,
    )
}

private val SAFE_SCHEMES = setOf("http", "https", "mailto", "tel")

private fun Activity.open(uri: Uri): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, uri))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/** Shows where a link really leads before anything opens. */
@Composable
fun LinkDialog(address: String, host: String?, onOpen: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.link_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (host != null) Text(host, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(address, style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
        },
        confirmButton = { TextButton(onClick = onOpen) { Text(stringResource(R.string.link_open)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
