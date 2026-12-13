package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

/**
 * TUBIO: implemented by the browse screen (parent fragment of the section fragments).
 * Row fragments report the focused video so the host can show the big "spotlight" hero.
 */
public interface SpotlightHost {
    /**
     * @param video focused video (not null)
     * @param firstRow true when the focused row is the first one (full hero), false otherwise (dimmed backdrop only)
     */
    void onSpotlightVideo(Video video, boolean firstRow);
}
