/* Mello · Tubio/Convx integration. GPL-3.0. */
package com.convx.music

import com.music.innertube.InnerTube
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Synthetic values only. No URLs, requests, live accounts or singleton changes. */
class OwnedCatalogTest {
    @Test fun scopedCatalogRejectsLegacyAccountState() = runBlocking {
        val catalog = InnerTube { true }
        try {
            catalog.useLoginForBrowse = true
            catalog.cookie = "synthetic=catalog-test"
            catalog.proxyAuth = "synthetic"
            catalog.dataSyncId = "test-only"
            assertFalse(catalog.useLoginForBrowse)
            assertNull(catalog.cookie)
            assertNull(catalog.proxyAuth)
            assertNull(catalog.dataSyncId)
        } finally {
            withTimeout(5_000) { catalog.retireOwnedCatalog() }
        }
    }

    @Test fun guestMarkersCannotFollowATwinOrARepeatedSelection() = runBlocking {
        val first = Any()
        var selected = first
        val a = InnerTube { selected === first }
        val twin = Any()
        val b = InnerTube { selected === twin }
        val repeated = Any()
        val again = InnerTube { selected === repeated }
        try {
            a.visitorData = "marker-a"
            assertEquals("marker-a", a.visitorData)
            selected = twin
            assertNull(a.visitorData)
            a.visitorData = "late"
            assertNull(a.visitorData)
            assertNull(b.visitorData)
            b.visitorData = "marker-b"
            selected = repeated
            assertNull(a.visitorData)
            assertNull(b.visitorData)
            assertNull(again.visitorData)
            again.visitorData = "fresh"
            assertEquals("fresh", again.visitorData)
            withTimeout(5_000) { again.retireOwnedCatalog() }
            again.visitorData = "late"
            assertNull(again.visitorData)
        } finally {
            withTimeout(5_000) {
                a.retireOwnedCatalog()
                b.retireOwnedCatalog()
                again.retireOwnedCatalog()
            }
        }
    }
}
