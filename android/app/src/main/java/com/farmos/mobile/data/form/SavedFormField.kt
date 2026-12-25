package com.farmos.mobile.data.form

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.StateFlow

/**
 * SRP A3.3: a form value stored in SavedStateHandle so typed input survives turning the
 * device (activity recreation) and process death. The screen observes [flow] and writes
 * [value]; Android saves the handle with the screen's state.
 */
class SavedFormField<T>(private val handle: SavedStateHandle, private val key: String, initial: T) {
    val flow: StateFlow<T> = handle.getStateFlow(key, initial)

    var value: T
        get() = flow.value
        set(v) {
            handle[key] = v
        }
}
