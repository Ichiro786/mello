package app.tubio.expressive

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi

/** Coarse and fixed for the life of the process, so layout and motion never change under the viewer. */
enum class MelloTier { LOW, STANDARD }

/** Both floor devices (2 GB TVs) land in LOW. Pure, unit tested. */
internal fun classifyTier(totalMemBytes: Long, lowRam: Boolean, is64Bit: Boolean, jankStreak: Int): MelloTier =
    if (lowRam || !is64Bit || totalMemBytes <= LOW_MEM_BYTES || jankStreak >= JANK_STREAK) MelloTier.LOW
    else MelloTier.STANDARD

/**
 * Frame statistics of a browse session adapt the next process start. Short sessions say nothing, and one
 * bad session (cold caches, a slow network) is not enough. Pure, unit tested.
 */
internal fun nextJankStreak(streak: Int, frames: Int, janky: Int): Int = when {
    frames < MIN_FRAMES -> streak
    janky * 100L > frames * JANK_PERCENT.toLong() -> minOf(streak + 1, JANK_STREAK)
    else -> 0
}

private const val LOW_MEM_BYTES = 2_684_354_560L // 2.5 GiB: a "2 GB" TV reports 1.5 - 2.1 GB
private const val MIN_FRAMES = 600
private const val JANK_PERCENT = 20
private const val JANK_STREAK = 2
private const val PREFS = "mello_perf"
private const val STREAK = "jank_streak"

object MelloDevice {
    @Volatile var tier = MelloTier.LOW
        private set
    val low: Boolean get() = tier == MelloTier.LOW

    @Volatile private var facts = "tier=LOW (not measured)"
    @Volatile private var app: Context? = null

    /** Once, from Application.onCreate, before any image request. */
    @JvmStatic fun install(context: Context) {
        val application = context.applicationContext ?: context
        app = application
        val manager = application.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memory = ActivityManager.MemoryInfo().also { manager?.getMemoryInfo(it) }
        val lowRam = manager?.isLowRamDevice == true
        val streak = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(STREAK, 0)
        tier = classifyTier(memory.totalMem, lowRam, Process.is64Bit(), streak)
        facts = "tier=$tier ram=${memory.totalMem / 1_048_576} MB ${if (Process.is64Bit()) 64 else 32}-bit " +
            "lowRam=$lowRam cores=${Runtime.getRuntime().availableProcessors()} jankStreak=$streak"
        installImages(tier)
    }

    /**
     * One loader for every Compose surface. Decodes are capped on weak processors so a screen of new
     * thumbnails cannot take every core from the UI and render threads.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun installImages(tier: MelloTier) {
        val low = tier == MelloTier.LOW
        SingletonImageLoader.setSafe { context ->
            ImageLoader.Builder(context)
                .memoryCache { MemoryCache.Builder().maxSizePercent(context, if (low) .18 else .25).build() }
                .decoderCoroutineContext(Dispatchers.IO.limitedParallelism(if (low) 2 else 4))
                .build()
        }
    }

    internal fun observeFrames(frames: Int, janky: Int) {
        val prefs = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE) ?: return
        val streak = prefs.getInt(STREAK, 0)
        val next = nextJankStreak(streak, frames, janky)
        if (next != streak) prefs.edit().putInt(STREAK, next).apply()
    }

    /** Counts and hardware facts only. */
    fun describe(): String = facts
}
