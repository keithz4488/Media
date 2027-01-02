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

    private val _alerts = MutableStateFlow(store.getBoolean("alerts", true))
    /** Whether Textris announces new messages itself. Android's own permission comes first. */
    val alerts: StateFlow<Boolean> = _alerts
    fun setAlerts(on: Boolean) {
        store.edit { putBoolean("alerts", on) }
        _alerts.value = on
    }

    private val _hideOriginals = MutableStateFlow(store.getBoolean("hideOriginals", false))
    /** Whether the original app's notification is put away once ours is showing. */
    val hideOriginals: StateFlow<Boolean> = _hideOriginals
    fun setHideOriginals(on: Boolean) {
        store.edit { putBoolean("hideOriginals", on) }
        _hideOriginals.value = on
    }

    private val _extras = MutableStateFlow(store.getBoolean("extras", true))
    /** Confetti and the other playful animations. */
    val extras: StateFlow<Boolean> = _extras
    fun setExtras(on: Boolean) {
        store.edit { putBoolean("extras", on) }
        _extras.value = on
    }

    private val _best = MutableStateFlow(store.getInt("best", 0))
    /** The hidden game's high score. */
    val best: StateFlow<Int> = _best
    fun scored(points: Int) {
        if (points <= _best.value) return
        store.edit { putInt("best", points) }
        _best.value = points
    }

    private val _theme = MutableStateFlow(GameTheme.entries.firstOrNull { it.name == store.getString("theme", null) } ?: GameTheme.VAPOR)
    val theme: StateFlow<GameTheme> = _theme
    fun setTheme(theme: GameTheme) {
        store.edit { putString("theme", theme.name) }
        _theme.value = theme
    }

    /** Who you are in an export file, learned from one that makes it clear: a name or an id. */
    fun me(source: Source): String? = store.getString("me.${source.name}", null)
    fun setMe(source: Source, who: String) = store.edit { putString("me.${source.name}", who) }

    /** Who a group started here is for, in case the phone forgets a thread nobody has written in yet. */
    fun startedWith(threadId: Long): List<String> = store.getString("started.$threadId", null)?.split(' ').orEmpty()
    fun setStartedWith(threadId: Long, people: List<String>) = store.edit { putString("started.$threadId", people.joinToString(" ")) }
    /** Threads whose older texts have been brought in, or should not be. */
    fun filled(threadId: Long) = store.getBoolean("filled.$threadId", false)
    fun setFilled(threadId: Long) = store.edit { putBoolean("filled.$threadId", true) }

    fun forgetThreads() = store.edit { store.all.keys.filter { it.startsWith("started.") || it.startsWith("filled.") }.forEach { remove(it) } }

    /** Whether texts copied before Textris could show videos and the like have been looked through for them. */
    var mediaFilledIn: Boolean
        get() = store.getBoolean("mediaFilledIn", false)
        set(v) = store.edit { putBoolean("mediaFilledIn", v) }

    /** Highest rows already copied from the phone's SMS and MMS stores; -1 before the first import. */
    var lastSmsId: Long
        get() = store.getLong("lastSmsId", -1)
        set(v) = store.edit { putLong("lastSmsId", v) }
    var lastMmsId: Long
        get() = store.getLong("lastMmsId", -1)
        set(v) = store.edit { putLong("lastMmsId", v) }
}
