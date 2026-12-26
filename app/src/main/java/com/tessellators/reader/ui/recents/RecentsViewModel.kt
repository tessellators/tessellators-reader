package com.tessellators.reader.ui.recents

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tessellators.reader.data.DocumentDao
import com.tessellators.reader.data.DocumentEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RecentsViewModel(private val dao: DocumentDao) : ViewModel() {

    /** null until the first database emission, so the empty state never flashes. */
    val recents: StateFlow<List<DocumentEntity>?> =
        dao.recents().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val hasHistory: StateFlow<Boolean> =
        dao.hasHistory().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun hide(fingerprint: String) = viewModelScope.launch { dao.setHidden(fingerprint, true) }

    fun pin(fingerprint: String, pinned: Boolean) = viewModelScope.launch { dao.setPinned(fingerprint, pinned) }

    fun unhide(fingerprint: String) = viewModelScope.launch { dao.setHidden(fingerprint, false) }
}
