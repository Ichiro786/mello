/*
 * Mello · Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking

/** Embedded preferences never touch the legacy settings delegate or its process-wide mirror. */
internal class OwnerPreferences(
    private val lease: MusicStoreLease,
    noBackup: File,
    scope: CoroutineScope,
) : DataStore<Preferences> {
    private val target by lazy {
        lease.requireCurrent()
        PreferenceDataStoreFactory.create(scope = scope, produceFile = { lease.checkedPreferences(noBackup) })
    }

    override val data: Flow<Preferences> = flow {
        lease.requireCurrent()
        target.data.collect { value ->
            lease.requireCurrent()
            emit(value)
        }
    }

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
        lease.requireCurrent()
        val result = target.updateData { old ->
            lease.requireCurrent()
            val next = transform(old)
            lease.requireCurrent()
            next
        }
        lease.requireCurrent()
        return result
    }

    /** Keep the legacy synchronous API without adding a second cross-owner cache. */
    fun readOnce(): Preferences {
        if (!lease.isCurrent) return emptyPreferences()
        return try {
            val result = runBlocking { data.first() }
            if (lease.isCurrent) result else emptyPreferences()
        } catch (cancelled: CancellationException) {
            if (lease.isCurrent) throw cancelled
            emptyPreferences()
        }
    }
}

/** No backing file. Old jobs cannot redirect to the current profile or the global store. */
internal object ClosedMusicPreferences : DataStore<Preferences> {
    override val data: Flow<Preferences> = flow { throw CancellationException("Music storage closed") }

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
        throw CancellationException("Music storage closed")
}
