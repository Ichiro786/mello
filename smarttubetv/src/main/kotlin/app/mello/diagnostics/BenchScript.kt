package app.mello.diagnostics

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * The same scripted viewing for both engines, so their numbers compare: open, wait for the first
 * frame (25 s at most), watch 20 s, then for VOD seek forward 60 s, back 30 s and forward 120 s,
 * 6 s apart, and move on. Runs on the main thread.
 */
class BenchScript(
    private val entries: List<BenchEntry>,
    private val target: Target,
    private val progress: (String) -> Unit,
    private val done: () -> Unit,
) {
    interface Target {
        fun open(entry: BenchEntry)
        fun firstFrameSeen(): Boolean
        fun isLive(): Boolean
        fun positionMs(): Long
        fun durationMs(): Long
        fun seekTo(positionMs: Long)
        /** Ends the entry's session (its numbers are stored). */
        fun finishEntry()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var index = -1
    private var openedAt = 0L
    private var stopped = false

    fun start() = next()

    fun stop() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
    }

    private fun next() {
        if (stopped) return
        if (index >= 0) target.finishEntry()
        index++
        if (index >= entries.size) {
            progress("Bench finished: ${entries.size} entries")
            done()
            return
        }
        val entry = entries[index]
        progress("${index + 1}/${entries.size} ${entry.label}: opening")
        openedAt = SystemClock.elapsedRealtime()
        target.open(entry)
        handler.postDelayed(::waitFirstFrame, 250)
    }

    private fun waitFirstFrame() {
        if (stopped) return
        val waited = SystemClock.elapsedRealtime() - openedAt
        when {
            target.firstFrameSeen() -> {
                progress("${index + 1}/${entries.size} ${entries[index].label}: playing")
                handler.postDelayed(::seeks, WATCH_MS)
            }
            waited > FIRST_FRAME_TIMEOUT_MS -> {
                progress("${index + 1}/${entries.size} ${entries[index].label}: no first frame in 25 s")
                next()
            }
            else -> handler.postDelayed(::waitFirstFrame, 250)
        }
    }

    private fun seeks() {
        if (stopped) return
        if (target.isLive() || target.durationMs() <= 0) {
            next()
            return
        }
        val steps = listOf(60_000L, -30_000L, 120_000L)
        fun step(i: Int) {
            if (stopped) return
            if (i >= steps.size) {
                next()
                return
            }
            val to = (target.positionMs() + steps[i]).coerceIn(0, maxOf(0, target.durationMs() - 15_000))
            progress("${index + 1}/${entries.size} ${entries[index].label}: seek ${i + 1}/3")
            target.seekTo(to)
            handler.postDelayed({ step(i + 1) }, SEEK_GAP_MS)
        }
        step(0)
    }

    companion object {
        const val FIRST_FRAME_TIMEOUT_MS = 25_000L
        const val WATCH_MS = 20_000L
        const val SEEK_GAP_MS = 6_000L
    }
}
