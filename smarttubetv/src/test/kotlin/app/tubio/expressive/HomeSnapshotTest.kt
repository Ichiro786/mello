package app.tubio.expressive

import org.junit.Test

class HomeSnapshotTest {
    @Test fun restoreByIdAndRejectStaleTargets() = HomeSnapshotChecks.selectionAndActions()
    @Test fun renderProgressAndMetadata() = HomeSnapshotChecks.rendering()
    @Test fun preservePrivateHistoryBoundaries() = HomeSnapshotChecks.history()
}
