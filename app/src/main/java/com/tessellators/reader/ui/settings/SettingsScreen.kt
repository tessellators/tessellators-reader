package com.tessellators.reader.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.tessellators.reader.BuildConfig
import com.tessellators.reader.R
import com.tessellators.reader.ReaderApp
import com.tessellators.reader.doc.DefaultPdfApp
import com.tessellators.reader.settings.AppTheme
import com.tessellators.reader.settings.Settings
import com.tessellators.reader.ui.reader.DefaultPageMode
import com.tessellators.reader.ui.reader.ModeSwatches
import com.tessellators.reader.ui.reader.PageMode
import com.tessellators.reader.ui.theme.BrandMark
import com.tessellators.reader.ui.theme.darkSurface
import com.tessellators.reader.ui.theme.prismGlow
import com.tessellators.reader.update.UpdateChecker
import java.io.IOException
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settings: Settings, onBack: () -> Unit, onHistoryCleared: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as ReaderApp
    val store = app.settings
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .prismGlow(darkSurface),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
        ) {
            Row(
                Modifier.padding(start = 8.dp, end = 24.dp, top = 8.dp).heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                Text(
                    stringResource(R.string.settings),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 8.dp).semantics { heading() },
                )
            }

            // Only this part scrolls, so nothing slides under the clock.
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(bottom = 24.dp),
            ) {
                Spacer(Modifier.height(8.dp))
                Card { DefaultAppRow() }

                Section(R.string.settings_appearance)
                Card {
                    ThemeRow(settings.theme) { app.scope.launch { store.setTheme(it) } }
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RowIcon(R.drawable.ic_page_mode)
                            RowText(stringResource(R.string.default_page_mode), stringResource(R.string.default_page_mode_body))
                        }
                        ModeSwatches(
                            options = DefaultPageMode.entries,
                            selected = settings.defaultPageMode,
                            mode = { it.fixed },
                            label = { it.label },
                            onSelect = { app.scope.launch { store.setDefaultPageMode(it) } },
                        )
                    }
                    SwitchRow(
                        icon = R.drawable.ic_photo,
                        title = stringResource(R.string.keep_photos),
                        body = stringResource(R.string.keep_photos_body),
                        checked = settings.keepPhotos,
                        onChange = { app.scope.launch { store.setKeepPhotos(it) } },
                    )
                }

                Section(R.string.settings_reading)
                Card {
                    SwitchRow(
                        icon = R.drawable.ic_awake,
                        title = stringResource(R.string.keep_awake),
                        body = stringResource(R.string.keep_awake_body),
                        checked = settings.keepAwake,
                        onChange = { app.scope.launch { store.setKeepAwake(it) } },
                    )
                    SwitchRow(
                        icon = R.drawable.ic_volume,
                        title = stringResource(R.string.volume_keys),
                        checked = settings.volumeKeys,
                        onChange = { app.scope.launch { store.setVolumeKeys(it) } },
                    )
                    SwitchRow(
                        icon = R.drawable.ic_spread,
                        title = stringResource(R.string.two_pages),
                        body = stringResource(R.string.two_pages_body),
                        checked = settings.twoPages,
                        onChange = { app.scope.launch { store.setTwoPages(it) } },
                    )
                    SwitchRow(
                        icon = R.drawable.ic_rotation,
                        title = stringResource(R.string.lock_rotation),
                        body = stringResource(R.string.lock_rotation_body),
                        checked = settings.lockRotation,
                        onChange = { app.scope.launch { store.setLockRotation(it) } },
                    )
                    SwitchRow(
                        icon = R.drawable.ic_dim,
                        title = stringResource(R.string.dim_gesture),
                        body = stringResource(R.string.dim_gesture_body),
                        checked = settings.dimGesture,
                        onChange = { app.scope.launch { store.setDimGesture(it) } },
                    )
                    if (settings.dimLevels.isNotEmpty()) {
                        ActionRow(
                            icon = R.drawable.ic_reset,
                            title = stringResource(R.string.reset_brightness),
                            body = stringResource(R.string.reset_brightness_body),
                            onClick = { app.scope.launch { store.clearDimLevels() } },
                        )
                    }
                }

                Section(R.string.settings_updates)
                Card { UpdateRows(settings, app) }

                Section(R.string.settings_privacy)
                Card {
                    ActionRow(
                        icon = R.drawable.ic_delete,
                        title = stringResource(R.string.clear_history),
                        body = stringResource(R.string.clear_history_body),
                        color = MaterialTheme.colorScheme.error,
                        onClick = { confirmClear = true },
                    )
                }

                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrandMark(40.dp)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.version, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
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

/** What opens PDFs now. Looked up again on every return, because the choice is made elsewhere. */
@Composable
fun rememberDefaultPdfApp(): DefaultPdfApp {
    val context = LocalContext.current
    var state by remember { mutableStateOf(DefaultPdfApp.of(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state = DefaultPdfApp.of(context) }
    return state
}

fun chooseDefaultPdfApp(activity: Activity?) {
    try {
        activity?.let(DefaultPdfApp::choose)
    } catch (_: ActivityNotFoundException) {
        // No such settings page on this phone; the row keeps saying which app is in the way.
    } catch (_: IOException) {
        // Storage is full.
    }
}

@Composable
private fun DefaultAppRow() {
    val activity = LocalActivity.current
    val state = rememberDefaultPdfApp()
    ActionRow(
        icon = R.drawable.ic_default,
        title = stringResource(if (state == DefaultPdfApp.Ours) R.string.default_app_ours else R.string.default_app),
        body = when (state) {
            DefaultPdfApp.Ours -> stringResource(R.string.default_app_ours_body)
            DefaultPdfApp.NotChosen -> stringResource(R.string.default_app_body)
            is DefaultPdfApp.Other -> stringResource(R.string.default_app_other_body, state.label)
        },
        enabled = state != DefaultPdfApp.Ours,
        highlight = true,
        onClick = { chooseDefaultPdfApp(activity) },
    )
}

@Composable
private fun UpdateRows(settings: Settings, app: ReaderApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    SwitchRow(
        icon = R.drawable.ic_update,
        title = stringResource(R.string.update_checks),
        body = stringResource(R.string.update_checks_body),
        checked = settings.updateChecks == true,
        onChange = { app.scope.launch { app.settings.setUpdateChecks(it) } },
    )
    if (settings.updateChecks != true) return
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<UpdateChecker.Result?>(null) }
    val available = settings.availableUpdate
    ActionRow(
        icon = R.drawable.ic_reset,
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
    DefaultPageMode.MatchSystem -> R.string.mode_auto
    DefaultPageMode.Original -> R.string.mode_original
    DefaultPageMode.Paper -> R.string.mode_paper
    DefaultPageMode.Dark -> R.string.mode_dark
    DefaultPageMode.Calm -> R.string.mode_calm
}

private val DefaultPageMode.fixed get() = when (this) {
    DefaultPageMode.MatchSystem -> null
    DefaultPageMode.Original -> PageMode.Original
    DefaultPageMode.Paper -> PageMode.Paper
    DefaultPageMode.Dark -> PageMode.Dark
    DefaultPageMode.Calm -> PageMode.Calm
}

@Composable
private fun Section(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 36.dp, end = 36.dp, top = 24.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) { Column(Modifier.padding(vertical = 4.dp)) { content() } }
}

@Composable
private fun RowIcon(@DrawableRes icon: Int, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Icon(painterResource(icon), null, Modifier.size(24.dp), tint = color)
    Spacer(Modifier.width(16.dp))
}

@Composable
private fun RowText(title: String, body: String?, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Column(modifier.padding(vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = color)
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

@Composable
private fun ActionRow(
    @DrawableRes icon: Int,
    title: String,
    body: String?,
    enabled: Boolean = true,
    highlight: Boolean = false,
    color: Color = Color.Unspecified,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(
            icon,
            when {
                highlight -> MaterialTheme.colorScheme.primary
                color != Color.Unspecified -> color
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        RowText(title, body, color = color)
    }
}

@Composable
private fun SwitchRow(
    @DrawableRes icon: Int, title: String, checked: Boolean, onChange: (Boolean) -> Unit, body: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(icon)
        RowText(title, body, Modifier.weight(1f).padding(end = 16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ThemeRow(selected: AppTheme, onSelect: (AppTheme) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(R.drawable.ic_palette)
            Text(stringResource(R.string.theme), style = MaterialTheme.typography.bodyLarge)
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            AppTheme.entries.forEachIndexed { i, theme ->
                SegmentedButton(
                    selected = theme == selected,
                    onClick = { onSelect(theme) },
                    shape = SegmentedButtonDefaults.itemShape(i, AppTheme.entries.size),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(theme.label), maxLines = 1) }
            }
        }
    }
}
