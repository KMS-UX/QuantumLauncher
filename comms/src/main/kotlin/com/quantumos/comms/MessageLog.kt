package com.quantumos.comms

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executor

/**
 * Every message COMMS holds, and its copy on storage.
 *
 * It belongs to the app, not to the screen. A screen that is closing and one that is opening can
 * overlap, and with a log each the older one would save over what the newer one had received.
 *
 * [io] must run its tasks one at a time and in order.
 */
class MessageLog(
    private val store: MessageStore,
    private val io: Executor,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    data class State(
        val entries: List<LogEntry> = emptyList(),
        /** False until the saved messages have been read. Nothing is written before that. */
        val loaded: Boolean = false,
        val saveFailed: Boolean = false,
        /** Part of the saved log couldn't be read. The original file was kept. */
        val damaged: Boolean = false,
        /** Older messages were dropped because the log is full. */
        val full: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val lock = Any()
    private var lastId = 0L
    private var saveQueued = false

    init {
        io.execute { load() }
    }

    fun add(
        from: String,
        to: String,
        text: String,
        outgoing: Boolean,
        thread: String? = null,
        delivery: Delivery? = null,
    ): LogEntry = synchronized(lock) {
        val entry = LogEntry(newId(), clock(), from, to, text, outgoing, thread, delivery)
        change { it + entry }
        entry
    }

    fun setDelivery(id: Long, delivery: Delivery) = change { all ->
        all.map { if (it.id == id) it.copy(delivery = delivery) else it }
    }

    /** Closes a unit's channel. Its messages stay in the net-wide log. */
    fun closeThread(callsign: String) = change { all ->
        all.map { if (it.thread == callsign) it.copy(thread = null) else it }
    }

    /** Erases every message, here and on storage. */
    fun clear() {
        synchronized(lock) {
            if (!_state.value.loaded) return
            _state.update { it.copy(entries = emptyList(), damaged = false, full = false) }
        }
        io.execute {
            val gone = store.clear()
            _state.update { it.copy(saveFailed = !gone) }
        }
    }

    private fun change(edit: (List<LogEntry>) -> List<LogEntry>) = synchronized(lock) {
        val before = _state.value.entries
        val edited = edit(before)
        if (edited == before) return@synchronized
        val after = trim(edited)
        _state.update { it.copy(entries = after, full = it.full || after.size < edited.size) }
        queueSave()
    }

    private fun load() {
        val saved = store.load()
        synchronized(lock) {
            val early = _state.value.entries
            val taken = early.mapTo(mutableSetOf()) { it.id }
            lastId = maxOf(lastId, saved.entries.maxOfOrNull { it.id } ?: 0L)
            val old = saved.entries.map { e ->
                // Two messages with one id would crash the list that shows them.
                val entry = if (taken.add(e.id)) e else e.copy(id = newId())
                entry.copy(delivery = entry.delivery?.interrupted())
            }
            val all = trim(old + early)
            _state.update {
                it.copy(
                    entries = all, loaded = true, damaged = saved.damaged,
                    full = it.full || all.size >= MAX_MESSAGES,
                )
            }
            if (all != saved.entries) queueSave()
        }
    }

    private fun newId(): Long {
        lastId = maxOf(lastId + 1, clock())
        return lastId
    }

    /** Several changes close together become one write. Call with [lock] held. */
    private fun queueSave() {
        if (!_state.value.loaded || saveQueued) return
        saveQueued = true
        io.execute {
            val entries = synchronized(lock) {
                saveQueued = false
                _state.value.entries
            }
            val saved = store.save(entries)
            _state.update { it.copy(saveFailed = !saved) }
        }
    }

    private fun trim(entries: List<LogEntry>): List<LogEntry> {
        var from = (entries.size - MAX_MESSAGES).coerceAtLeast(0)
        var characters = (from until entries.size).sumOf { entries[it].text.length }
        while (characters > MAX_CHARACTERS && from < entries.lastIndex) {
            characters -= entries[from].text.length
            from += 1
        }
        return if (from == 0) entries else entries.subList(from, entries.size).toList()
    }

    companion object {
        const val MAX_MESSAGES = 1_000

        /** The whole file is written each time, so this keeps a write small. */
        const val MAX_CHARACTERS = 400_000
    }
}
