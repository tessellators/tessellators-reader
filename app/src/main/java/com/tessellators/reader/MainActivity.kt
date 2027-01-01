package com.tessellators.reader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tessellators.reader.settings.AppTheme
import com.tessellators.reader.ui.reader.OpenFailedScreen
import com.tessellators.reader.ui.reader.OpeningScreen
import com.tessellators.reader.ui.reader.ReaderScreen
import com.tessellators.reader.ui.reader.ReaderViewModel
import com.tessellators.reader.ui.reader.setBarIcons
import com.tessellators.reader.ui.recents.RecentsScreen
import com.tessellators.reader.ui.settings.SettingsScreen
import com.tessellators.reader.ui.theme.ReaderTheme

class MainActivity : ComponentActivity() {

    /** Set by the reader while volume keys turn pages; true means forward. */
    var onVolumeKey: ((forward: Boolean) -> Unit)? = null

    private val viewModel: MainViewModel by viewModels {
        viewModelFactory {
            initializer {
                val app = application as ReaderApp
                MainViewModel(app.opener, app.database.documents(), app.openingMark, createSavedStateHandle())
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            // Reopened from the system's recent apps: a temporary file permission is long gone.
            val replayed = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            val uri = if (replayed) null else intent.pdfUri()
            if (uri != null) viewModel.openAtStart(uri) else viewModel.openLast()
        }
        setContent { AppRoot(this, viewModel) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.pdfUri()?.let(viewModel::open)
    }

    override fun onStart() {
        super.onStart()
        (application as ReaderApp).openingMark.resume()
    }

    override fun onStop() {
        super.onStop()
        (application as ReaderApp).openingMark.pause()
    }

    /** "Open with" and "Share to" both hand over one document. */
    private fun Intent.pdfUri(): Uri? = when (action) {
        Intent.ACTION_VIEW -> data
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val turn = onVolumeKey
        if (turn == null || !isVolumeKey(keyCode)) return super.onKeyDown(keyCode, event)
        turn(keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        return true
    }

    /** Also swallows the release, so the volume panel stays away. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
        (onVolumeKey != null && isVolumeKey(keyCode)) || super.onKeyUp(keyCode, event)

    private fun isVolumeKey(code: Int) = code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP
}

@Composable
private fun AppRoot(activity: MainActivity, viewModel: MainViewModel) {
    val app = activity.application as ReaderApp
    // Nothing is drawn until settings are read, so the wrong theme never flashes.
    val settings = app.settings.settings.collectAsStateWithLifecycle(null).value ?: return
    val dark = when (settings.theme) {
        AppTheme.System -> isSystemInDarkTheme()
        AppTheme.Light -> false
        AppTheme.Dark -> true
    }
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val lastFailed by viewModel.lastFailed.collectAsStateWithLifecycle()
    val settingsOpen by viewModel.settingsOpen.collectAsStateWithLifecycle()
    val readerViewModel: ReaderViewModel = viewModel { ReaderViewModel(app) }

    LaunchedEffect(dark) { setBarIcons(activity, dark) }
    // Close the open document as soon as the reader is left, not only when the activity dies.
    LaunchedEffect(screen) { if (screen !is Screen.Reader) readerViewModel.release() }

    ReaderTheme(dark) {
        if (settingsOpen) {
            BackHandler { viewModel.showSettings(false) }
            SettingsScreen(
                settings = settings,
                onBack = { viewModel.showSettings(false) },
            )
            return@ReaderTheme
        }
        when (val s = screen) {
            Screen.Recents -> RecentsScreen(
                onOpenUri = viewModel::open,
                onOpenKnown = viewModel::openKnown,
                onSettings = { viewModel.showSettings(true) },
                settings = settings,
                lastFailed = lastFailed,
            )
            Screen.Opening -> {
                BackHandler { viewModel.showRecents() }
                OpeningScreen()
            }
            Screen.OpenFailed -> {
                BackHandler { viewModel.showRecents() }
                OpenFailedScreen(onBack = viewModel::showRecents)
            }
            is Screen.Reader -> ReaderScreen(
                fingerprint = s.fingerprint,
                viewModel = readerViewModel,
                settings = settings,
                darkTheme = dark,
                onSettings = { viewModel.showSettings(true) },
                onExit = viewModel::showRecents,
            )
        }
    }
}
