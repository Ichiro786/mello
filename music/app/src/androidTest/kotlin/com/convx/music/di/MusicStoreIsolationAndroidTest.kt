/*
 * Mello · Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.di

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.convx.music.db.DatabaseDao
import com.convx.music.db.InternalDatabase
import com.convx.music.db.MusicDatabase
import com.convx.music.db.entities.SearchHistory
import com.convx.music.db.entities.ArtistEntity
import com.convx.music.models.MediaMetadata
import com.convx.music.playback.PlaybackSnapshotOwner
import com.convx.music.utils.cachedPreferenceSnapshot
import com.convx.music.utils.dataStore
import com.convx.music.utils.get
import com.convx.music.utils.warmPreferenceMirror
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Disposable, offline instrumentation. Real generated Room, DataStore and Koin, no Music auth or playback. */
@RunWith(AndroidJUnit4::class)
class MusicStoreIsolationAndroidTest {
    private class Source(base: Context, private val root: File) :
        ContextWrapper(base), PlaybackSnapshotOwner.Source {
        @Volatile private var lease: Any? = null
        @Volatile private var partition: String? = null
        override fun getApplicationContext(): Context = this
        override fun getNoBackupFilesDir(): File = root
        override fun getFilesDir(): File = root
        override fun getDatabasePath(name: String): File =
            if (File(name).isAbsolute) super.getDatabasePath(name) else File(root, name)
        override fun currentMusicLease(): Any? = lease
        override fun isMusicLeaseCurrent(value: Any) = value === lease
        override fun musicStorageNamespace(value: Any) = partition.takeIf { value === lease }
        fun select(key: String?) {
            lease = null
            partition = key
            lease = key?.let { Any() }
        }
    }

    private class Fixture(val owner: MusicStoreScope) : MusicStoreRegistry.Resources {
        val barrier = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val drained = CompletableDeferred<Boolean>()
        override fun start() {
            // Install actual app module definitions; avoid starting observers or any network requests.
            owner.openGraph()
            owner.onRetire { started.complete(Unit); barrier.await() }
        }
        override fun retire(completion: MusicStoreRegistry.Completion) {
            owner.retire { ok -> completion.complete(ok); drained.complete(ok) }
        }
    }

    @Test fun roomPreferencesAndUnboundRoutesAreIsolated() = runBlocking(Dispatchers.IO) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val root = Files.createTempDirectory(app.noBackupFilesDir.toPath(), "music-store-test-").toFile()
        val source = Source(app, root)
        val legacyDb = File(root, "song.db").apply { writeText("untouched-db") }
        val legacyPreferences = File(root, "datastore/settings.preferences_pb").apply {
            parentFile!!.mkdirs()
            writeText("untouched-settings")
        }
        val jobs = ArrayDeque<Runnable>()
        val registry = MusicStoreRegistry<Fixture> { jobs.add(it) }
        val key = stringPreferencesKey("fixture-only")
        val guest = "g_" + UUID.randomUUID()
        val a = "p_" + UUID.randomUUID()
        val b = "p_" + UUID.randomUUID()
        val seen = mutableMapOf<String, String>()

        fun capture(): Fixture? {
            var selected: Fixture? = null
            instrumentation.runOnMainSync {
                selected = registry.capture(PlaybackSnapshotOwner.bind(source, true)) { lease ->
                    Fixture(MusicStoreScope(source, lease))
                }
            }
            return selected
        }

        suspend fun assertDenied(context: Context) {
            assertSame(ClosedMusicPreferences, context.dataStore)
            assertNull(context.dataStore[key])
            assertTrue(runCatching { context.dataStore.edit { it[key] = "no" } }.exceptionOrNull() is CancellationException)
            assertTrue(runCatching { InternalDatabase.newInstance(context) }.exceptionOrNull() is CancellationException)
        }

        assertNull(capture())
        assertDenied(source)
        var previous: MusicDatabase? = null
        val steps = listOf(guest to "guest", a to "A", b to "B", a to "A", guest to "guest")
        source.select(guest)
        for ((index, step) in steps.withIndex()) {
            val (partition, label) = step
            val fixture = requireNotNull(capture())
            val owner = fixture.owner
            val context = owner.context
            val db = owner.resolve<MusicDatabase>()
            val helper = db.openHelper
            val preferences = context.dataStore
            assertSame(fixture, capture())
            assertSame(owner, owner.resolve<MusicStoreScope>())
            assertSame(context, owner.resolve<Context>())
            assertSame(owner.database, db)
            assertSame(db, owner.resolve<DatabaseDao>())
            assertSame(db.delegate, owner.resolve<InternalDatabase>())
            assertSame(db, InternalDatabase.newInstance(context))
            assertSame(preferences, owner.preferences)
            assertNotSame(previous, db)
            assertDenied(source)
            assertTrue(runCatching { InternalDatabase.newInstance(context, "external.db") }.isFailure)
            val oldGeneration = seen.put(partition, owner.generation)
            if (oldGeneration == null) {
                assertTrue(db.searchHistory().first().isEmpty())
                assertNull(preferences.data.first()[key])
                db.insert(SearchHistory(query = label))
                db.insert(ArtistEntity(id = "local-" + label, name = "Twin artist"))
                preferences.edit { it[key] = label }
            } else {
                assertNotEquals(oldGeneration, owner.generation)
            }
            // Exercise the actual generated DAO import lookup, not just its host-side identity map.
            val songId = "fixture-" + index
            db.insert(
                MediaMetadata(
                    id = songId,
                    title = "Fixture",
                    artists = listOf(MediaMetadata.Artist(id = null, name = "Twin artist")),
                    duration = 3,
                ),
            )
            assertEquals("local-" + label, db.songArtistMap(songId).single().artistId)
            preferences.warmPreferenceMirror()
            assertNull(preferences.cachedPreferenceSnapshot())
            assertEquals(label, preferences[key])
            assertEquals(listOf(label), db.searchHistory().first().map { it.query })
            assertEquals(owner.lease.checkedRoom(root).canonicalPath, File(requireNotNull(helper.writableDatabase.path)).canonicalPath)
            assertTrue(owner.lease.checkedPreferences(root).isFile)
            previous = db

            source.select(null)
            assertTrue(registry.revokeEmbedded())
            assertNull(capture())
            assertFalse(owner.isCurrent())
            assertDenied(context)
            assertTrue(runCatching { preferences.data.first() }.exceptionOrNull() is CancellationException)
            assertTrue(runCatching { preferences.edit { it[key] = "stale write" } }.exceptionOrNull() is CancellationException)
            assertTrue(runCatching { helper.writableDatabase }.isFailure)
            val next = steps.getOrNull(index + 1)?.first
            source.select(next)
            assertNull(capture())
            instrumentation.runOnMainSync { jobs.remove().run() }
            withTimeout(10_000L) { fixture.started.await() }
            assertNull(capture())
            fixture.barrier.complete(Unit)
            assertTrue(withTimeout(10_000L) { fixture.drained.await() })
            assertTrue(owner.queries.isTerminated && owner.transactions.isTerminated)
            assertTrue(runCatching { helper.writableDatabase }.isFailure)
            assertTrue(runCatching { owner.resolve<MusicDatabase>() }.isFailure)
        }
        assertNull(capture())
        assertEquals(3, seen.size)
        assertEquals("untouched-db", legacyDb.readText())
        assertEquals("untouched-settings", legacyPreferences.readText())
        check(root.deleteRecursively()) // The unique fixture subdirectory, after every scope drained.
    }
}
