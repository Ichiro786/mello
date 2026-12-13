package app.tubio.expressive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Run only against the disposable test profile. Restore both values even on assertion failure. */
@RunWith(AndroidJUnit4.class)
public class PlaybackSettingsInstrumentedTest {
    @Test
    public void composeChoicesAndClassicPlayerUseTheSameValues() {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            PlayerData prefs = PlayerData.instance(app);
            int oldMode = prefs.getPlaybackMode();
            int oldBuffer = prefs.getVideoBufferType();
            try {
                int[] modes = {
                    PlayerConstants.PLAYBACK_MODE_ALL, PlayerConstants.PLAYBACK_MODE_ONE,
                    PlayerConstants.PLAYBACK_MODE_SHUFFLE, PlayerConstants.PLAYBACK_MODE_LIST,
                    PlayerConstants.PLAYBACK_MODE_REVERSE_LIST, PlayerConstants.PLAYBACK_MODE_PAUSE,
                    PlayerConstants.PLAYBACK_MODE_CLOSE
                };
                int[] buffers = {
                    PlayerConstants.BUFFER_LOW, PlayerConstants.BUFFER_MEDIUM,
                    PlayerConstants.BUFFER_HIGH, PlayerConstants.BUFFER_HIGHEST
                };
                for (int i = 0; i < modes.length; i++) {
                    PlaybackChoices menu = PlaybackSetting.Mode.read(app);
                    assertEquals(modes.length, menu.getLabels().size());
                    int before = prefs.getPlaybackMode();
                    assertFalse(menu.select(i, false));
                    assertEquals(before, prefs.getPlaybackMode());
                    menu.select(i, true);
                    assertEquals(modes[i], prefs.getPlaybackMode());
                    assertEquals(i, PlaybackSetting.Mode.read(app).getSelectedIndex());
                    assertEquals(oldBuffer, prefs.getVideoBufferType());
                }
                for (int i = 0; i < buffers.length; i++) {
                    PlaybackChoices menu = PlaybackSetting.Buffer.read(app);
                    assertEquals(buffers.length, menu.getLabels().size());
                    menu.select(i, true);
                    assertEquals(buffers[i], prefs.getVideoBufferType());
                    assertEquals(i, PlaybackSetting.Buffer.read(app).getSelectedIndex());
                    assertEquals(PlayerConstants.PLAYBACK_MODE_CLOSE, prefs.getPlaybackMode());
                }
                prefs.setPlaybackMode(PlayerConstants.PLAYBACK_MODE_ONE);
                prefs.setVideoBufferType(PlayerConstants.BUFFER_LOW);
                assertEquals(1, PlaybackSetting.Mode.read(app).getSelectedIndex());
                assertEquals(0, PlaybackSetting.Buffer.read(app).getSelectedIndex());
            } finally {
                prefs.setPlaybackMode(oldMode);
                prefs.setVideoBufferType(oldBuffer);
                prefs.persistNow();
            }
        });
    }
}
