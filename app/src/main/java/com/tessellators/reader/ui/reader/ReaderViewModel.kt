package com.tessellators.reader.ui.reader

import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.pdf.PdfDocument
import androidx.pdf.PdfLoader
import androidx.pdf.PdfPasswordException
import com.tessellators.reader.data.DocumentDao
import com.tessellators.reader.doc.ThumbnailStore
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Ready(val document: PdfDocument, val title: String) : ReaderState
    data object PasswordRequired : ReaderState
    data object Failed : ReaderState
}

/**
 * Holds the open document. Scoped to the activity so it survives rotation; [bind] switches
 * documents and [release] closes the current one when the reader is left.
 */
class ReaderViewModel(
    private val dao: DocumentDao,
    private val loader: PdfLoader,
    private val thumbnails: ThumbnailStore,
) : ViewModel() {

    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    private var boundFingerprint: String? = null
    private var loadJob: Job? = null

    fun bind(fingerprint: String) {
        if (fingerprint == boundFingerprint) return
        release()
        boundFingerprint = fingerprint
        _state.value = ReaderState.Loading
        loadJob = viewModelScope.launch {
            val entity = dao.get(fingerprint)
            if (entity == null) {
                _state.value = ReaderState.Failed
                return@launch
            }
            val document = try {
                loader.openDocument(entity.uri.toUri())
            } catch (e: PdfPasswordException) {
                _state.value = ReaderState.PasswordRequired
                return@launch
            } catch (e: IOException) {
                _state.value = ReaderState.Failed
                return@launch
            } catch (e: SecurityException) {
                _state.value = ReaderState.Failed
                return@launch
            } catch (e: IllegalArgumentException) {
                _state.value = ReaderState.Failed
                return@launch
            }
            _state.value = ReaderState.Ready(document, entity.displayName.removeSuffix(".pdf"))
            if (entity.pageCount != document.pageCount) dao.setPageCount(fingerprint, document.pageCount)
            try {
                thumbnails.ensure(fingerprint, document)
            } catch (e: Exception) {
                // A missing thumbnail is cosmetic; never fail the reader for it.
            }
        }
    }

    fun release() {
        loadJob?.cancel()
        loadJob = null
        (_state.value as? ReaderState.Ready)?.document?.close()
        _state.value = ReaderState.Loading
        boundFingerprint = null
    }

    override fun onCleared() {
        release()
    }
}
