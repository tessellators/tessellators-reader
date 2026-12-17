package com.tessellators.reader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tessellators.reader.ui.reader.OpenFailedScreen
import com.tessellators.reader.ui.reader.OpeningScreen
import com.tessellators.reader.ui.reader.ReaderScreen
import com.tessellators.reader.ui.reader.ReaderViewModel
import com.tessellators.reader.ui.recents.RecentsScreen
import com.tessellators.reader.ui.theme.ReaderTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        viewModelFactory {
            initializer { MainViewModel((application as ReaderApp).opener, createSavedStateHandle()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            ReaderTheme {
                AppRoot(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri: Uri = intent.data ?: return
        viewModel.open(uri)
    }
}

@Composable
private fun AppRoot(viewModel: MainViewModel) {
    val screen by viewModel.screen.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as ReaderApp
    val readerViewModel: ReaderViewModel = viewModel {
        ReaderViewModel(app.database.documents(), app.pdfLoader, app.thumbnails)
    }
    // Close the open document as soon as the reader is left, not only when the activity dies.
    LaunchedEffect(screen) { if (screen !is Screen.Reader) readerViewModel.release() }
    when (val s = screen) {
        Screen.Recents -> RecentsScreen(
            onOpenUri = viewModel::open,
            onOpenKnown = viewModel::openKnown,
        )
        Screen.Opening -> OpeningScreen()
        Screen.OpenFailed -> {
            BackHandler { viewModel.showRecents() }
            OpenFailedScreen(onBack = viewModel::showRecents)
        }
        is Screen.Reader -> {
            BackHandler { viewModel.showRecents() }
            ReaderScreen(
                fingerprint = s.fingerprint,
                viewModel = readerViewModel,
                onExit = viewModel::showRecents,
            )
        }
    }
}
