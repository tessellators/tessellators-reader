package com.tessellators.reader

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tessellators.reader.doc.DocumentOpener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Top-level destination. Three screens do not need a navigation library. */
sealed interface Screen {
    data object Recents : Screen
    data object Opening : Screen
    data object OpenFailed : Screen
    data class Reader(val fingerprint: String) : Screen
}

class MainViewModel(
    private val opener: DocumentOpener,
    private val saved: SavedStateHandle,
) : ViewModel() {

    private val _screen = MutableStateFlow(restore())
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private fun restore(): Screen =
        saved.get<String>(KEY_READER)?.let { Screen.Reader(it) } ?: Screen.Recents

    private fun go(screen: Screen) {
        _screen.value = screen
        saved[KEY_READER] = (screen as? Screen.Reader)?.fingerprint
    }

    fun open(uri: Uri) {
        go(Screen.Opening)
        viewModelScope.launch {
            when (val r = opener.open(uri)) {
                is DocumentOpener.Result.Opened -> go(Screen.Reader(r.fingerprint))
                DocumentOpener.Result.Failed -> go(Screen.OpenFailed)
            }
        }
    }

    fun openKnown(fingerprint: String) = go(Screen.Reader(fingerprint))

    fun showRecents() = go(Screen.Recents)

    private companion object {
        const val KEY_READER = "reader_fingerprint"
    }
}
