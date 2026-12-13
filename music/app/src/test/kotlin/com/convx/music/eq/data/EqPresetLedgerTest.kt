package com.convx.music.eq.data

import com.convx.music.di.MusicStoreLease
import com.convx.music.di.MusicStoreRegistry
import com.convx.music.playback.PlaybackSnapshotOwner
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqPresetLedgerTest {
    private class Target(val lease: MusicStoreLease) : MusicStoreRegistry.Resources {
        override fun start() = Unit
        override fun retire(completion: MusicStoreRegistry.Completion) = completion.complete(true)
    }

    @Test fun disabledDeviceUnknownOutputDeletionAndStaleWriter() {
        val owner = object : PlaybackSnapshotOwner.Source {
            var lease = Any()
            val key = "p_" + UUID.randomUUID()
            override fun currentMusicLease() = lease
            override fun isMusicLeaseCurrent(token: Any) = token === lease
            override fun musicStorageNamespace(token: Any) = key.takeIf { token === lease }
        }
        val queue = ArrayDeque<Runnable>()
        val registry = MusicStoreRegistry<Target> { queue.add(it) }
        val target = requireNotNull(registry.capture(PlaybackSnapshotOwner.bind(owner, true), ::Target))
        val rows = EqPresetLedger<String>(target.lease, emptyList(), null, emptyMap()) { it }
        rows.saveAndActivate("desktop", "speaker")
        rows.activate(null, "hdmi")
        rows.restoreOutput("speaker")
        assertEquals("desktop", rows.active)
        rows.restoreOutput("unknown")
        assertEquals("desktop", rows.active)
        rows.restoreOutput("hdmi")
        assertNull(rows.active)
        rows.delete("desktop")
        rows.save("desktop")
        rows.restoreOutput("speaker")
        assertNull(rows.active)
        owner.lease = Any()
        assertTrue(registry.revokeEmbedded())
        assertTrue(runCatching { rows.save("late") }.exceptionOrNull() is CancellationException)
        queue.remove().run()
        assertTrue(runCatching { rows.profiles }.exceptionOrNull() is CancellationException)
    }
}
