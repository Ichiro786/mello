package com.liskovsoft.smartyoutubetv2.tv.ui.channel;

import android.app.Activity;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.core.widget.TextViewCompat;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.TubioSpotlightView;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion;

/**
 * TUBIO: spotlight hero + channel name label for the channel screens (activity level, behind the fragment).
 */
public class ChannelSpotlight {
    private final TubioSpotlightView mSpotlight;
    private final TextView mName;

    public ChannelSpotlight(Activity activity) {
        ViewGroup content = activity.findViewById(android.R.id.content);

        mSpotlight = new TubioSpotlightView(activity);
        mSpotlight.setActive(true);
        mSpotlight.setSidebarShowing(false);
        content.addView(mSpotlight, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mName = new TextView(activity);
        TextViewCompat.setTextAppearance(mName, R.style.Tubio_Text_Title);
        mName.setSingleLine(true);
        mName.setEllipsize(TextUtils.TruncateAt.END);
        mName.setShadowLayer(12, 0, 2, 0x99000000);
        mName.setAlpha(0f);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.leftMargin = activity.getResources().getDimensionPixelSize(R.dimen.tubio_screen_margin_h);
        params.topMargin = activity.getResources().getDimensionPixelSize(R.dimen.tubio_screen_margin_v);
        params.rightMargin = params.leftMargin;
        content.addView(mName, params);
    }

    public void onVideo(Video video, boolean firstRow, String channelName) {
        mSpotlight.setVideo(video, firstRow);

        String name = channelName != null ? channelName : video.getAuthor();

        if (name != null && !name.contentEquals(mName.getText())) {
            mName.setText(name);
        }

        ConvxMotion.animateFade(mName, name != null && firstRow ? 1f : 0f);
    }
}
