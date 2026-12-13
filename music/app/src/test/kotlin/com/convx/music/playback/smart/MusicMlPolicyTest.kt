package com.convx.music.playback.smart

import com.convx.music.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MusicMlPolicyTest {
    @Test
    fun disabledOrdinaryCrossfadeNeverEnablesSmartAutoDj() {
        assertFalse(smartAutoDjAllowed(crossfadeEnabled = false, requested = true))
    }

    @Test
    fun existingDisabledPreferenceRemainsDisabled() {
        assertFalse(smartAutoDjAllowed(crossfadeEnabled = true, requested = false))
    }

    @Test
    fun staleEnabledPreferenceCannotEnableSmartAutoDjInLite() {
        assertEquals(BuildConfig.MELLO_MUSIC_ML, MusicMl.available)
        assertEquals(BuildConfig.MELLO_MUSIC_ML, smartAutoDjAllowed(crossfadeEnabled = true, requested = true))
    }
}
