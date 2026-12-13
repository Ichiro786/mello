package com.convx.music.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.convx.music.ui.tubio.TubioMusicActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Disposable test application only. No service launch, media, network, accounts or intent send. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class MusicLifetimeAndroidTest {
    private class Fixture : PlaybackSnapshotOwner.Source {
        var lease = Any()
        override fun currentMusicLease(): Any = lease
        override fun isMusicLeaseCurrent(value: Any) = value === lease
        override fun musicStorageNamespace(value: Any) =
            "g_10000000-0000-4000-8000-000000000001".takeIf { value === lease }
    }

    @Test fun mediaSessionIdNotificationTargetAndAsynchronousRevocation() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val main = Handler(Looper.getMainLooper())
        val source = Fixture()
        val disposed = CountDownLatch(1)
        lateinit var old: MusicLifetime
        lateinit var opening: PendingIntent
        lateinit var button: Intent
        fun open(life: MusicLifetime): PendingIntent = requireNotNull(
            PendingIntent.getActivity(
                app, 0, Intent(app, TubioMusicActivity::class.java).setAction(life.openAction),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        instrumentation.runOnMainSync {
            val player = ExoPlayer.Builder(app).build()
            lateinit var session: MediaSession
            old = MusicLifetime.attach(PlaybackSnapshotOwner.bind(source, true), main::post) {
                try {
                    session.release()
                    player.release()
                } finally {
                    old.close()
                    disposed.countDown()
                }
            }
            opening = open(old)
            session = MediaSession.Builder(app, player).setId(old.generation).build()
            assertTrue(old.acceptsSession(session.id))
            button = Intent(Intent.ACTION_MEDIA_BUTTON).setData(
                Uri.Builder().scheme("test").appendPath(session.id).appendPath("1").build(),
            )
            assertTrue(old.acceptsButton(button.data?.pathSegments))
            source.lease = Any()
            assertTrue(MusicLifetime.revokeEmbedded())
            assertFalse(old.acceptsSession(session.id))
            assertFalse(old.acceptsButton(button.data?.pathSegments))
            assertFalse(MusicLifetime.canOpenEmbedded())
            assertTrue(disposed.count == 1L)
        }
        assertTrue(disposed.await(5L, TimeUnit.SECONDS))
        instrumentation.runOnMainSync {
            val fresh = MusicLifetime.attach(PlaybackSnapshotOwner.bind(source, true), main::post) {}
            val second = open(fresh)
            try {
                assertTrue(fresh.isActive)
                assertNotEquals(opening, second)
                assertFalse(MusicLifetime.acceptsLaunch(old.openAction, fresh))
                assertFalse(fresh.acceptsButton(button.data?.pathSegments))
            } finally {
                opening.cancel()
                second.cancel()
                fresh.close()
            }
        }
    }
}
