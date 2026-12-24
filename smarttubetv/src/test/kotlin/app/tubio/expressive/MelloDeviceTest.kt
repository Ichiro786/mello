package app.tubio.expressive

import org.junit.Test

class MelloDeviceTest {
    private val gb = 1_073_741_824L

    @Test fun floorTelevisionsAreLowTier() {
        check(classifyTier(2 * gb - 300_000_000, false, true, 0) == MelloTier.LOW)
        check(classifyTier(2 * gb, false, false, 0) == MelloTier.LOW)
        check(classifyTier(4 * gb, true, true, 0) == MelloTier.LOW)
        check(classifyTier(4 * gb, false, false, 0) == MelloTier.LOW)
        check(classifyTier(3 * gb, false, true, 0) == MelloTier.STANDARD)
    }

    @Test fun repeatedJankyBrowsingDowngrades() {
        check(classifyTier(4 * gb, false, true, 1) == MelloTier.STANDARD)
        check(classifyTier(4 * gb, false, true, 2) == MelloTier.LOW)
        check(nextJankStreak(0, 1_000, 400) == 1)
        check(nextJankStreak(1, 1_000, 400) == 2)
        check(nextJankStreak(2, 1_000, 400) == 2)
        check(nextJankStreak(1, 1_000, 10) == 0)
        check(nextJankStreak(1, 100, 90) == 1) { "a short session says nothing" }
    }
}
