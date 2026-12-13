package app.tubio.expressive

import org.junit.Test

class BrowsePolicyTest {
    @Test fun guestAndProfileSwitches() {
        val host = BrowseSession<String>()
        fun resume(profile: String?) = requireNotNull(host.resume(true, { profile }, { null }))
        check(resume(null) == BrowsePresentation())
        check(resume("a").dataEpoch == 1)
        check(resume("a").dataEpoch == 1)
        check(resume("b").dataEpoch == 2)
        check(resume(null).dataEpoch == 3)
        check(resume(null).dataEpoch == 3)
    }

    @Test fun equivalentDisplayObjectsDoNotKeepThePreviousFeed() {
        data class Display(val name: String)
        val host = BrowseSession<Display>()
        val first = Display("Alex")
        val second = Display("Alex")
        val before = requireNotNull(host.resume(true, { first }, { "Search" }))
        check(!host.owns(before.dataEpoch, second))
        val after = requireNotNull(host.resume(true, { second }, { null }))
        check(!host.active(before) && !host.owns(before.dataEpoch, first))
        check(after.dataEpoch != before.dataEpoch && after.screen.page == TvPage.Home)
        check(host.owns(after.dataEpoch, second))
    }

    @Test fun revokedRoundTripsCannotReuseGuestOrSignedInViews() {
        for (account in listOf(Any(), null)) {
            val host = BrowseSession<Any>()
            val before = requireNotNull(host.resume(true, { account }, { "Library" }))
            host.pause()
            check(host.owns(before.dataEpoch, account))
            val watchBack = requireNotNull(host.resume(true, { account }, { null }))
            check(watchBack.dataEpoch == before.dataEpoch && !host.active(before))
            check(watchBack.screen == before.screen && host.active(watchBack))
            host.accountChanged()
            check(!host.active(watchBack) && !host.owns(before.dataEpoch, account))
            host.pause()
            host.accountChanged()
            val after = requireNotNull(host.resume(true, { account }, { null }))
            check(after.dataEpoch != before.dataEpoch && after.screen.page == TvPage.Home)
            check(!host.owns(before.dataEpoch, account) && host.owns(after.dataEpoch, account))
            check(host.active(after))
            host.handOff()
            check(!host.owns(after.dataEpoch, account))
        }
    }

    @Test fun pauseRestoresFocusOnceWithoutDiscardingTheFeed() {
        val host = BrowseSession<String>()
        fun resume() = requireNotNull(host.resume(true, { "a" }, { null }))
        val initial = resume()
        host.pause()
        host.pause()
        val restored = resume()
        check(restored == initial.copy(restoreEpoch = 1))
        check(resume() == restored)
        host.pause()
        check(resume() == restored.copy(restoreEpoch = 2))
    }

    @Test fun lockedProfilesAndChildModeStayOnLegacyUntilAllowed() {
        val host = BrowseSession<String>()
        for (accepted in listOf(true, false)) for (child in listOf(true, false)) {
            if (accepted && !child) continue
            val frame = host.resume(canBrowse(accepted, child), { error("profile read") }, { error("route read") })
            check(frame == null)
        }
        val unlocked = host.resume(canBrowse(true, false), { "a" }, { null })
        check(unlocked == BrowsePresentation(dataEpoch = 1))
    }

    @Test fun explicitLegacyHandoffDoesNotRemountOnResume() {
        val host = BrowseSession<String>()
        check(host.resume(true, { null }, { null }) != null)
        host.handOff()
        host.pause()
        check(host.resume(true, { error("profile read") }, { error("route read") }) == null)
    }

    @Test fun oneShotMusicReturnPreservesValidRoutesAndRejectsLoops() {
        val host = BrowseSession<String>()
        var pending: String? = "sUbScRiPtIoNs"
        fun resume() = requireNotNull(host.resume(true, { null }, { pending.also { pending = null } }))
        val first = resume()
        check(first.screen.page == TvPage.Subscriptions && pending == null)
        check(resume() === first)
        for (page in TvPage.entries) {
            val before = resume().screen.page
            pending = page.name.uppercase()
            check(resume().screen.page == if (page == TvPage.Music) before else page)
            check(pending == null)
        }
        pending = "UNKNOWN"
        check(resume().screen.page == TvPage.Shorts)
    }

    @Test fun musicReturnSurvivesInterruptionBeforeFirstComposition() {
        val host = BrowseSession<String>()
        val before = requireNotNull(host.resume(true, { "a" }, { "Search" }))
        host.pause()
        check(!host.active(before))
        val restored = requireNotNull(host.resume(true, { "a" }, { null }))
        check(restored.screen == BrowseRoute.Screen(TvPage.Search))
        check(restored.restoreEpoch == before.restoreEpoch + 1)
        check(!host.active(before) && host.active(restored))
        val next = requireNotNull(host.resume(true, { "a" }, { "Library" }))
        check(next.screen == BrowseRoute.Screen(TvPage.Library))
        check(host.move(restored, BrowseRoute.Screen(TvPage.More)) == null)
    }

    @Test fun routeOwnerRetainsSettingsOriginButRejectsStaleOrPausedMoves() {
        val host = BrowseSession<String>()
        fun resume() = requireNotNull(host.resume(true, { null }, { null }))
        val home = resume()
        val more = requireNotNull(host.move(home, BrowseRoute.Screen(TvPage.More)))
        check(host.move(home, BrowseRoute.Screen(TvPage.Library)) == null)
        check(host.move(more, BrowseRoute.Screen(TvPage.Music)) == null)
        val settings = requireNotNull(host.move(more, BrowseRoute.Screen(TvPage.Settings, true)))
        host.pause()
        check(host.move(settings, BrowseRoute.Screen(TvPage.Library)) == null)
        val back = resume().screen
        check(browseBack(back.page, back.settingsFromMore, false) == BrowseRoute.Screen(TvPage.More))
        val last = resume()
        host.handOff()
        check(host.move(last, BrowseRoute.Screen(TvPage.More)) == null)
    }

    @Test fun profileChangeAndLockDiscardThePreviousPageAndRestoreOwner() {
        val host = BrowseSession<String>()
        val a = requireNotNull(host.resume(true, { "a" }, { "Search" }))
        val b = requireNotNull(host.resume(true, { "b" }, { null }))
        check(b.screen.page == TvPage.Home && b.dataEpoch != a.dataEpoch)
        check(!host.active(a))
        val library = requireNotNull(host.move(b, BrowseRoute.Screen(TvPage.Library)))
        check(host.resume(false, { error("profile read") }, { error("route read") }) == null)
        check(!host.active(library))
        val unlocked = requireNotNull(host.resume(true, { "b" }, { null }))
        check(unlocked.screen.page == TvPage.Home && unlocked.dataEpoch != b.dataEpoch)
        val guest = requireNotNull(host.resume(true, { null }, { null }))
        check(guest.screen.page == TvPage.Home && guest.dataEpoch != unlocked.dataEpoch)
        val newProcess = BrowseSession<String>()
        check(newProcess.restoreScope != host.restoreScope)
        check(!newProcess.active(guest))
    }

    @Test fun settingsRequireAllowedProfileEnabledSectionAndNoPin() {
        for (unlocked in listOf(true, false)) for (pin in listOf(true, false)) for (shown in listOf(true, false)) {
            val actual = browseRoute(TvPage.Settings, true) { canOpenSettings(unlocked, pin, shown) }
            val expected = if (unlocked && !pin && shown) BrowseRoute.Screen(TvPage.Settings, true)
                else BrowseRoute.LegacySettings
            check(actual == expected)
        }
        check(browseRoute(TvPage.Music, false) { error("settings read") } == BrowseRoute.Music)
        check(browseRoute(TvPage.Shorts, true) { error("settings read") } == BrowseRoute.Screen(TvPage.Shorts))
    }

    @Test fun railBeforePageAndMoreBeforeHome() {
        for (page in TvPage.entries) {
            check(browseBack(page, false, true) == BrowseRoute.DismissRail)
        }
        check(browseBack(TvPage.Settings, true, false) == BrowseRoute.Screen(TvPage.More))
        check(browseBack(TvPage.Settings, false, false) == BrowseRoute.Screen(TvPage.Home))
        check(browseBack(TvPage.Shorts, false, false) == BrowseRoute.Screen(TvPage.More))
        check(browseBack(TvPage.More, false, false) == BrowseRoute.Screen(TvPage.Home))
        check(browseBack(TvPage.Home, false, false) == BrowseRoute.RequestExit)
    }

    @Test fun homeExitAndClassicEscapeAreDifferentRoutes() {
        // Back over the rail or on another page must not invoke root policy at all.
        check(browseBack(TvPage.Home, false, true) { error("rail") } == BrowseRoute.DismissRail)
        check(browseBack(TvPage.More, false, false) { error("page") } == BrowseRoute.Screen(TvPage.Home))
        check(browseBack(TvPage.Home, false, false) { true } == BrowseRoute.LegacyRoot)
        check(browseBack(TvPage.Home, false, false) { false } == BrowseRoute.RequestExit)
        check(browseRoute(TvPage.Settings, false) { false } == BrowseRoute.LegacySettings)
    }
}
