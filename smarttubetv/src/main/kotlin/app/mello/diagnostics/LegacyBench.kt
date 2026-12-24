package app.mello.diagnostics

import android.content.Context
import app.tubio.expressive.MelloPerf
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter

/** Drives the legacy player (PlaybackActivity, ExoPlayer 2.10) through the bench script. */
class LegacyBench(private val context: Context) : BenchScript.Target {
    private var listener: (() -> Unit)? = null

    override fun open(entry: BenchEntry, onFirstFrame: () -> Unit) {
        listener = onFirstFrame
        MelloPerf.nextFrame = onFirstFrame
        MelloPerf.nextLabel = entry.label
        // Incognito: the bench must not add its reference videos to the account's watch history.
        PlaybackPresenter.instance(context).openVideo(entry.videoId, false, -1, true)
    }

    override fun detach() {
        if (listener != null && MelloPerf.nextFrame === listener) {
            MelloPerf.nextFrame = null
            MelloPerf.nextLabel = null
        }
        listener = null
    }

    override fun isLive() = MelloPerf.legacyPlayer()?.isCurrentWindowDynamic ?: false

    override fun positionMs() = MelloPerf.legacyPlayer()?.currentPosition ?: 0

    override fun durationMs(): Long = MelloPerf.legacyPlayer()?.duration?.takeIf { it > 0 } ?: 0

    override fun seekTo(positionMs: Long) {
        MelloPerf.legacyPlayer()?.seekTo(positionMs)
    }

    // The next open (or Back) ends the session; MelloPerf stores it.
    override fun finishEntry() = detach()
}
