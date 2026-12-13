/*
 * Mello · Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.di

import com.convx.music.playback.PlaybackSnapshotOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.UUID

class MusicStoreRegistryTest {
    private class Selection : PlaybackSnapshotOwner.Source {
        var token: Any? = null
        var partition: String? = null
        fun move(name: String?) {
            token = if (name == null) null else Any()
            partition = name
        }
        override fun currentMusicLease(): Any? = token
        override fun isMusicLeaseCurrent(lease: Any) = token === lease
        override fun musicStorageNamespace(lease: Any) = partition.takeIf { token === lease }
        fun owner(): PlaybackSnapshotOwner = PlaybackSnapshotOwner.bind(this, true)
    }

    private class Graph(val lease: MusicStoreLease) : MusicStoreRegistry.Resources {
        var opened = 0
        lateinit var released: MusicStoreRegistry.Completion
        override fun start() {
            lease.requireCurrent()
            opened++
        }
        override fun retire(completion: MusicStoreRegistry.Completion) {
            assertFalse(lease.isCurrent)
            released = completion
        }
    }

    @Test fun unresolvedLockedOrMalformedNeverCreateAGraph() {
        val selection = Selection()
        val registry = MusicStoreRegistry<Graph> { false }
        val owners = listOf(
            PlaybackSnapshotOwner.bind(null, false),
            PlaybackSnapshotOwner.bind(null, true),
            selection.owner(),
            selection.run { move("../global"); owner() },
        )
        owners.forEach { invalid ->
            assertNull(registry.capture(invalid) { error("unowned lookup created a graph") })
        }
    }

    @Test fun ownerSwitchWaitsForActualCompletionAndABANeverRevivesAnOldLease() {
        val a = "p_" + UUID.randomUUID()
        val selection = Selection()
        val main = ArrayDeque<Runnable>()
        val registry = MusicStoreRegistry<Graph> { main.add(it) }
        selection.move(a)
        val old = selection.owner()
        val first = requireNotNull(registry.capture(old, ::Graph))
        assertSame(first, registry.capture(selection.owner(), ::Graph))
        assertEquals(1, first.opened)
        selection.move("p_" + UUID.randomUUID())
        assertTrue(registry.revokeEmbedded())
        assertFalse(first.lease.isCurrent)
        assertNull(registry.capture(selection.owner(), ::Graph))
        selection.move(a)
        assertTrue(registry.revokeEmbedded())
        assertEquals(1, main.size)
        main.remove().run()
        repeat(64) { assertNull(registry.capture(selection.owner(), ::Graph)) }
        first.released.complete(true)
        assertNull(registry.capture(old, ::Graph))
        val again = requireNotNull(registry.capture(selection.owner(), ::Graph))
        assertEquals(first.lease.namespace, again.lease.namespace)
        assertNotEquals(first.lease.generation, again.lease.generation)
        assertFalse(first.lease.isCurrent)
    }

    @Test fun failedCloseCannotBeOverriddenByDuplicateCompletion() {
        val selection = Selection()
        val main = ArrayDeque<Runnable>()
        val registry = MusicStoreRegistry<Graph> { main.add(it) }
        selection.move("g_" + UUID.randomUUID())
        val guest = requireNotNull(registry.capture(selection.owner(), ::Graph))
        selection.move("p_" + UUID.randomUUID())
        assertTrue(registry.revokeEmbedded())
        main.remove().run()
        guest.released.complete(false)
        guest.released.complete(true)
        assertNull(registry.capture(selection.owner(), ::Graph))
    }
}
