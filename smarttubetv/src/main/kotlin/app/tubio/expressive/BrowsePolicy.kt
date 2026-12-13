package app.tubio.expressive

/** Only the legacy host can handle a locked profile, child mode or a settings PIN. */
internal fun canBrowse(passwordAccepted: Boolean, childMode: Boolean) =
    passwordAccepted && !childMode

internal fun canOpenSettings(browseAllowed: Boolean, hasPin: Boolean, sectionEnabled: Boolean) =
    browseAllowed && !hasPin && sectionEnabled

/** No profile object, Android view, credentials or playback object enters saveable UI state. */
internal data class BrowsePresentation(
    val restoreEpoch: Int = 0,
    val dataEpoch: Int = 0,
    val screen: BrowseRoute.Screen = BrowseRoute.Screen(TvPage.Home),
)

/**
 * One instance per Activity ViewModel. A null presentation means use the attached legacy
 * fragment. A protected session may unlock later; an explicit handoff lasts until the task leaves Browse.
 * A live object reference authorizes only this UI lifetime. Never use it as a storage key.
 * A change notification invalidates even a null -> account -> null round trip.
 */
internal class BrowseSession<Profile : Any> {
    // Scope the child page Bundle to this live session, never to an account name, token
    // or numeric ID (some providers use 0 for all accounts). A new process must not
    // restore another user's saved searches and selections just because epochs match.
    val restoreScope = java.util.UUID.randomUUID().toString()
    private var current: BrowsePresentation? = null
    private var profile: Profile? = null
    private var dataEpoch = 0
    private var restoreEpoch = 0
    private var paused = false
    private var retired = false

    private val changes = java.util.concurrent.atomic.AtomicLong()
    private var observedChanges = 0L

    /** Safe from a service callback thread. All other operations are main-thread only. */
    fun accountChanged() { changes.incrementAndGet() }

    /** Long-lived feed callbacks survive Watch pauses, never a profile change. */
    fun owns(epoch: Int, selected: Profile?): Boolean =
        current?.dataEpoch == epoch && selected === profile && observedChanges == changes.get()

    fun pause() { paused = true }

    fun handOff() {
        retired = true
        current = null
        profile = null
    }

    fun resume(
        allowed: Boolean,
        selectedProfile: () -> Profile?,
        takeMusicReturn: () -> String?,
    ): BrowsePresentation? {
        if (retired) return null
        if (!allowed) {
            if (current != null) dataEpoch++
            current = null
            profile = null
            return null
        }
        val revision = changes.get()
        val selected = selectedProfile()
        if (selected !== profile || observedChanges != revision) {
            observedChanges = revision
            current = null
            profile = selected
            dataEpoch++
        }
        if (paused) {
            paused = false
            restoreEpoch++
        }
        // Consume once, only after the gate. A malformed "Music" return would relaunch
        // the Activity we just left; never let it enter the TV route stack.
        val name = takeMusicReturn()
        val page = TvPage.entries.firstOrNull {
            it != TvPage.Music && it.name.equals(name, ignoreCase = true)
        }
        // Commit a one-shot destination *before* composing, not from a later effect.
        // Even if paused or recreated before the first frame, the next host sees the
        // right page, without mounting the wrong feed or replaying the handoff.
        val screen = page?.let { BrowseRoute.Screen(it) } ?: current?.screen ?: BrowseRoute.Screen(TvPage.Home)
        val next = BrowsePresentation(restoreEpoch, dataEpoch, screen)
        return current?.takeIf { it == next } ?: next.also { current = it }
    }

    /** Ignore late navigation from a detached composition or a previous resume. */
    fun active(frame: BrowsePresentation) =
        !paused && frame === current && observedChanges == changes.get()

    fun move(frame: BrowsePresentation, destination: BrowseRoute.Screen): BrowsePresentation? {
        if (!active(frame) || destination.page == TvPage.Music) return null
        if (frame.screen == destination) return frame
        return frame.copy(screen = destination).also { current = it }
    }
}

internal sealed interface BrowseRoute {
    data class Screen(val page: TvPage, val settingsFromMore: Boolean = false) : BrowseRoute
    data object DismissRail : BrowseRoute
    data object Music : BrowseRoute
    data object LegacySettings : BrowseRoute
    data object LegacyRoot : BrowseRoute
    data object RequestExit : BrowseRoute
}

internal fun browseRoute(
    destination: TvPage,
    fromMoreTile: Boolean,
    settingsAllowed: () -> Boolean,
): BrowseRoute = when (destination) {
    TvPage.Music -> BrowseRoute.Music
    TvPage.Settings -> if (settingsAllowed()) BrowseRoute.Screen(destination, fromMoreTile)
        else BrowseRoute.LegacySettings
    else -> BrowseRoute.Screen(destination)
}

internal fun browseBack(
    page: TvPage,
    settingsFromMore: Boolean,
    railOpen: Boolean,
    needsClassicRoot: () -> Boolean = { false },
): BrowseRoute =
    when {
        railOpen -> BrowseRoute.DismissRail
        page == TvPage.Shorts || (page == TvPage.Settings && settingsFromMore) -> BrowseRoute.Screen(TvPage.More)
        page == TvPage.Home -> if (needsClassicRoot()) BrowseRoute.LegacyRoot else BrowseRoute.RequestExit
        else -> BrowseRoute.Screen(TvPage.Home)
    }
