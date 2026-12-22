package com.farmos.mobile.feature.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.sync.FirstSyncPrompt
import com.farmos.mobile.data.sync.FirstSyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class FirstSyncViewModel @Inject constructor(
    private val repository: FirstSyncRepository
) : ViewModel() {
    val prompt: StateFlow<FirstSyncPrompt> = repository.prompt.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), FirstSyncPrompt()
    )

    fun uploadAll() = viewModelScope.launch { repository.uploadAll() }
    fun notNow() = viewModelScope.launch { repository.notNow() }
}
