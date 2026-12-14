package app.mello.player.source

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Media3 engine must open each response the way VideoLoaderController does. */
class SourceChoiceTest {
    private val vod = FormatFacts(
        isUnplayable = false, isLive = false, containsDashFormats = true, containsSabrFormats = false,
        containsDashUrl = false, containsHlsUrl = false, containsUrlFormats = true, hasExtendedHlsFormats = false,
    )
    private val defaults = SourcePolicy()

    @Test fun unplayableWins() =
        assertEquals(SourceKind.UNPLAYABLE, SourceChoice.choose(vod.copy(isUnplayable = true), defaults))

    @Test fun vodWithFormatsIsDash() = assertEquals(SourceKind.DASH_FORMATS, SourceChoice.choose(vod, defaults))

    @Test fun highBitrateMergesHlsOnlyWhenOffered() {
        val p = defaults.copy(highBitrateFormatsEnabled = true)
        assertEquals(SourceKind.DASH_FORMATS, SourceChoice.choose(vod, p))
        assertEquals(SourceKind.MERGED_DASH_HLS, SourceChoice.choose(vod.copy(hasExtendedHlsFormats = true), p))
    }

    @Test fun sabrOnlyResponseIsSabr() = assertEquals(
        SourceKind.SABR,
        SourceChoice.choose(vod.copy(containsDashFormats = false, containsSabrFormats = true, containsUrlFormats = false), defaults),
    )

    @Test fun dashIsPreferredOverSabrForVod() =
        assertEquals(SourceKind.DASH_FORMATS, SourceChoice.choose(vod.copy(containsSabrFormats = true), defaults))

    @Test fun sabrLiveSettingPrefersSabrForLive() {
        val live = vod.copy(isLive = true, containsSabrFormats = true, containsDashUrl = true, containsHlsUrl = true)
        assertEquals(SourceKind.DASH_FORMATS, SourceChoice.choose(live, defaults))
        assertEquals(SourceKind.SABR, SourceChoice.choose(live, defaults.copy(sabrLiveEnabled = true)))
    }

    @Test fun liveWithoutFormatsUsesDashUrlThenHls() {
        val live = vod.copy(isLive = true, containsDashFormats = false, containsUrlFormats = false, containsDashUrl = true, containsHlsUrl = true)
        assertEquals(SourceKind.LIVE_DASH_URL, SourceChoice.choose(live, defaults))
        assertEquals(SourceKind.LIVE_HLS, SourceChoice.choose(live, defaults.copy(hlsStreamsForced = true)))
        assertEquals(SourceKind.LIVE_HLS, SourceChoice.choose(live.copy(containsDashUrl = false), defaults))
    }

    @Test fun forcedHlsSkipsAdaptiveFormatsForLive() {
        val live = vod.copy(isLive = true, containsHlsUrl = true)
        assertEquals(SourceKind.LIVE_HLS, SourceChoice.choose(live, defaults.copy(hlsStreamsForced = true)))
    }

    @Test fun forcedDashUrlSkipsAdaptiveFormatsForLive() {
        val live = vod.copy(isLive = true, containsDashUrl = true)
        assertEquals(SourceKind.LIVE_DASH_URL, SourceChoice.choose(live, defaults.copy(dashUrlStreamsForced = true)))
    }

    @Test fun legacyCodecsUseUrlList() =
        assertEquals(SourceKind.URL_LIST, SourceChoice.choose(vod, defaults.copy(legacyCodecsForced = true)))

    @Test fun emptyResponseRetries() = assertEquals(
        SourceKind.NONE_RETRY,
        SourceChoice.choose(vod.copy(containsDashFormats = false, containsUrlFormats = false), defaults),
    )
}
