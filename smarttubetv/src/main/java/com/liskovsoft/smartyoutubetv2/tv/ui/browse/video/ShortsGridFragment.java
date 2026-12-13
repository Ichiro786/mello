package com.liskovsoft.smartyoutubetv2.tv.ui.browse.video;

public class ShortsGridFragment extends VideoGridFragment {
    @Override
    protected boolean isShorts() {
        return true;
    }

    @Override
    protected boolean isSpotlightEnabled() {
        return false; // TUBIO: portrait art does not work as a full-bleed hero
    }
}
