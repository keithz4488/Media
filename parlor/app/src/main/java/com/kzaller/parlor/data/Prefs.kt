package com.kzaller.parlor.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class Prefs(context: Context) {
    private val store = context.getSharedPreferences("parlor", Context.MODE_PRIVATE)

    private val _sources = MutableStateFlow(
        Source.entries.filter { store.getBoolean("source.${it.name}", it.onByDefault) }.toSet(),
    )
    val sources: StateFlow<Set<Source>> = _sources

    fun setSource(source: Source, on: Boolean) {
        store.edit { putBoolean("source.${source.name}", on) }
        _sources.value = if (on) _sources.value + source else _sources.value - source
    }

    private val _onboarded = MutableStateFlow(store.getBoolean("onboarded", false))
    val onboarded: StateFlow<Boolean> = _onboarded
    fun finishOnboarding() {
        store.edit { putBoolean("onboarded", true) }
        _onboarded.value = true
    }

    private val _clearOriginals = MutableStateFlow(store.getBoolean("clearOriginals", false))
    /** Whether reading a chat here also dismisses the notification it came from. */
    val clearOriginals: StateFlow<Boolean> = _clearOriginals
    fun setClearOriginals(on: Boolean) {
        store.edit { putBoolean("clearOriginals", on) }
        _clearOriginals.value = on
    }

    /** Highest rows already copied from the phone's SMS and MMS stores; -1 before the first import. */
    var lastSmsId: Long
        get() = store.getLong("lastSmsId", -1)
        set(v) = store.edit { putLong("lastSmsId", v) }
    var lastMmsId: Long
        get() = store.getLong("lastMmsId", -1)
        set(v) = store.edit { putLong("lastMmsId", v) }
}
