package app.mello.diagnostics

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Measurements kept across restarts on this TV until cleared: playback sessions of both engines,
 * the last History audit and the source-kind mix. Counts, timings and codec facts only.
 */
object DiagnosticsStore {
    private const val PREFS = "mello_diagnostics"
    private const val KEY_SESSIONS = "sessions"
    private const val KEY_HISTORY = "history_audit"
    private const val KEY_SOURCES = "source_mix"
    private const val KEY_BENCH = "bench_set"
    private const val MAX_SESSIONS = 80

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val writer by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }
    @Volatile private var generation = 0L

    fun enqueue(context: Context, session: app.mello.player.metrics.PlaybackSession) {
        val application = context.applicationContext
        val expected = generation
        writer.execute {
            session.pssKb = android.os.Debug.getPss()
            synchronized(this) {
                if (generation == expected) addSession(application, session.toMap())
            }
        }
    }

    @Synchronized
    fun addSession(context: Context, session: Map<String, Any?>) {
        val list = sessions(context)
        list.put(JSONObject(session.mapValues { (_, v) -> when (v) {
            is List<*> -> JSONArray(v)
            is Map<*, *> -> JSONObject(v)
            else -> v
        } }))
        while (list.length() > MAX_SESSIONS) list.remove(0)
        prefs(context).edit().putString(KEY_SESSIONS, list.toString()).apply()
    }

    @Synchronized
    fun sessions(context: Context): JSONArray =
        runCatching { JSONArray(prefs(context).getString(KEY_SESSIONS, "[]")) }.getOrDefault(JSONArray())

    fun setHistoryAudit(context: Context, audit: JSONObject) =
        prefs(context).edit().putString(KEY_HISTORY, audit.toString()).apply()

    fun historyAudit(context: Context): JSONObject? =
        prefs(context).getString(KEY_HISTORY, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    fun saveSourceMix(context: Context, counts: Map<String, Int>) =
        prefs(context).edit().putString(KEY_SOURCES, JSONObject(counts as Map<*, *>).toString()).apply()

    fun sourceMix(context: Context): Map<String, Int> {
        val json = prefs(context).getString(KEY_SOURCES, null) ?: return emptyMap()
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        return obj.keys().asSequence().associateWith { obj.optInt(it) }
    }

    fun benchSet(context: Context): String = prefs(context).getString(KEY_BENCH, null) ?: BenchSet.DEFAULT

    fun setBenchSet(context: Context, text: String) = prefs(context).edit().putString(KEY_BENCH, text).apply()

    @Synchronized
    fun clear(context: Context) {
        generation++
        prefs(context).edit().remove(KEY_SESSIONS).remove(KEY_HISTORY).remove(KEY_SOURCES).apply()
    }
}
