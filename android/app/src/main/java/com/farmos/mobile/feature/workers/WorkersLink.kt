package com.farmos.mobile.feature.workers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.R
import com.farmos.mobile.data.local.dao.HubUserDao
import com.farmos.mobile.data.local.dao.SyncKvDao
import com.farmos.mobile.data.local.entity.HubUserEntity
import com.farmos.mobile.data.local.entity.WorkerEntity
import com.farmos.mobile.data.repository.WorkerRepository
import com.farmos.mobile.utils.personDisplayName
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class WorkersLinkViewModel @Inject constructor(
    private val workerRepository: WorkerRepository,
    private val hubUserDao: HubUserDao,
    syncKvDao: SyncKvDao
) : ViewModel() {

    val paired: StateFlow<Boolean> = syncKvDao.observeAll()
        .map { rows -> rows.any { it.key == "device_id" && it.value.isNotBlank() } }
        .onStart { emit(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val workers: StateFlow<List<WorkerEntity>> = workerRepository.getActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _hubUsers = MutableStateFlow<List<HubUserEntity>>(emptyList())
    val hubUsers: StateFlow<List<HubUserEntity>> = _hubUsers

    init {
        viewModelScope.launch {
            _hubUsers.value = runCatching { hubUserDao.getAll() }.getOrDefault(emptyList())
        }
    }

    fun link(workerId: String, hubUserId: String?) {
        viewModelScope.launch {
            val worker = workerRepository.getById(workerId) ?: return@launch
            workerRepository.update(worker.copy(hubUserId = hubUserId))
        }
    }
}

/** Owner/manager screen mapping each local helper to a Hub user (one-time link). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkersLinkScreen(
    viewModel: WorkersLinkViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val workers by viewModel.workers.collectAsState()
    val hubUsers by viewModel.hubUsers.collectAsState()

    Column(Modifier.fillMaxSize()) {
        com.farmos.mobile.ui.design5.D5NavBar(
            backLabel = stringResource(R.string.d5_farm),
            title = null,
            onBack = onBack
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            com.farmos.mobile.ui.design5.D5LargeTitle(stringResource(R.string.link_workers_title))
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.link_workers_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (hubUsers.isEmpty()) {
                Text(
                    text = stringResource(R.string.link_workers_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            workers.forEach { worker ->
                var expanded by remember(worker.id) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = personDisplayName(worker.name, worker.nickname),
                        style = MaterialTheme.typography.titleSmall
                    )
                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = it }
                    ) {
                        OutlinedTextField(
                            value = hubUsers.firstOrNull { it.id == worker.hubUserId }
                                ?.let { personDisplayName(it.displayName, it.nickname) }
                                ?: stringResource(R.string.link_workers_none),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.link_hub_user)) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                            },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.link_workers_none)) },
                                onClick = {
                                    viewModel.link(worker.id, null)
                                    expanded = false
                                }
                            )
                            hubUsers.forEach { user ->
                                DropdownMenuItem(
                                    text = { Text(personDisplayName(user.displayName, user.nickname)) },
                                    onClick = {
                                        viewModel.link(worker.id, user.id)
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
