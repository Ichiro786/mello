package com.convx.music.playback

import java.util.ArrayDeque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicLifetimeTest {
    private class Fixture : PlaybackSnapshotOwner.Source {
        var lease = Any()
        override fun currentMusicLease(): Any = lease
        override fun isMusicLeaseCurrent(value: Any) = value === lease
        override fun musicStorageNamespace(value: Any) =
            "p_10000000-0000-4000-8000-000000000001".takeIf { value === lease }
    }

    @Test fun staleActionsCannotReachANewGenerationWhileTeardownIsPending() {
        val source = Fixture()
        val posted = ArrayDeque<Runnable>()
        val owner = PlaybackSnapshotOwner.bind(source, true)
        lateinit var service: MusicLifetime
        lateinit var activity: MusicLifetime
        service = MusicLifetime.attach(owner, posted::add) { service.close() }
        activity = MusicLifetime.attach(owner, posted::add) { activity.close() }
        try {
            val oldPath = listOf(service.generation, "99")
            assertTrue(service.acceptsButton(null))
            assertTrue(service.acceptsButton(oldPath))
            assertFalse(service.acceptsButton(listOf(service.generation, "abc")))
            assertFalse(service.acceptsButton(emptyList()))
            assertTrue(MusicLifetime.acceptsLaunch(service.openAction, service))
            source.lease = Any()
            assertTrue(MusicLifetime.revokeEmbedded())
            MusicLifetime.refresh()
            assertEquals(2, posted.size)
            assertFalse(service.acceptsSession(service.generation))
            assertFalse(service.acceptsButton(null))
            assertFalse(MusicLifetime.canOpenEmbedded())
            posted.removeFirst().run()
            assertFalse(MusicLifetime.canOpenEmbedded())
            posted.removeFirst().run()
            assertTrue(MusicLifetime.canOpenEmbedded())
            val current = MusicLifetime.attach(PlaybackSnapshotOwner.bind(source, true), posted::add) {}
            try {
                MusicLifetime.refresh()
                assertTrue(current.isActive)
                assertFalse(service.acceptsTarget(current))
                assertFalse(current.acceptsButton(oldPath))
                assertFalse(MusicLifetime.acceptsLaunch(service.openAction, current))
                assertTrue(MusicLifetime.acceptsLaunch(current.openAction, current))
                assertTrue(current.acceptsButton(listOf(current.generation, "123")))
            } finally {
                current.close()
            }
        } finally {
            service.close()
            activity.close()
        }
    }

    @Test fun sameOwnerRestartsInvalidateOldTargetsAndStandaloneStaysAvailable() {
        val source = Fixture()
        val owner = PlaybackSnapshotOwner.bind(source, true)
        val old = MusicLifetime.attach(owner, { false }) {}
        old.close()
        val current = MusicLifetime.attach(owner, { false }) {}
        val standalone = MusicLifetime.attach(PlaybackSnapshotOwner.bind(null, false), { false }) {}
        try {
            assertFalse(old.acceptsTarget(current))
            assertFalse(current.acceptsSession(old.generation))
            assertTrue(current.acceptsTarget(current))
            current.close()
            assertTrue(MusicLifetime.revokeEmbedded())
            assertTrue(standalone.isActive)
        } finally {
            current.close()
            standalone.close()
        }
    }
}
