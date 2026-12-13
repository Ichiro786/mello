package com.convx.music.playback

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSnapshotOwnerTest {
    private class Source : PlaybackSnapshotOwner.Source {
        var lease: Any? = Any()
        var partition: String? = "p_00000000-0000-4000-8000-000000000001"
        override fun currentMusicLease(): Any? = lease
        override fun isMusicLeaseCurrent(value: Any): Boolean = value === lease
        override fun musicStorageNamespace(value: Any): String? =
            partition.takeIf { isMusicLeaseCurrent(value) }
    }

    @Test fun noFallbackWhenEmbedded() {
        assertFalse(PlaybackSnapshotOwner.bind(null, true).isStandalone)
        assertFalse(PlaybackSnapshotOwner.bind(null, true).isCurrent)
        assertTrue(PlaybackSnapshotOwner.bind(null, false).isStandalone)
        val source = Source().apply { lease = null }
        assertFalse(PlaybackSnapshotOwner.bind(source, false).isStandalone)
        assertFalse(PlaybackSnapshotOwner.bind(source, true).isCurrent)
        source.lease = Any()
        source.partition = "../guest"
        assertFalse(PlaybackSnapshotOwner.bind(source, true).isCurrent)
    }

    @Test fun revokedInstanceCannotFollowReturnToSamePartition() {
        val source = Source()
        val first = PlaybackSnapshotOwner.bind(source, true)
        assertTrue(first.canRestore(0, 0, 0))
        assertFalse(first.canRestore(0, 1, 0))
        assertFalse(first.canRestore(1, 1, 0))
        assertFalse(first.canRestore(0, 0, 1))
        source.lease = Any()
        assertFalse(first.canRestore(0, 0, 0))
        assertTrue(PlaybackSnapshotOwner.bind(source, true).canRestore(0, 0, 0))
    }

    @Test fun staleReadAndWriteDoNotTransferBetweenGuestAndAccount() {
        val source = Source()
        val first = PlaybackSnapshotOwner.bind(source, true)
        val root = Files.createTempDirectory("snapshot-test").toFile()
        try {
            val original = source.partition
            val path: File = requireNotNull(first.access(root) { it.apply { writeText("first") } })
            val late = first.access(root) {
                source.lease = Any()
                source.partition = "g_00000000-0000-4000-8000-000000000001"
                it.readText()
            }
            assertNull(late)
            var staleWriter = false
            first.access(root) { staleWriter = true }
            assertFalse(staleWriter)
            val guest = PlaybackSnapshotOwner.bind(source, true)
            assertEquals(false, guest.access(root) { it.exists() })
            guest.access(root) { it.writeText("guest") }
            source.lease = Any()
            source.partition = original
            assertFalse(first.isCurrent)
            assertFalse(guest.isCurrent)
            val latest = PlaybackSnapshotOwner.bind(source, true)
            assertEquals(path, latest.access(root) { it })
            assertEquals("first", latest.access(root) { it.readText() })
        } finally {
            root.deleteRecursively()
        }
    }
}
