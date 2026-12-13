package com.liskovsoft.smartyoutubetv2.tv.ui.playback.mod;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Player description block (subtitle, title, body).<br/>
 * Leanback's AbstractDetailsDescriptionPresenter assigns baseline based top margins that assume the
 * title is first. Tubio puts the small subtitle above the title, so the margins are normalized here.
 * Margins are modified in place (no requestLayout) right before measuring.
 */
public class TubioPlayerDescriptionLayout extends LinearLayout {
    private final int mGap;

    public TubioPlayerDescriptionLayout(Context context) {
        this(context, null);
    }

    public TubioPlayerDescriptionLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        mGap = context.getResources().getDimensionPixelSize(R.dimen.tubio_player_title_gap);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        boolean first = true;

        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);

            if (child.getVisibility() == View.GONE) {
                continue;
            }

            ViewGroup.LayoutParams lp = child.getLayoutParams();

            if (lp instanceof MarginLayoutParams) {
                ((MarginLayoutParams) lp).topMargin = first ? 0 : mGap;
            }

            first = false;
        }

        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
