/*
 * Mello • Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.eq.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.convx.music.di.MusicStoreScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber

/** A previously captured flow must check the original lease even before the IO cleanup runs. */
@OptIn(kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi::class)
internal class CurrentEqFlow<T>(
    private val source: StateFlow<T>,
    private val closedValue: T,
    private val current: () -> Boolean,
) : StateFlow<T> {
    override val value: T get() = if (current()) source.value else closedValue
    override val replayCache: List<T> get() = listOf(value)
    override suspend fun collect(collector: FlowCollector<T>): Nothing =
        source.collect(FlowCollector { item -> collector.emit(if (current()) item else closedValue) })
}

@Serializable
private data class PrivateTuning(
    val version: Int,
    val presets: List<SavedEQProfile> = emptyList(),
    val activeId: String? = null,
    val outputs: Map<String, String?> = emptyMap(),
)

/** One owner record and one atomic edit for all parts of a tuning selection. */
internal class BoundEqualizer(
    private val owner: MusicStoreScope,
    private val publish: (List<SavedEQProfile>, SavedEQProfile?) -> Unit,
) {
    private val record = stringPreferencesKey("mello.eq.private.v1")
    private val mutex = Mutex()
    private var currentOutput: String? = null

    fun isCurrent(): Boolean = owner.isCurrent()

    fun start() {
        owner.onRetire {
            mutex.withLock {
                currentOutput = null
                publish(emptyList(), null)
            }
        }
        // Do not hit MMKV or block player startup waiting for private preferences.
        owner.scope.launch(Dispatchers.IO) {
            serialized {
                show(read(owner.preferences.data.first()[record]))
            }
        }
    }

    private fun read(raw: String?): EqPresetLedger<SavedEQProfile> {
        owner.requireCurrent()
        val state = if (raw == null) PrivateTuning(version = 1) else Json.decodeFromString<PrivateTuning>(raw)
        require(state.version == 1)
        return EqPresetLedger(owner.lease, state.presets, state.activeId, state.outputs) { it.id }
    }

    private fun show(state: EqPresetLedger<SavedEQProfile>) {
        owner.requireCurrent()
        publish(state.profiles, state.active)
    }

    private suspend fun serialized(operation: suspend () -> Unit) {
        if (!isCurrent()) return
        try {
            mutex.withLock {
                if (isCurrent()) operation()
            }
        } catch (cancelled: CancellationException) {
            if (isCurrent()) throw cancelled
        } catch (_: IOException) {
            // Leave the last committed state alone. Never log the preset or device.
            Timber.w("Music EQ storage unavailable")
        } catch (_: IllegalArgumentException) {
            // Unknown version, malformed JSON or dangling IDs: preserve the record, never reset it.
            Timber.w("Music EQ record not readable")
        }
    }

    suspend fun update(
        switchTo: String? = null,
        change: (EqPresetLedger<SavedEQProfile>, String?) -> Unit,
    ) {
        serialized {
            if (switchTo != null && switchTo == currentOutput) return@serialized
            val nextOutput = switchTo ?: currentOutput
            val committed = owner.preferences.edit { values ->
                val before = values[record]
                val state = read(before)
                change(state, nextOutput)
                owner.requireCurrent()
                val after = PrivateTuning(1, state.profiles, state.activeId, state.outputs)
                if (before != null || after != PrivateTuning(version = 1)) {
                    val encoded = Json.encodeToString(after)
                    if (encoded != before) values[record] = encoded
                }
            }
            owner.requireCurrent()
            currentOutput = nextOutput
            show(read(committed[record]))
        }
    }
}
