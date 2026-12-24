package app.mello.diagnostics

import android.content.Context
import android.os.Build
import android.os.Debug
import app.tubio.expressive.MelloPerf
import com.liskovsoft.smartyoutubetv2.common.misc.MelloSourceMix
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

/**
 * Assembles the Phase 0 report. Everything passes through [Redaction.scrub] last, as a second
 * line of defence: the parts are built from counts, labels and device facts, never from tokens,
 * cookies, account names, emails or the account's own video titles/IDs.
 */
object DiagnosticsReport {
    const val SCHEMA = 1

    fun build(context: Context): String {
        val app = context.applicationContext
        // Counts recorded in this process plus those kept from earlier runs.
        val mix = LinkedHashMap(DiagnosticsStore.sourceMix(app))
        MelloSourceMix.snapshot().forEach { (k, v) -> mix[k] = maxOf(mix[k] ?: 0, v) }
        DiagnosticsStore.saveSourceMix(app, mix)

        val json = JSONObject().apply {
            put("schema", SCHEMA)
            put("app", JSONObject().apply {
                put("applicationId", BuildConfig.APPLICATION_ID)
                put("versionName", BuildConfig.VERSION_NAME)
                put("versionCode", BuildConfig.VERSION_CODE)
                put("buildType", BuildConfig.BUILD_TYPE)
                put("commit", BuildConfig.GIT_COMMIT)
                put("diagnostics", BuildConfig.MELLO_DIAGNOSTICS)
                put("pssKbNow", Debug.getPss())
            })
            put("device", DeviceReport.build(app))
            put("note", "Numbers are from this TV only (${Build.MANUFACTURER} ${Build.MODEL}, API ${Build.VERSION.SDK_INT}).")
            put("uiPerf", JSONArray(MelloPerf.report()))
            put("playbackSessions", DiagnosticsStore.sessions(app).apply {
                for (i in 0 until length()) optJSONObject(i)?.let { session ->
                    session.put("label", BenchSet.exportLabel(session.optString("label")))
                }
            })
            put("sourceMix", JSONObject(mix as Map<*, *>))
            put("historyAudit", DiagnosticsStore.historyAudit(app) ?: JSONObject.NULL)
            put("benchSet", benchJson(DiagnosticsStore.benchSet(app)))
        }
        return Redaction.scrub(json.toString(2))
    }

    /** Video IDs are exported only for the built-in public reference set; others as labels only. */
    internal fun benchJson(text: String): JSONArray {
        val publicIds = BenchSet.parse(BenchSet.DEFAULT).map { it.videoId }.toSet()
        return JSONArray().apply {
            BenchSet.forRun(text).forEach { e ->
                put(JSONObject().apply {
                    put("label", e.label)
                    put("mode", e.mode ?: "")
                    put("videoId", if (e.videoId in publicIds) e.videoId else "[custom]")
                })
            }
        }
    }
}
