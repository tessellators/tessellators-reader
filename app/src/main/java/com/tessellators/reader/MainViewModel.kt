package com.tessellators.reader

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tessellators.reader.data.DocumentDao
import com.tessellators.reader.doc.DocumentOpener
import com.tessellators.reader.doc.Fingerprint
import com.tessellators.reader.doc.OpeningMark
import kotlinx.coroutines.Job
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
    private val dao: DocumentDao,
    private val mark: OpeningMark,
    private val saved: SavedStateHandle,
) : ViewModel() {

    /** The app ended while it was opening a file, so that file is not opened again without being asked for. */
    private val _lastFailed = MutableStateFlow(false)
    val lastFailed: StateFlow<Boolean> = _lastFailed.asStateFlow()

    private val _screen = MutableStateFlow(restore())
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    /** Settings lie on top of the current screen, so closing them returns to the same place. */
    val settingsOpen: StateFlow<Boolean> = saved.getStateFlow(KEY_SETTINGS, false)

    private var opening: Job? = null

    private fun restore(): Screen {
        val fingerprint = saved.get<String>(KEY_READER) ?: return Screen.Recents
        val stuck = mark.left() ?: return Screen.Reader(fingerprint)
        saved[KEY_READER] = null
        reportStuck(stuck)
        return Screen.Recents
    }

    /** The mark stays until something is opened, so that every start until then leads to Recents. */
    private fun reportStuck(stuck: String) {
        _lastFailed.value = true
        if (stuck.isEmpty()) mark.forgetLeft()
    }

    /** A file that was removed from Recents since then is not opened by itself anyway. */
    private suspend fun stillStuck(stuck: String) = stuck.isEmpty() || dao.isListed(stuck)

    private fun go(screen: Screen) {
        if (screen != Screen.Recents) _lastFailed.value = false
        if (screen == Screen.Recents || screen == Screen.OpenFailed) mark.end()
        _screen.value = screen
        saved[KEY_READER] = (screen as? Screen.Reader)?.fingerprint
    }

    private fun opening(resolve: suspend () -> Screen) {
        opening?.cancel()
        showSettings(false)
        mark.begin()
        go(Screen.Opening)
        opening = viewModelScope.launch { go(resolve()) }
    }

    fun open(uri: Uri) = opening {
        when (val r = opener.open(uri)) {
            is DocumentOpener.Result.Opened -> Screen.Reader(r.fingerprint)
            DocumentOpener.Result.NoPermission, DocumentOpener.Result.Failed -> Screen.OpenFailed
        }
    }

    /**
     * After an app update, the icon starts the app with the request that opened it last, whose permission is gone.
     * That is a normal start, so it leads back to the last page and not to an error.
     */
    fun openAtStart(uri: Uri) {
        val stuck = mark.left()
        opening {
            when (val r = opener.open(uri)) {
                is DocumentOpener.Result.Opened -> Screen.Reader(r.fingerprint)
                DocumentOpener.Result.NoPermission -> if (stuck != null && stillStuck(stuck)) {
                    _lastFailed.value = true
                    Screen.Recents
                } else {
                    last()
                }
                DocumentOpener.Result.Failed -> Screen.OpenFailed
            }
        }
    }

    /** Started from the home screen: straight back to the page the user left, unless opening it ended the app. */
    fun openLast() {
        val stuck = mark.left() ?: return opening { last() }
        viewModelScope.launch {
            if (stillStuck(stuck)) return@launch reportStuck(stuck)
            mark.forgetLeft()
            opening { last() }
        }
    }

    private suspend fun last() = dao.mostRecent()?.let { Screen.Reader(opener.renew(it.fingerprint)) } ?: Screen.Recents

    fun openKnown(fingerprint: String) {
        if (!Fingerprint.isOld(fingerprint)) {
            viewModelScope.launch { dao.touch(fingerprint, System.currentTimeMillis()) }
            return go(Screen.Reader(fingerprint))
        }
        opening {
            val renewed = opener.renew(fingerprint)
            dao.touch(renewed, System.currentTimeMillis())
            Screen.Reader(renewed)
        }
    }

    fun showRecents() {
        opening?.cancel()
        go(Screen.Recents)
    }

    fun showSettings(open: Boolean) {
        saved[KEY_SETTINGS] = open
    }

    private companion object {
        const val KEY_READER = "reader_fingerprint"
        const val KEY_SETTINGS = "settings_open"
    }
}
