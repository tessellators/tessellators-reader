package com.tessellators.reader.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.tessellators.reader.BuildConfig
import com.tessellators.reader.R
import com.tessellators.reader.ReaderApp
import com.tessellators.reader.settings.AppTheme
import com.tessellators.reader.settings.Settings
import com.tessellators.reader.ui.reader.DefaultPageMode
import com.tessellators.reader.update.UpdateChecker
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settings: Settings, onBack: () -> Unit, onHistoryCleared: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ReaderApp
    val store = app.settings
    val scope = rememberCoroutineScope()
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.settings),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp)
                    .semantics { heading() },
            )

            Section(R.string.settings_appearance)
            ChoiceRow(
                title = stringResource(R.string.theme),
                options = AppTheme.entries,
                selected = settings.theme,
                label = { stringResource(it.label) },
                onSelect = { app.scope.launch { store.setTheme(it) } },
            )
            ChoiceRow(
                title = stringResource(R.string.default_page_mode),
                body = stringResource(R.string.default_page_mode_body),
                options = DefaultPageMode.entries,
                selected = settings.defaultPageMode,
                label = { stringResource(it.label) },
                onSelect = { app.scope.launch { store.setDefaultPageMode(it) } },
            )

            Section(R.string.settings_reading)
            SwitchRow(
                title = stringResource(R.string.keep_awake),
                body = stringResource(R.string.keep_awake_body),
                checked = settings.keepAwake,
                onChange = { app.scope.launch { store.setKeepAwake(it) } },
            )
            SwitchRow(
                title = stringResource(R.string.volume_keys),
                checked = settings.volumeKeys,
                onChange = { app.scope.launch { store.setVolumeKeys(it) } },
            )
            SwitchRow(
                title = stringResource(R.string.two_pages),
                body = stringResource(R.string.two_pages_body),
                checked = settings.twoPages,
                onChange = { app.scope.launch { store.setTwoPages(it) } },
            )
            SwitchRow(
                title = stringResource(R.string.lock_rotation),
                body = stringResource(R.string.lock_rotation_body),
                checked = settings.lockRotation,
                onChange = { app.scope.launch { store.setLockRotation(it) } },
            )
            SwitchRow(
                title = stringResource(R.string.dim_gesture),
                body = stringResource(R.string.dim_gesture_body),
                checked = settings.dimGesture,
                onChange = { app.scope.launch { store.setDimGesture(it) } },
            )
            if (settings.dimLevels.isNotEmpty()) {
                ActionRow(
                    title = stringResource(R.string.reset_brightness),
                    body = stringResource(R.string.reset_brightness_body),
                    onClick = { app.scope.launch { store.clearDimLevels() } },
                )
            }

            Section(R.string.settings_updates)
            SwitchRow(
                title = stringResource(R.string.update_checks),
                body = stringResource(R.string.update_checks_body),
                checked = settings.updateChecks == true,
                onChange = { app.scope.launch { store.setUpdateChecks(it) } },
            )
            if (settings.updateChecks == true) {
                var checking by remember { mutableStateOf(false) }
                var result by remember { mutableStateOf<UpdateChecker.Result?>(null) }
                val available = settings.availableUpdate
                ActionRow(
                    title = if (available != null) stringResource(R.string.update_available, available)
                    else stringResource(R.string.update_check_now),
                    body = when {
                        checking -> stringResource(R.string.update_checking)
                        available != null -> stringResource(R.string.update_view)
                        result == UpdateChecker.Result.UpToDate -> stringResource(R.string.update_current)
                        result == UpdateChecker.Result.NotPublic -> stringResource(R.string.update_not_public)
                        result == UpdateChecker.Result.Failed -> stringResource(R.string.update_failed)
                        else -> null
                    },
                    enabled = !checking,
                    onClick = {
                        if (available != null) {
                            context.openReleasePage(available)
                        } else {
                            checking = true
                            scope.launch {
                                try {
                                    result = app.updates.check()
                                } finally {
                                    checking = false
                                }
                            }
                        }
                    },
                )
            }

            Section(R.string.settings_privacy)
            ActionRow(
                title = stringResource(R.string.clear_history),
                body = stringResource(R.string.clear_history_body),
                onClick = { confirmClear = true },
            )
            Text(
                stringResource(R.string.version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_history_confirm_title)) },
            text = { Text(stringResource(R.string.clear_history_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onHistoryCleared()
                }) { Text(stringResource(R.string.clear), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** Opens the release page in the browser. The app never downloads or installs anything itself. */
fun Context.openReleasePage(version: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, UpdateChecker.releasePage(version).toUri()))
    } catch (_: ActivityNotFoundException) {
        // No browser installed; there is nothing useful to offer.
    }
}

private val AppTheme.label get() = when (this) {
    AppTheme.System -> R.string.theme_system
    AppTheme.Light -> R.string.theme_light
    AppTheme.Dark -> R.string.theme_dark
}

private val DefaultPageMode.label get() = when (this) {
    DefaultPageMode.MatchSystem -> R.string.mode_match_system
    DefaultPageMode.Original -> R.string.mode_original
    DefaultPageMode.Paper -> R.string.mode_paper
    DefaultPageMode.Dark -> R.string.mode_dark
    DefaultPageMode.Calm -> R.string.mode_calm
}

@Composable
private fun Section(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun RowText(title: String, body: String?, modifier: Modifier = Modifier) {
    Column(modifier.padding(vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (body != null) {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

private val RowModifier = Modifier.fillMaxWidth()

@Composable
private fun ActionRow(title: String, body: String?, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        RowModifier
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.CenterStart,
    ) { RowText(title, body) }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, body: String? = null) {
    Row(
        RowModifier
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(title, body, Modifier.weight(1f).padding(end = 16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> ChoiceRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    body: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        RowModifier
            .clickable(role = Role.DropdownList) { open = true }
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(title, body, Modifier.weight(1f).padding(end = 16.dp))
        Box {
            Text(
                label(selected),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                label(option),
                                color = if (option == selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        onClick = { open = false; onSelect(option) },
                    )
                }
            }
        }
    }
}
