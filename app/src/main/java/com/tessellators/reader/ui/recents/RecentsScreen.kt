package com.tessellators.reader.ui.recents

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tessellators.reader.R
import com.tessellators.reader.ReaderApp
import com.tessellators.reader.data.DocumentEntity
import com.tessellators.reader.settings.Settings
import com.tessellators.reader.ui.settings.openReleasePage
import kotlinx.coroutines.launch

@Composable
fun RecentsScreen(
    onOpenUri: (Uri) -> Unit,
    onOpenKnown: (String) -> Unit,
    onSettings: () -> Unit,
    settings: Settings,
) {
    val context = LocalContext.current
    val app = context.applicationContext as ReaderApp
    val vm: RecentsViewModel = viewModel { RecentsViewModel(app.database.documents()) }
    val recents by vm.recents.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpenUri(uri)
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val removedLabel = stringResource(R.string.removed_from_recents)
    val undoLabel = stringResource(R.string.undo)

    fun remove(doc: DocumentEntity) {
        vm.hide(doc.fingerprint)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(removedLabel, undoLabel, duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.unhide(doc.fingerprint)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .align(Alignment.TopCenter)
                .widthIn(max = 720.dp)
        ) {
            Row(
                Modifier.padding(start = 24.dp, end = 12.dp, top = 32.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.recents_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = onSettings) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
                }
            }
            settings.availableUpdate?.let { version ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { context.openReleasePage(version) }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.update_available, version),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(R.string.update_view),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            val all = recents
            var filter by rememberSaveable { mutableStateOf("") }
            // A short list is quicker to read than to search.
            val filterable = (all?.size ?: 0) >= FILTER_FROM
            val list = if (filterable && filter.isNotBlank()) {
                all?.filter { it.displayName.contains(filter.trim(), ignoreCase = true) }
            } else {
                all
            }
            if (filterable) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text(stringResource(R.string.filter_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                )
            }
            if (list != null && list.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(if (all.isNullOrEmpty()) R.string.recents_empty else R.string.filter_none),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(list.orEmpty(), key = { it.fingerprint }) { doc ->
                        RecentRow(
                            doc = doc,
                            onClick = { onOpenKnown(doc.fingerprint) },
                            onRemove = { remove(doc) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
            Button(
                onClick = { picker.launch(arrayOf("application/pdf")) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .heightIn(min = 56.dp),
            ) {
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

    // Asked once, here and not in the reader, so a first PDF opened from another app is not interrupted.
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

@Composable
private fun RecentRow(
    doc: DocumentEntity,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState()
    // The list remembers row state by key, so after "Undo" the row would come back already swiped away.
    LaunchedEffect(Unit) { dismissState.snapTo(SwipeToDismissBoxValue.Settled) }
    val removeLabel = stringResource(R.string.remove_from_recents)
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
                .background(MaterialTheme.colorScheme.background)
                .clickable(onClick = onClick)
                .semantics {
                    customActions = listOf(CustomAccessibilityAction(removeLabel) { onRemove(); true })
                }
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Thumbnail(doc)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    doc.displayName.removeSuffix(".pdf"),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (doc.pageCount > 0) {
                    val page = (doc.lastPage + 1).coerceAtMost(doc.pageCount)
                    Text(
                        stringResource(R.string.page_x_of_y, page, doc.pageCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(
                        progress = { page.toFloat() / doc.pageCount },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        drawStopIndicator = {},
                        gapSize = 0.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(doc: DocumentEntity) {
    val app = LocalContext.current.applicationContext as ReaderApp
    val bitmap: Bitmap? by produceState<Bitmap?>(null, doc.fingerprint, doc.pageCount) {
        value = app.thumbnails.load(doc.fingerprint)
    }
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .size(width = 48.dp, height = 64.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = stringResource(R.string.thumbnail_description, doc.displayName),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
