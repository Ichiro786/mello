/*
 * Mello · Tubio/Convx integration, GPL-3.0.
 */
package com.convx.music.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import com.convx.music.R
import java.util.UUID

/**
 * Do not extend Media3 DownloadService here. Its process-wide, class-keyed manager helper
 * resumes downloads in onCreate before onStartCommand sees (or can reject) a stale intent.
 * The authorized graph owns the manager. This transient service owns only its notification.
 */
@UnstableApi
class OwnedDownloadService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var control: DownloadUtil? = null
    private var cancelAction: String? = null
    private var cancelIntent: PendingIntent? = null
    private val tick = object : Runnable {
        override fun run() {
            val current = control ?: return
            if (!current.ownsDownloads() || !pending(current) || !showProgress(current)) {
                detach(current)
                stopSelf()
            } else {
                handler.postDelayed(this, 1_000L)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val candidate = registry.resolve(intent?.dataString)
        val previous = control
        // Replayed starts (including after process death) never perform DI or capture a new owner.
        if (candidate == null || !candidate.ownsDownloads() || (previous != null && previous !== candidate)) {
            if (previous == null) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val action = intent?.action
        if (action != null && action == cancelAction && previous === candidate) {
            candidate.cancelPending()
            return START_NOT_STICKY
        }
        if (action != SYNC || !pending(candidate)) {
            if (previous == null) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (previous == null) {
            control = candidate
            active = this
            cancelAction = "mello.music.CANCEL." + UUID.randomUUID()
        }
        handler.removeCallbacks(tick)
        if (showProgress(candidate) && candidate.ownsDownloads()) {
            candidate.downloadManager.resumeDownloads()
            handler.postDelayed(tick, 1_000L)
            return START_REDELIVER_INTENT
        }
        detach(candidate)
        stopSelfResult(startId)
        return START_NOT_STICKY
    }

    private fun showProgress(current: DownloadUtil): Boolean {
        if (control !== current || !current.ownsDownloads()) return false
        val manager = current.downloadManager
        val jobs = manager.currentDownloads
        val message = resources.getQuantityString(R.plurals.n_song, jobs.size, jobs.size)
        val notification = current.downloadNotificationHelper.buildProgressNotification(
            this, R.drawable.download, null, message, jobs, manager.notMetRequirements,
        )
        val cancel = cancelIntent ?: PendingIntent.getService(
            this, 0, command(this, current, checkNotNull(cancelAction)), PendingIntent.FLAG_IMMUTABLE,
        ).also { cancelIntent = it }
        val visible = Notification.Builder.recoverBuilder(this, notification)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentTitle(getString(R.string.downloading))
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.close), getString(android.R.string.cancel), cancel,
                ).build(),
            ).build()
        if (!current.ownsDownloads()) return false
        return try {
            startForeground(PROGRESS_ID, visible)
            true
        } catch (_: IllegalStateException) {
            false // No legal foreground start: leave data queued for the next authorized entry.
        } catch (_: SecurityException) {
            false
        }
    }

    private fun detach(current: DownloadUtil) {
        if (control !== current) return
        handler.removeCallbacks(tick)
        control = null
        if (active === this) active = null
        cancelIntent?.cancel()
        cancelIntent = null
        cancelAction = null
        // Pause, never remove, when changing owners or losing foreground eligibility.
        current.pauseForeground()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        control?.let { detach(it) }
        stopSelf()
    }

    override fun onDestroy() {
        control?.let { detach(it) }
        super.onDestroy()
    }

    companion object {
        private const val SYNC = "mello.music.SYNC"
        private const val PROGRESS_ID = 0x4d4401
        private const val FAILURE_ID = 0x4d4402
        private val registry = MusicDownloadLease.Registry<DownloadUtil>()
        private var active: OwnedDownloadService? = null // main thread only

        private fun command(context: Context, util: DownloadUtil, action: String) =
            Intent(context, OwnedDownloadService::class.java)
                .setAction(action).setData(Uri.parse(checkNotNull(util.lease).route))

        private fun notifications(context: Context): NotificationManager =
            checkNotNull(context.getSystemService(NotificationManager::class.java))

        internal fun register(context: Context, util: DownloadUtil) {
            notifications(context).createNotificationChannel(
                NotificationChannel(
                    ExoDownloadService.CHANNEL_ID,
                    context.getString(R.string.downloading),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
            registry.publish(checkNotNull(util.lease), util)
        }

        private fun pending(util: DownloadUtil): Boolean {
            val manager = util.downloadManager
            return manager.currentDownloads.any {
                when (it.state) {
                    Download.STATE_REMOVING, Download.STATE_RESTARTING -> true
                    Download.STATE_QUEUED, Download.STATE_DOWNLOADING -> manager.notMetRequirements == 0
                    else -> false
                }
            }
        }

        internal fun request(context: Context, util: DownloadUtil) {
            if (!util.ownsDownloads() || active?.control === util || !pending(util)) return
            // The caller is a foreground authorized entry or an already running application.
            // No untagged boot job and no background foreground-service exemption is assumed.
            try {
                context.startService(command(context, util, SYNC))
            } catch (_: IllegalStateException) {
                // Remains paused and persisted in the owner index.
            } catch (_: SecurityException) {
                // Device policy disallowed a service start.
            }
        }

        internal fun failed(context: Context, util: DownloadUtil) {
            if (!util.ownsDownloads()) return
            val notification = util.downloadNotificationHelper.buildDownloadFailedNotification(
                context, R.drawable.error, null, null,
            )
            val generic = Notification.Builder.recoverBuilder(context, notification)
                .setVisibility(Notification.VISIBILITY_SECRET).setTimeoutAfter(60_000L).build()
            val manager = notifications(context)
            if (manager.areNotificationsEnabled() && util.ownsDownloads()) {
                try {
                    manager.notify(checkNotNull(util.lease).route, FAILURE_ID, generic)
                } catch (_: SecurityException) {
                    // Notification permission may have changed. Do not log the title or URL.
                }
            }
        }

        internal fun unregister(context: Context, util: DownloadUtil) {
            val lease = checkNotNull(util.lease)
            registry.unpublish(lease, util)
            active?.takeIf { it.control === util }?.let {
                it.detach(util)
                it.stopSelf()
            }
            notifications(context).cancel(lease.route, FAILURE_ID)
        }
    }
}
