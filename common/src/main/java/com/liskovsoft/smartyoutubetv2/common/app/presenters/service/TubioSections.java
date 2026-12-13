package com.liskovsoft.smartyoutubetv2.common.app.presenters.service;

/**
 * TUBIO: sidebar section ids owned by the app (MediaGroup is in a submodule, so they live here).<br/>
 * Built-in MediaGroup types are 0..22 and pinned channels/playlists use hash codes (>= RESERVED_ID),
 * so ids in 23..99 never collide.
 */
public final class TubioSections {
    /** "More" tab: a grid of tiles that opens every section that is not in the sidebar by default. */
    public static final int MORE = 29;

    private TubioSections() {
    }
}
