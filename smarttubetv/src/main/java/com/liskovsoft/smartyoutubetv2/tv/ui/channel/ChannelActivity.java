package com.liskovsoft.smartyoutubetv2.tv.ui.channel;

import android.os.Bundle;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelPresenter;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.SpotlightHost;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;

public class ChannelActivity extends LeanbackActivity implements SpotlightHost {
    private static final String TAG = ChannelActivity.class.getSimpleName();
    private ChannelFragment mFragment;
    private ChannelSpotlight mSpotlight;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.fragment_channel);
        mFragment = (ChannelFragment) getSupportFragmentManager().findFragmentById(R.id.channel_fragment);
        mSpotlight = new ChannelSpotlight(this);
    }

    @Override
    public void onSpotlightVideo(Video video, boolean firstRow) {
        if (mSpotlight == null) {
            return;
        }

        Video channel = ChannelPresenter.instance(this).getChannel();
        String name = channel != null ? channel.getTitle() : null;
        mSpotlight.onVideo(video, firstRow, name);
    }

    @Override
    public void finishReally() {
        super.finishReally();

        mFragment.onFinish();
    }
}
