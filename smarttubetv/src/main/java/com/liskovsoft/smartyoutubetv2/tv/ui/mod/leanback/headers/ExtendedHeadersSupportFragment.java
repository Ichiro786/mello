package com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.headers;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import android.view.View.OnLayoutChangeListener;
import androidx.leanback.app.HeadersSupportFragment;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.Row;
import androidx.leanback.widget.RowHeaderPresenter;
import androidx.leanback.widget.VerticalGridView;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.KeyHelpers;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.TubioSidebarHeader;

public class ExtendedHeadersSupportFragment extends HeadersSupportFragment {
    public interface OnHeaderLongPressedListener {
        /**
         * Called when a header item has been long pressed.
         *
         * @param viewHolder Row ViewHolder object corresponding to the selected Header.
         * @param row Row object corresponding to the selected Header.
         */
        void onHeaderLongPressed(RowHeaderPresenter.ViewHolder viewHolder, Row row);
    }

    private OnHeaderLongPressedListener mOnHeaderLongPressedListener;
    private TubioSidebarHeader mSidebarHeader;

    public ExtendedHeadersSupportFragment() {
        Helpers.setField(this, "mAdapterListener", mCustomAdapterListener);
    }

    /**
     * TUBIO: leanback pins the selected header at a fixed offset from the top (NO_EDGE), which leaves a big
     * empty gap above the first items. The floating glass sidebar wants a plain list instead: items start at the
     * top of the panel and the list only scrolls (keeping the focused row centered) when it is taller than the panel.
     */
    @Override
    public void setAlignment(int windowAlignOffsetTop) {
        VerticalGridView gridView = getVerticalGridView();

        if (gridView == null) {
            return;
        }

        gridView.setItemAlignmentOffset(0);
        gridView.setItemAlignmentOffsetPercent(50f);
        gridView.setWindowAlignmentOffset(0);
        gridView.setWindowAlignmentOffsetPercent(50f);
        gridView.setWindowAlignment(VerticalGridView.WINDOW_ALIGN_BOTH_EDGE);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        VerticalGridView gridView = getVerticalGridView();

        // TUBIO: profile + search rows above the section list
        mSidebarHeader = new TubioSidebarHeader(view, gridView);

        if (gridView != null) {
            // DPAD up on the first section moves to the Search row (BrowseFrameLayout would jump to the title bar)
            gridView.setOnKeyInterceptListener(event -> {
                if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP && gridView.getSelectedPosition() <= 0) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        mSidebarHeader.focusSearchRow();
                    }
                    return true;
                }
                return false;
            });
        }
    }

    /**
     * TUBIO: call when the sidebar is shown / slid away (see BrowseFragment browse transition listener)
     */
    public void setSidebarRowsFocusable(boolean focusable) {
        if (mSidebarHeader != null) {
            mSidebarHeader.setRowsFocusable(focusable);
        }
    }

    @Override
    public void onDestroyView() {
        if (mSidebarHeader != null) {
            mSidebarHeader.release();
            mSidebarHeader = null;
        }

        super.onDestroyView();
    }

    public void setOnHeaderLongPressedListener(OnHeaderLongPressedListener listener) {
        mOnHeaderLongPressedListener = listener;
    }

    private final ItemBridgeAdapter.AdapterListener mCustomAdapterListener =
            new ItemBridgeAdapter.AdapterListener() {
                @Override
                public void onCreate(final ItemBridgeAdapter.ViewHolder viewHolder) {
                    ItemBridgeAdapter.Wrapper wrapper = (ItemBridgeAdapter.Wrapper) Helpers.getField(ExtendedHeadersSupportFragment.this, "mWrapper");
                    OnLayoutChangeListener layoutChangeListener = (OnLayoutChangeListener) Helpers.getField(ExtendedHeadersSupportFragment.this, "sLayoutChangeListener");

                    View headerView = viewHolder.getViewHolder().view;
                    headerView.setOnClickListener(v -> {
                        OnHeaderClickedListener onHeaderClickedListener =
                                (OnHeaderClickedListener) Helpers.getField(ExtendedHeadersSupportFragment.this, "mOnHeaderClickedListener");
                        if (onHeaderClickedListener != null) {
                            onHeaderClickedListener.onHeaderClicked(
                                    (RowHeaderPresenter.ViewHolder) viewHolder.getViewHolder(),
                                    (Row) viewHolder.getItem());
                        }
                    });

                    // NEW CODE
                    headerView.setOnLongClickListener(v -> {
                        if (mOnHeaderLongPressedListener != null) {
                            mOnHeaderLongPressedListener.onHeaderLongPressed(
                                    (RowHeaderPresenter.ViewHolder) viewHolder.getViewHolder(),
                                    (Row) viewHolder.getItem());
                            return true; // don't provoke single click event
                        }

                        return false; // work as usual
                    });

                    // NEW CODE
                    headerView.setOnKeyListener((v, keyCode, event) -> {
                        if (mOnHeaderLongPressedListener != null) {
                            if (KeyHelpers.isMenuKey(keyCode)) {
                                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                                    mOnHeaderLongPressedListener.onHeaderLongPressed(
                                            (RowHeaderPresenter.ViewHolder) viewHolder.getViewHolder(),
                                            (Row) viewHolder.getItem());
                                }
                            }
                        }

                        return false; // enable navigation events
                    });

                    if (wrapper != null) {
                        viewHolder.itemView.addOnLayoutChangeListener(layoutChangeListener);
                    } else {
                        headerView.addOnLayoutChangeListener(layoutChangeListener);
                    }
                }

            };
}
