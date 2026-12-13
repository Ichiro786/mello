package com.convx.music.playback

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.convx.music.models.MediaMetadata
import com.convx.music.models.PersistPlayerState
import com.convx.music.models.PersistQueue
import com.convx.music.models.PersistedPlaybackSnapshot
import com.convx.music.models.QueueData
import com.convx.music.models.QueueType
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Disposable test application only. No player, controller, network, accounts or existing paths. */
@RunWith(AndroidJUnit4::class)
class OwnedPlaybackFileTest {
    private class Source : PlaybackSnapshotOwner.Source {
        var lease = Any()
        var partition = "p_00000000-0000-4000-8000-000000000001"
        override fun currentMusicLease() = lease
        override fun isMusicLeaseCurrent(value: Any) = value === lease
        override fun musicStorageNamespace(value: Any) = partition.takeIf { isMusicLeaseCurrent(value) }
    }

    private fun sample(id: String, position: Long): PersistedPlaybackSnapshot {
        val track = MediaMetadata(id, "Synthetic", emptyList(), 180)
        val queue = PersistQueue("Example", listOf(track), 0, position, QueueType.YOUTUBE,
            QueueData.YouTubeData("fixture", "next"))
        return PersistedPlaybackSnapshot(
            queue, PersistQueue("automix", listOf(track), 0, 0),
            PersistPlayerState(false, 0, true, 0.8f, position, 0, 3),
        )
    }

    @Test fun atomicRoundTripAndProfileSwitch() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val root = Files.createTempDirectory(app.noBackupFilesDir.toPath(), "music-qa").toFile()
        val source = Source()
        val first = source.partition
        fun capture() = PlaybackSnapshotOwner.bind(source, true)
        fun PlaybackSnapshotOwner.store(value: PersistedPlaybackSnapshot) =
            access(root) { PlaybackStateStore(it).write(value); true }
        fun PlaybackSnapshotOwner.load(): PersistedPlaybackSnapshot? =
            access(root) { PlaybackStateStore(it).read() }
        try {
            val sentinel = File(root, "persistent_playback_snapshot.data").apply { writeText("old") }
            val a = capture()
            val original = sample("fixture-a", 31_000)
            assertNull(a.load())
            assertEquals(true, a.store(original))
            assertEquals(original, a.load())
            source.partition = "g_00000000-0000-4000-8000-000000000001"
            source.lease = Any()
            val guest = capture()
            assertNull(guest.load())
            assertNull(a.store(sample("stale", 120_000)))
            val other = sample("fixture-guest", 12_000)
            assertEquals(true, guest.store(other))
            assertEquals(other, guest.load())
            source.partition = first
            source.lease = Any()
            assertFalse(a.isCurrent)
            assertNull(guest.load())
            assertEquals(original, capture().load())
            assertEquals("old", sentinel.readText())
        } finally {
            root.deleteRecursively()
        }
    }
}
