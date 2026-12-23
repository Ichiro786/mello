package app.tubio.expressive

import org.junit.Test

class SignInFlowTest {
    private val url = "https://yt.be/activate"

    @Test fun codeArrivesAsWaitingWithReadableGroupsAndUrl() {
        val flow = SignInFlow(windowMs = 600_000)
        check(flow.state == SignInState.Requesting)
        val s = flow.code(" ABC-DEF GHI ", url, "https://youtube.com/qr/activate/ABC-DEF-GHI", now = 1_000)
        check(s is SignInState.Waiting)
        s as SignInState.Waiting
        check(s.code == "ABC-DEF GHI")
        check(s.groups == listOf("ABC", "DEF", "GHI"))
        check(s.url == "yt.be/activate")
        check(s.qrContent.endsWith("ABC-DEF-GHI"))
        check(s.expiresAt == 601_000L)
    }

    @Test fun qrFallsBackToTheUrlWhenNoDeepLinkIsOffered() {
        val s = SignInFlow().code("XYZ", url, null, 0) as SignInState.Waiting
        check(s.qrContent == url)
    }

    @Test fun clockExpiresTheCodeExactlyOnceAtTheDeadline() {
        val flow = SignInFlow(windowMs = 10_000)
        flow.code("AB CD", url, null, now = 0)
        check(flow.tick(9_999) is SignInState.Waiting)
        check(flow.tick(10_000) == SignInState.Expired)
        check(flow.tick(20_000) == SignInState.Expired)
    }

    @Test fun pollEndingNearTheDeadlineIsExpiryNotAnError() {
        val flow = SignInFlow(windowMs = 600_000)
        flow.code("AB CD", url, null, now = 0)
        check(flow.failed(now = 600_000 - SignInFlow.EXPIRY_GRACE_MS, online = true) == SignInState.Expired)
    }

    @Test fun earlyFailureDistinguishesOfflineFromServerErrors() {
        check(SignInFlow().failed(now = 0, online = false) == SignInState.Failed(offline = true))
        val flow = SignInFlow(windowMs = 600_000)
        flow.code("AB CD", url, null, now = 0)
        check(flow.failed(now = 5_000, online = true) == SignInState.Failed(offline = false))
    }

    @Test fun emptyCodeOrUrlIsAFailureNeverAnEmptyQr() {
        check(SignInFlow().code("  ", url, null, 0) is SignInState.Failed)
        check(SignInFlow().code("AB", "", null, 0) is SignInState.Failed)
    }

    @Test fun retryReturnsToRequestingAndSuccessIsSticky() {
        val flow = SignInFlow(windowMs = 1_000)
        flow.code("AB", url, null, 0)
        flow.tick(2_000)
        check(flow.request() == SignInState.Requesting)
        flow.code("CD", url, null, 3_000)
        check(flow.completed() == SignInState.SignedIn)
        // A late error, tick or stale code after success cannot pull the viewer back.
        check(flow.failed(99_999, online = false) == SignInState.SignedIn)
        check(flow.tick(99_999) == SignInState.SignedIn)
        check(flow.code("EF", url, null, 99_999) == SignInState.SignedIn)
    }

    @Test fun waitingStateNeverPrintsTheCode() {
        val s = SignInFlow().code("SECRET-CODE", url, null, 0)
        check(!s.toString().contains("SECRET")) { "toString leaks the pairing code" }
    }

    @Test fun countdownRoundsUpToWholeSeconds() {
        val s = SignInFlow(windowMs = 600_000).code("AB", url, null, 0) as SignInState.Waiting
        check(signInRemaining(s, 0) == "10:00")
        check(signInRemaining(s, 599_001) == "0:01")
        check(signInRemaining(s, 700_000) == "0:00")
    }
}
