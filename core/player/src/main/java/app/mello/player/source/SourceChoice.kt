package app.mello.player.source

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo

/** How a video is opened. Mirrors the legacy order in VideoLoaderController so both engines agree. */
enum class SourceKind {
    UNPLAYABLE,
    /** DASH built from the player response's adaptive formats. */
    DASH_FORMATS,
    /** DASH formats plus the high-bitrate HLS ladder (the "high bitrate formats" tweak). */
    MERGED_DASH_HLS,
    SABR,
    LIVE_DASH_URL,
    LIVE_HLS,
    /** Progressive URLs; always low quality. */
    URL_LIST,
    /** Nothing playable yet, e.g. an upcoming live stream: the caller retries later. */
    NONE_RETRY,
}

/** The facts of one player response that the choice depends on. No IDs, titles or URLs. */
data class FormatFacts(
    val isUnplayable: Boolean,
    val isLive: Boolean,
    val containsDashFormats: Boolean,
    val containsSabrFormats: Boolean,
    val containsDashUrl: Boolean,
    val containsHlsUrl: Boolean,
    val containsUrlFormats: Boolean,
    val hasExtendedHlsFormats: Boolean,
) {
    companion object {
        @JvmStatic
        fun of(info: MediaItemFormatInfo) = FormatFacts(
            isUnplayable = info.isUnplayable,
            isLive = info.isLive,
            containsDashFormats = info.containsDashFormats(),
            containsSabrFormats = info.containsSabrFormats(),
            containsDashUrl = info.containsDashUrl(),
            containsHlsUrl = info.containsHlsUrl(),
            containsUrlFormats = info.containsUrlFormats(),
            hasExtendedHlsFormats = info.hasExtendedHlsFormats(),
        )
    }
}

/** User settings that change the choice (PlayerData, PlayerTweaksData, MediaServiceData). */
data class SourcePolicy(
    val legacyCodecsForced: Boolean = false,
    val hlsStreamsForced: Boolean = false,
    val dashUrlStreamsForced: Boolean = false,
    val highBitrateFormatsEnabled: Boolean = false,
    val sabrLiveEnabled: Boolean = false,
)

object SourceChoice {
    @JvmStatic
    fun choose(f: FormatFacts, p: SourcePolicy): SourceKind {
        val adaptive = acceptAdaptiveFormats(f, p)
        val preferSabrLive = p.sabrLiveEnabled && f.isLive && f.containsSabrFormats
        return when {
            f.isUnplayable -> SourceKind.UNPLAYABLE
            adaptive && f.containsDashFormats && !preferSabrLive ->
                if (p.highBitrateFormatsEnabled && f.hasExtendedHlsFormats) SourceKind.MERGED_DASH_HLS
                else SourceKind.DASH_FORMATS
            adaptive && f.containsSabrFormats -> SourceKind.SABR
            acceptDashLive(f, p) -> SourceKind.LIVE_DASH_URL
            f.isLive && f.containsHlsUrl -> SourceKind.LIVE_HLS
            f.containsUrlFormats -> SourceKind.URL_LIST
            else -> SourceKind.NONE_RETRY
        }
    }

    private fun acceptAdaptiveFormats(f: FormatFacts, p: SourcePolicy): Boolean {
        if (p.legacyCodecsForced && f.containsUrlFormats) return false
        if (p.hlsStreamsForced && f.isLive && f.containsHlsUrl) return false
        if (f.isLive && p.dashUrlStreamsForced && f.containsDashUrl) return false
        return true
    }

    private fun acceptDashLive(f: FormatFacts, p: SourcePolicy): Boolean {
        if (p.hlsStreamsForced && f.isLive && f.containsHlsUrl) return false
        return f.isLive && f.containsDashUrl
    }
}
