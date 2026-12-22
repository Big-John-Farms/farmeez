package com.farmos.mobile.feature.alarms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farmos.mobile.data.alarms.AlarmCheck
import com.farmos.mobile.data.alarms.AlarmSource
import com.farmos.mobile.data.alarms.HubAlarm
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AlarmUiState(
    /** Starts as Offline (unknown), never as all-clear. */
    val check: AlarmCheck = AlarmCheck.Offline,
    val ringing: HubAlarm? = null,
    val bar: List<HubAlarm> = emptyList(),
    val ackError: Boolean = false,
    val acking: Boolean = false,
    val checking: Boolean = true
)

/**
 * Keeps the urgent alarm in front of the user while the app is open.
 *
 * Ringing is suppressed for [RESUPPRESS_MS] after "I'm going" was saved; when the
 * Hub still says `rings` after that, it rings again. A failed acknowledge keeps
 * ringing and says it was not saved (nothing is queued).
 */
@HiltViewModel
class AlarmViewModel @Inject constructor(
    private val source: AlarmSource
) : ViewModel() {

    private val _state = MutableStateFlow(AlarmUiState())
    val state: StateFlow<AlarmUiState> = _state.asStateFlow()

    /** Set by tests; a real phone uses the wall clock. */
    var now: () -> Long = { System.currentTimeMillis() }
    private val suppressedUntil = mutableMapOf<Int, Long>()
    private var loop: Job? = null

    fun start(pollMs: Long = POLL_MS) {
        if (loop != null) return
        loop = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(pollMs)
            }
        }
    }

    suspend fun refresh() {
        val check = source.check()
        val current = _state.value
        when (check) {
            is AlarmCheck.Active -> {
                val alarms = check.alarms
                val ringing = alarms.firstOrNull { !isSuppressed(it.id) }
                _state.value = current.copy(
                    check = check, bar = alarms, ringing = ringing, checking = false,
                    ackError = current.ackError && ringing?.id == current.ringing?.id
                )
            }
            AlarmCheck.Clear -> {
                suppressedUntil.clear()
                _state.value = AlarmUiState(check = AlarmCheck.Clear, checking = false)
            }
            AlarmCheck.Offline -> {
                // Keep a ringing alarm ringing: silence must not look like safety.
                _state.value = current.copy(check = AlarmCheck.Offline, checking = false)
            }
        }
    }

    fun acknowledge() {
        val alarm = _state.value.ringing ?: return
        if (_state.value.acking) return
        _state.value = _state.value.copy(acking = true, ackError = false)
        viewModelScope.launch {
            val result = source.acknowledge(alarm.id)
            val current = _state.value
            if (result.isSuccess) {
                suppressedUntil[alarm.id] = now() + RESUPPRESS_MS
                // The bar stays until the Hub resolves the alert; only the ringing stops.
                _state.value = current.copy(ringing = null, acking = false, ackError = false)
            } else {
                // Not saved: keep ringing and say so; never pretend or queue it.
                _state.value = current.copy(acking = false, ackError = true)
            }
        }
    }

    private fun isSuppressed(id: Int): Boolean {
        val until = suppressedUntil[id] ?: return false
        if (now() >= until) {
            suppressedUntil.remove(id)
            return false
        }
        return true
    }

    companion object {
        const val POLL_MS = 30_000L
        const val RESUPPRESS_MS = 10 * 60 * 1000L
    }
}
