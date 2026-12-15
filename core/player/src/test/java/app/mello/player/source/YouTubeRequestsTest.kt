package app.mello.player.source

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Robolectric has no runtime for compileSdk 37 yet.
@Config(sdk = [34])
class YouTubeRequestsTest {
    private val media = Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback?itag=137")

    @Test fun rangedReadBecomesRangeQuery() {
        val spec = DataSpec.Builder().setUri(media).setPosition(1000).setLength(500).build()
        val out = YouTubeRequests(null).resolveDataSpec(spec)
        assertEquals("https://rr1---sn-test.googlevideo.com/videoplayback?itag=137&range=1000-1499", out.uri.toString())
        assertEquals(0, out.position)
        assertEquals(C.LENGTH_UNSET.toLong(), out.length)
    }

    @Test fun openEndedRangeKeepsOpenEnd() {
        val spec = DataSpec.Builder().setUri(media).setPosition(1000).build()
        assertTrue(YouTubeRequests(null).resolveDataSpec(spec).uri.toString().endsWith("&range=1000-"))
    }

    @Test fun wholeReadsAndSabrPostsAreUntouched() {
        val whole = DataSpec.Builder().setUri(media).build()
        assertEquals(whole.uri, YouTubeRequests(null).resolveDataSpec(whole).uri)
        val post = DataSpec.Builder().setUri(media).setHttpMethod(DataSpec.HTTP_METHOD_POST).setPosition(10).build()
        assertFalse(YouTubeRequests.isRangedGoogleVideoRead(post))
    }

    @Test fun otherHostsAreUntouched() {
        val spec = DataSpec.Builder().setUri(Uri.parse("https://example.com/a.mp4")).setPosition(5).build()
        assertEquals(spec.uri, YouTubeRequests(null).resolveDataSpec(spec).uri)
    }

    @Test fun captionsGetTheVisitorCookieOnly() {
        val captions = DataSpec.Builder().setUri(Uri.parse("https://www.youtube.com/api/timedtext?v=x")).build()
        assertEquals("c=1", YouTubeRequests("c=1").resolveDataSpec(captions).httpRequestHeaders["Cookie"])
        val video = DataSpec.Builder().setUri(media).build()
        assertNull(YouTubeRequests("c=1").resolveDataSpec(video).httpRequestHeaders["Cookie"])
    }
}
