package com.tessellators.reader.ui.recents

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tessellators.reader.R
import com.tessellators.reader.ReaderApp
import com.tessellators.reader.data.DocumentEntity
import com.tessellators.reader.data.DocumentKind
import com.tessellators.reader.doc.DefaultPdfApp
import com.tessellators.reader.settings.Settings
import com.tessellators.reader.ui.settings.chooseDefaultPdfApp
import com.tessellators.reader.ui.settings.openReleasePage
import com.tessellators.reader.ui.settings.rememberDefaultPdfApp
import com.tessellators.reader.ui.text.percent
import com.tessellators.reader.ui.theme.BrandMark
import com.tessellators.reader.ui.theme.PrismProgress
import com.tessellators.reader.ui.theme.TessellatedCover
import com.tessellators.reader.ui.theme.darkSurface
import com.tessellators.reader.ui.theme.prismGlow
import kotlinx.coroutines.launch

@Composable
fun RecentsScreen(
    onOpenUri: (Uri) -> Unit,
    onOpenKnown: (String) -> Unit,
    onSettings: () -> Unit,
    settings: Settings,
    lastFailed: Boolean,
) {
    val context = LocalContext.current
    val app = context.applicationContext as ReaderApp
    val vm: RecentsViewModel = viewModel { RecentsViewModel(app.database.documents()) }
    val recents by vm.recents.collectAsStateWithLifecycle()
    val hasHistory by vm.hasHistory.collectAsStateWithLifecycle()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpenUri(uri)
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val removedLabel = stringResource(R.string.removed_from_recents)
    val undoLabel = stringResource(R.string.undo)

    fun remove(doc: DocumentEntity) {
        val hiding = vm.hide(doc.fingerprint)
        scope.launch {
            var undone = false
            try {
                snackbar.currentSnackbarData?.dismiss()
                val r = snackbar.showSnackbar(removedLabel, undoLabel, duration = SnackbarDuration.Short)
                undone = r == SnackbarResult.ActionPerformed
                if (undone) vm.unhide(doc.fingerprint)
            } finally {
                // Also when this screen is left, because the offer to undo is gone with it.
                if (!undone) app.scope.launch { hiding.join(); app.opener.forgetRemoved(doc.fingerprint) }
            }
        }
    }
    val activity = LocalActivity.current
    // Offered once there is something to read, and never next to the question about updates.
    val offerDefault = !settings.defaultOffered && settings.updateChecks != null &&
        rememberDefaultPdfApp() != DefaultPdfApp.Ours

    val all = recents
    var filter by rememberSaveable { mutableStateOf("") }
    // A short list is quicker to read than to search.
    val filterable = (all?.size ?: 0) >= FILTER_FROM
    val filtering = filterable && filter.isNotBlank()

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .prismGlow(darkSurface)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .align(Alignment.TopCenter)
                .widthIn(max = 720.dp)
        ) {
            Row(
                Modifier.padding(start = 24.dp, end = 12.dp, top = 20.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandMark(36.dp)
                Text(
                    text = stringResource(R.string.recents_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f).padding(start = 12.dp).semantics { heading() },
                )
                IconButton(onClick = onSettings) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
                }
            }
            if (filterable) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text(stringResource(R.string.filter_hint)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                    singleLine = true,
                    shape = CircleShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            }
            if (all != null && all.isEmpty()) {
                if (lastFailed) LastFailedNotice()
                settings.availableUpdate?.let { UpdateNotice(it) }
                Empty(Modifier.weight(1f)) {
                    // Nothing is listed, but the positions of removed files are still there.
                    if (hasHistory) ClearButton(R.string.clear_positions) { confirmClear = true }
                }
            } else {
                val latest = all.orEmpty().maxByOrNull { it.lastOpenedAt }.takeIf { !filtering }
                val rest = when {
                    filtering -> all.orEmpty().filter { doc ->
                        listOf(doc.displayName, doc.title).any { it.contains(filter.trim(), ignoreCase = true) }
                    }
                    // Pinned files keep their place even when one of them is also the latest.
                    else -> all.orEmpty().filter { it.pinned || it !== latest }
                }
                fun LazyListScope.rows(docs: List<DocumentEntity>) = items(docs, key = { it.fingerprint }) { doc ->
                    RecentRow(
                        doc = doc,
                        onClick = { onOpenKnown(doc.fingerprint) },
                        onPin = { vm.pin(doc.fingerprint, !doc.pinned) },
                        onRemove = { remove(doc) },
                        modifier = Modifier.animateItem(),
                    )
                }
                LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (lastFailed) item(key = "failed") { LastFailedNotice() }
                    settings.availableUpdate?.let { version ->
                        item(key = "update") {
                            UpdateNotice(version)
                        }
                    }
                    if (!filtering && offerDefault) {
                        item(key = "default") {
                            Notice(
                                R.drawable.ic_default,
                                stringResource(R.string.default_app), stringResource(R.string.default_app_body),
                                stringResource(R.string.default_app_set), { chooseDefaultPdfApp(activity) },
                                { app.scope.launch { app.settings.setDefaultOffered(true) } },
                            )
                        }
                    }
                    if (latest != null) {
                        item(key = "latest") {
                            ContinueCard(
                                latest,
                                onClick = { onOpenKnown(latest.fingerprint) },
                                onPin = { vm.pin(latest.fingerprint, !latest.pinned) },
                                onRemove = { remove(latest) },
                            )
                        }
                    }
                    if (filtering) {
                        if (rest.isEmpty()) item(key = "none") {
                            Text(
                                stringResource(R.string.filter_none),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(48.dp),
                            )
                        }
                        rows(rest)
                    } else {
                        val (pinned, earlier) = rest.partition { it.pinned }
                        if (pinned.isNotEmpty()) item(key = "pinned") { ListTitle(R.string.pinned) }
                        rows(pinned)
                        if (earlier.isNotEmpty()) item(key = "earlier") { ListTitle(R.string.earlier) }
                        rows(earlier)
                        if (!all.isNullOrEmpty()) item(key = "clear") {
                            Box(Modifier.fillMaxWidth().padding(top = 12.dp), Alignment.Center) {
                                ClearButton(R.string.clear_history) { confirmClear = true }
                            }
                        }
                    }
                }
            }
            Button(
                onClick = { picker.launch(OPENABLE) },
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .heightIn(min = 56.dp),
            ) {
                Icon(painterResource(R.drawable.ic_open), null, Modifier.padding(end = 12.dp))
                Text(stringResource(R.string.open_file), style = MaterialTheme.typography.titleMedium)
            }
        }
        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 88.dp),
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_history_confirm_title)) },
            text = { Text(stringResource(R.string.clear_history_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    app.scope.launch { app.openingMark.forgetLeft(); app.opener.clearHistory() }
                }) { Text(stringResource(R.string.clear), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // Asked once, here and not in the reader, so a first file opened from another app is not interrupted.
    if (settings.updateChecks == null) {
        fun answer(on: Boolean) = app.scope.launch {
            app.settings.setUpdateChecks(on)
            if (on) app.updates.check()
        }
        AlertDialog(
            onDismissRequest = { answer(false) },
            title = { Text(stringResource(R.string.update_prompt_title)) },
            text = { Text(stringResource(R.string.update_prompt_body)) },
            confirmButton = {
                TextButton(onClick = { answer(true) }) { Text(stringResource(R.string.update_prompt_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.update_prompt_no)) }
            },
        )
    }
}

private const val FILTER_FROM = 8

/** Many apps report Markdown as plain text, and some know neither format. The content decides after the choice. */
private val OPENABLE = DocumentKind.entries.map { it.mimeType }.toTypedArray() +
    arrayOf("text/x-markdown", "text/plain", "application/octet-stream")

@Composable
private fun ClearButton(text: Int, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Icon(painterResource(R.drawable.ic_delete), null, Modifier.padding(end = 8.dp).size(20.dp))
        Text(stringResource(text))
    }
}

@Composable
private fun Empty(modifier: Modifier, action: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandMark(120.dp)
        Text(
            stringResource(R.string.recents_empty),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 24.dp),
        )
        Text(
            stringResource(R.string.recents_empty_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
        )
        action()
    }
}

@Composable
private fun ListTitle(text: Int) = Text(
    stringResource(text),
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
)

/** Opening it ended the app, so it was not opened by itself this time. A tap on the file tries again. */
@Composable
private fun LastFailedNotice() = Notice(R.drawable.ic_reset, stringResource(R.string.last_failed), null, null, {}, null)

@Composable
private fun UpdateNotice(version: String) {
    val context = LocalContext.current
    Notice(
        R.drawable.ic_update, stringResource(R.string.update_available, version), null,
        stringResource(R.string.update_view), { context.openReleasePage(version) }, null,
    )
}

/** A quiet line with at most one action. [onDismiss] adds a way to say no for good. */
@Composable
private fun Notice(
    @DrawableRes icon: Int, title: String, body: String?, action: String?, onAction: () -> Unit, onDismiss: (() -> Unit)?,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                Icon(painterResource(icon), null)
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                if (body == null && action != null) TextButton(onClick = onAction) { Text(action) }
            }
            if (body != null) {
                Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 36.dp, end = 8.dp))
                Row(Modifier.align(Alignment.End)) {
                    if (onDismiss != null) TextButton(onClick = onDismiss) { Text(stringResource(R.string.not_now)) }
                    if (action != null) TextButton(onClick = onAction) { Text(action) }
                }
            }
        }
    }
}

/** The one thing most visits are for: back to the page where reading stopped. */
@Composable
private fun ContinueCard(doc: DocumentEntity, onClick: () -> Unit, onPin: () -> Unit, onRemove: () -> Unit) {
    val dark = darkSurface
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (dark) 0.55f else 0.8f),
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Row(Modifier.padding(16.dp)) {
            Cover(doc, 92.dp, RoundedCornerShape(12.dp))
            Column(Modifier.weight(1f).padding(start = 16.dp).heightIn(min = 124.dp), Arrangement.SpaceBetween) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.continue_reading), style = MaterialTheme.typography.labelLarge)
                        Text(
                            doc.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    RowMenu(doc, onPin, onRemove, Modifier.offset(x = 12.dp, y = (-12).dp))
                }
                Progress(doc, MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun Progress(doc: DocumentEntity, color: Color) {
    if (doc.pageCount <= 0) return
    val page = (doc.lastPage + 1).coerceAtMost(doc.pageCount)
    val paged = doc.type == DocumentKind.Pdf
    val share = if (paged) page.toFloat() / doc.pageCount else doc.pageX.coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (paged) stringResource(R.string.page_x_of_y, page, doc.pageCount)
            else stringResource(R.string.share_read, percent(share)),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
        PrismProgress(share, Modifier.fillMaxWidth())
    }
}

@Composable
private fun RowMenu(doc: DocumentEntity, onPin: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.options_for, doc.title))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = RoundedCornerShape(16.dp)) {
            DropdownMenuItem(
                text = { Text(stringResource(if (doc.pinned) R.string.unpin else R.string.pin)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_pin), null) },
                onClick = { open = false; onPin() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.remove_from_recents)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_close), null) },
                onClick = { open = false; onRemove() },
            )
        }
    }
}

@Composable
private fun RecentRow(
    doc: DocumentEntity,
    onClick: () -> Unit,
    onPin: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState()
    // The list remembers row state by key, so after "Undo" the row would come back already swiped away.
    LaunchedEffect(Unit) { dismissState.snapTo(SwipeToDismissBoxValue.Settled) }
    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {},
        onDismiss = { onRemove() },
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(start = 24.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Cover(doc, 52.dp, RoundedCornerShape(8.dp))
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(4.dp)) {
                Text(
                    doc.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Progress(doc, MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RowMenu(doc, onPin, onRemove)
        }
    }
}

@Composable
private fun Cover(doc: DocumentEntity, width: Dp, shape: Shape) {
    val app = LocalContext.current.applicationContext as ReaderApp
    val bitmap: Bitmap? by produceState<Bitmap?>(null, doc.fingerprint, doc.pageCount) {
        value = app.thumbnails.load(doc.fingerprint)
    }
    Box(
        Modifier
            .width(width)
            .aspectRatio(0.74f)
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    ) {
        val image = bitmap
        if (image == null) {
            TessellatedCover(doc.fingerprint.hashCode(), Modifier.fillMaxSize())
        } else {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
