package app.tubio.expressive

import org.junit.Test

class MelloStatesTest {
    @Test fun lockedAndLoadingWinOverNetworkState() {
        check(melloStatus(loading = true, failed = true, locked = true, online = false) == MelloStatus.Locked)
        check(melloStatus(loading = true, failed = true, locked = false, online = false) == MelloStatus.Loading)
    }

    @Test fun offlineIsReportedBeforeAGenericFailure() {
        check(melloStatus(loading = false, failed = true, locked = false, online = false) == MelloStatus.Offline)
        check(melloStatus(loading = false, failed = true, locked = false, online = true) == MelloStatus.Failed)
        check(melloStatus(loading = false, failed = false, locked = false, online = true) == MelloStatus.Empty)
    }

    @Test fun everyNonLoadingStateOffersAnOkAction() {
        MelloStatus.entries.forEach { status ->
            val (message, action) = melloStatusCopy(status, "Home")
            check(message.isNotBlank())
            check((action == null) == (status == MelloStatus.Loading)) { "$status action $action" }
        }
    }

    @Test fun designGridFitsCommonTvPanels() {
        check(tvDesignDensity(1920, 1080) == 2f)
        check(tvDesignDensity(1280, 720) == 1280f / 960f)
        check(tvDesignDensity(3840, 2160) == 4f)
        // Letterboxed or odd panels fit the tighter axis, so nothing is cut off.
        check(tvDesignDensity(1920, 1200) == 2f)
        check(tvDesignDensity(2560, 1080) == 2f)
        check(tvDesignDensity(0, 0) == 2f)
    }
}
