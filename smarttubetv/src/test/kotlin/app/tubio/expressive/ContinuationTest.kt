package app.tubio.expressive

import org.junit.Test

class ContinuationTest {
    @Test fun beyondLegacyLimitsIncludingEmptyPages() {
        val cursor = Continuation()
        repeat(301) { check(cursor.received("page-$it") == Continuation.Result.MORE) }
        check(cursor.received(null) == Continuation.Result.END)
        check(cursor.received(" ") == Continuation.Result.END)
    }

    @Test fun cyclesStopAndRefreshStartsOver() {
        val cursor = Continuation()
        check(cursor.received("a") == Continuation.Result.MORE)
        check(cursor.received("b") == Continuation.Result.MORE)
        check(cursor.received("a") == Continuation.Result.REPEATED)
        cursor.reset()
        check(cursor.received("a") == Continuation.Result.MORE)
    }
}
