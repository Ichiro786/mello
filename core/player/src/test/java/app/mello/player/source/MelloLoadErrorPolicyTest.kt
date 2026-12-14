package app.mello.player.source

import androidx.media3.common.C
import androidx.media3.common.ParserException
import app.mello.player.sabr.MelloLoadErrorPolicy
import app.mello.player.sabr.parser.exceptions.SabrReloadPlayerError
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class MelloLoadErrorPolicyTest {
    @Test fun networkErrorsBackOffUpToFiveSeconds() {
        assertEquals(0, MelloLoadErrorPolicy.retryDelayMs(IOException("reset"), 1))
        assertEquals(2_000, MelloLoadErrorPolicy.retryDelayMs(IOException("reset"), 3))
        assertEquals(5_000, MelloLoadErrorPolicy.retryDelayMs(IOException("reset"), 20))
    }

    @Test fun parseErrorsAreFatal() =
        assertEquals(C.TIME_UNSET, MelloLoadErrorPolicy.retryDelayMs(ParserException.createForMalformedContainer("x", null), 1))

    @Test fun serverWaitIsHonoured() = assertEquals(5_000, MelloLoadErrorPolicy.retryDelayMs(IOException("Wait 5 sec"), 1))

    @Test fun sabrReloadIsFatalSoTheAppReloads() {
        val e = IOException(SabrReloadPlayerError("token"))
        assertEquals(C.TIME_UNSET, MelloLoadErrorPolicy.retryDelayMs(e, 1))
    }
}
