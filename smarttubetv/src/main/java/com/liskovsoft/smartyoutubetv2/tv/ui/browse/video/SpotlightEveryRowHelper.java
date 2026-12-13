package com.liskovsoft.smartyoutubetv2.tv.ui.browse.video;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion;

/**
 * TUBIO: "Big title on every row" (Settings > Appearance). The focused row always sits under the spotlight, so the
 * big title + art follow the focus on every row (Home rows and grids like Subscriptions alike). Rows above the focused one
 * are faded out so they never cover the title. Cheap: one alpha change per row when the focused row changes.
 */
final class SpotlightEveryRowHelper {
    private RecyclerView mList;
    private int mFirstVisiblePosition = 0; // adapter positions below this one are hidden

    static boolean isEnabled(Context context) {
        return context != null && MainUIData.instance(context).isUiTweakEnabled(MainUIData.UI_TWEAK_SPOTLIGHT_EVERY_ROW);
    }

    void attach(RecyclerView list) {
        if (list == null || list == mList) {
            return;
        }

        mList = list;
        // Recycled views keep their alpha: fix it whenever a row (re)appears
        list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
            @Override
            public void onChildViewAttachedToWindow(@NonNull View view) {
                apply(view, false);
            }

            @Override
            public void onChildViewDetachedFromWindow(@NonNull View view) {
                view.animate().cancel();
                view.setAlpha(1f);
            }
        });
    }

    /**
     * @param firstVisiblePosition first adapter position that stays visible (the focused row or the first item of the focused grid row)
     */
    void setFirstVisiblePosition(int firstVisiblePosition) {
        if (mList == null || firstVisiblePosition == mFirstVisiblePosition) {
            return;
        }

        mFirstVisiblePosition = firstVisiblePosition;

        for (int i = 0; i < mList.getChildCount(); i++) {
            apply(mList.getChildAt(i), true);
        }
    }

    private void apply(View view, boolean animated) {
        int position = mList.getChildAdapterPosition(view);
        float target = position != RecyclerView.NO_POSITION && position < mFirstVisiblePosition ? 0f : 1f;

        if (animated) {
            if (view.getAlpha() != target) {
                ConvxMotion.animateFade(view, target);
            }
        } else {
            view.animate().cancel();
            view.setAlpha(target);
        }
    }
}
