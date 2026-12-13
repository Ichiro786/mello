/*
 * Mello • Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.eq.data

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.convx.music.di.MusicStoreRegistry
import com.convx.music.di.MusicStoreScope
import com.convx.music.eq.EqualizerService
import com.convx.music.playback.PlaybackSnapshotOwner
import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Disposable, offline test application. Never read or seed an existing MMKV file. */
@RunWith(AndroidJUnit4::class)
class PrivateEqualizerAndroidTest {
    private class Source(base: Context, private val root: File) :
        ContextWrapper(base), PlaybackSnapshotOwner.Source {
        @Volatile private var token: Any? = null
        @Volatile private var partition: String? = null
        override fun getApplicationContext(): Context = this
        override fun getNoBackupFilesDir(): File = root
        override fun getFilesDir(): File = root
        override fun currentMusicLease(): Any? = token
        override fun isMusicLeaseCurrent(value: Any) = token === value
        override fun musicStorageNamespace(value: Any) = partition.takeIf { token === value }
        fun select(next: String?) {
            token = null
            partition = next
            token = next?.let { Any() }
        }
    }

    private class Graph(val owner: MusicStoreScope) : MusicStoreRegistry.Resources {
        val done = CompletableDeferred<Boolean>()
        override fun start() = owner.openGraph()
        override fun retire(completion: MusicStoreRegistry.Completion) {
            owner.retire { ok -> completion.complete(ok); done.complete(ok) }
        }
    }

    private fun preset(label: String) = SavedEQProfile(
        id = "same-id",
        name = label,
        deviceModel = "fixture",
        bands = listOf(ParametricEQBand(frequency = 900.0, gain = -1.5)),
        preamp = -2.0,
        isCustom = true,
        addedTimestamp = 11L,
    )

    @Test fun embeddedPresetsArePersistentButNeverGlobal() = runBlocking(Dispatchers.IO) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val root = Files.createTempDirectory(app.noBackupFilesDir.toPath(), "private-eq-test-").toFile()
        val source = Source(app, root)
        val main = InstrumentationRegistry.getInstrumentation()
        val queue = ArrayDeque<Runnable>()
        val registry = MusicStoreRegistry<Graph> { queue.add(it) }
        val record = stringPreferencesKey("mello.eq.private.v1")
        fun capture(): Graph? {
            var graph: Graph? = null
            main.runOnMainSync {
                graph = registry.capture(PlaybackSnapshotOwner.bind(source, true)) { lease ->
                    Graph(MusicStoreScope(source, lease))
                }
            }
            return graph
        }

        suspend fun close(graph: Graph) {
            source.select(null)
            assertTrue(registry.revokeEmbedded())
            assertNull(capture())
            main.runOnMainSync { queue.remove().run() }
            assertTrue(withTimeout(10_000L) { graph.done.await() })
        }

        val unbound = EQProfileRepository(source)
        unbound.saveAndActivate(preset("never"))
        assertTrue(unbound.getAllProfiles().isEmpty())
        assertNull(unbound.getActiveProfile())
        assertNull(capture())
        val guest = "g_" + UUID.randomUUID()
        val a = "p_" + UUID.randomUUID()
        val b = "p_" + UUID.randomUUID()
        val seen = mutableSetOf<String>()
        var stale: EQProfileRepository? = null
        for ((key, label) in listOf(guest to "guest", a to "A", b to "B", a to "A", guest to "guest")) {
            source.select(key)
            val graph = requireNotNull(capture())
            val scope = graph.owner
            val target = scope.resolve<EQProfileRepository>()
            // Register the same owner-exit cleanup as the service, without launching a player.
            assertFalse(scope.resolve<EqualizerService>().isInitialized())
            val visible = target.profiles
            val enabled = target.activeProfile
            val expected = preset(label)
            val initial = scope.preferences.data.first()[record]
            stale?.saveAndActivate(preset("late"))
            target.switchOutput("speaker")
            if (seen.add(key)) {
                assertNull(initial)
                assertTrue(target.getAllProfiles().isEmpty())
                target.saveAndActivate(expected.copy(name = "temporary"))
                target.saveProfile(expected)
                target.switchOutput("hdmi")
                target.setActiveProfile(null)
                target.switchOutput("speaker")
                assertEquals(expected, target.getActiveProfile())
                val other = expected.copy(id = "ephemeral", name = "second")
                target.switchOutput("headphones")
                target.saveAndActivate(other)
                target.deleteProfile(other.id)
                target.saveProfile(other)
                target.switchOutput("speaker")
                target.switchOutput("headphones")
                assertNull(target.getActiveProfile())
                target.deleteProfile(other.id)
            } else {
                assertTrue(initial != null)
            }
            target.switchOutput("speaker")
            assertEquals(expected, target.getActiveProfile())
            assertEquals(listOf(expected), target.getSortedProfiles())
            target.switchOutput("unknown")
            assertEquals(expected, target.getActiveProfile())
            target.switchOutput("hdmi")
            assertNull(target.getActiveProfile())
            target.switchOutput("speaker")
            assertEquals(expected, enabled.value)
            assertEquals(listOf(expected), visible.value)
            // Invalidate the captured lease while the main teardown queue is deliberately held.
            source.select(null)
            assertTrue(visible.value.isEmpty())
            assertTrue(visible.replayCache.single().isEmpty())
            assertTrue(visible.first().isEmpty())
            assertNull(enabled.value)
            assertNull(enabled.first())
            assertNull(enabled.replayCache.single())
            close(graph)
            assertTrue(visible.value.isEmpty())
            assertNull(enabled.value)
            assertTrue(target.getAllProfiles().isEmpty())
            assertNull(target.getActiveProfile())
            stale = target
        }

        // Invalid documents must not be overwritten or cause fallback to older global data.
        source.select("p_" + UUID.randomUUID())
        val bad = requireNotNull(capture())
        val incompatible = """{"version":2}"""
        bad.owner.preferences.edit { it[record] = incompatible }
        val denied = bad.owner.resolve<EQProfileRepository>()
        denied.saveAndActivate(preset("rejected"))
        assertTrue(denied.getAllProfiles().isEmpty())
        assertEquals(incompatible, bad.owner.preferences.data.first()[record])
        close(bad)
        check(root.deleteRecursively())
    }
}
