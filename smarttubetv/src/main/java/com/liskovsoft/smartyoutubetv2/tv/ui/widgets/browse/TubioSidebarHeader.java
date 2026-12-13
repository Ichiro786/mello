package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse;

import android.app.Activity;
import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AccountSelectionPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.AccountSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.AccountChangeListener;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.time.DateTimeView;

/**
 * TUBIO: top of the sidebar panel (see lb_headers_fragment.xml):
 * profile row (avatar + account name + clock, opens "Who's watching") and the Search row.<br/>
 * Replaces the search / account orbs of the old title bar.
 */
public class TubioSidebarHeader implements AccountChangeListener {
    private final Context mContext;
    private final View mProfileRow;
    private final View mSearchRow;
    private final ImageView mAvatar;
    private final TextView mName;
    private final DateTimeView mClock;
    private final View mHeadersGrid;
    private final int mAvatarPadding;
    private boolean mReleased;

    public TubioSidebarHeader(View root, View headersGrid) {
        mContext = root.getContext();
        mHeadersGrid = headersGrid;
        mProfileRow = root.findViewById(R.id.tubio_browse_profile_row);
        mSearchRow = root.findViewById(R.id.tubio_browse_search_row);
        mAvatar = root.findViewById(R.id.tubio_browse_profile_avatar);
        mName = root.findViewById(R.id.tubio_browse_profile_name);
        mClock = root.findViewById(R.id.tubio_browse_clock);
        mAvatarPadding = mAvatar != null ? mAvatar.getPaddingLeft() : 0;

        setupProfileRow();
        setupSearchRow();
        setupClock();

        MediaServiceManager.instance().addAccountListener(this);
        refresh();
        Utils.postDelayed(this::refresh, 1_000); // give a time to the engine to fetch an updated avatar url
    }

    private void setupProfileRow() {
        if (mProfileRow == null) {
            return;
        }

        mProfileRow.setOnClickListener(v -> AccountSelectionPresenter.instance(mContext).show(true));
        mProfileRow.setOnLongClickListener(v -> {
            AccountSettingsPresenter.instance(mContext).show();
            return true;
        });
        mProfileRow.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && mSearchRow != null) {
                    mSearchRow.requestFocus();
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                return true; // topmost: don't escape to the title bar
            }
            return false;
        });
    }

    private void setupSearchRow() {
        if (mSearchRow == null) {
            return;
        }

        mSearchRow.setOnClickListener(v -> SearchPresenter.instance(mContext).startSearch(null));
        mSearchRow.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && mProfileRow != null) {
                    mProfileRow.requestFocus();
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && mHeadersGrid != null) {
                    mHeadersGrid.requestFocus();
                }
                return true;
            }
            return false;
        });
    }

    private void setupClock() {
        if (mClock != null) {
            mClock.showDate(false);
            mClock.onTickle();
        }
    }

    /**
     * Called when DPAD UP is pressed on the first section: move focus to the Search row.
     */
    public boolean focusSearchRow() {
        return mSearchRow != null && mSearchRow.requestFocus();
    }

    /**
     * The rows live outside of the leanback headers list, so they stay focusable while the sidebar is slid away.
     * Keep them out of focus search then.
     */
    public void setRowsFocusable(boolean focusable) {
        if (mProfileRow != null) {
            mProfileRow.setFocusable(focusable);
        }
        if (mSearchRow != null) {
            mSearchRow.setFocusable(focusable);
        }
    }

    public void refresh() {
        if (mReleased || mName == null || mAvatar == null) {
            return;
        }

        Account current = MediaServiceManager.instance().getSelectedAccount();

        if (current == null) {
            mName.setText(R.string.tubio_browse_guest);
            showPlaceholderAvatar();
            return;
        }

        String name = current.getName() != null ? current.getName() : current.getEmail();
        mName.setText(name != null ? name : mContext.getString(R.string.tubio_browse_guest));

        if (current.getAvatarImageUrl() != null) {
            loadAvatar(current.getAvatarImageUrl());
        } else {
            showPlaceholderAvatar();
        }
    }

    private void showPlaceholderAvatar() {
        mAvatar.setPadding(mAvatarPadding, mAvatarPadding, mAvatarPadding, mAvatarPadding);
        mAvatar.setImageResource(R.drawable.tubio_browse_ic_account_light);
    }

    private void loadAvatar(String url) {
        if (mContext instanceof Activity && !Utils.checkActivity((Activity) mContext)) {
            return;
        }

        mAvatar.setPadding(0, 0, 0, 0);

        try {
            Glide.with(mContext)
                    .load(url)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .override(mAvatar.getLayoutParams().width, mAvatar.getLayoutParams().height)
                    .circleCrop()
                    .error(R.drawable.tubio_browse_ic_account_light)
                    .into(mAvatar);
        } catch (ExceptionInInitializerError | IllegalArgumentException e) {
            // Glide Kivi error / destroyed activity
            e.printStackTrace();
        }
    }

    @Override
    public void onAccountChanged(Account account) {
        refresh();
    }

    public void release() {
        mReleased = true;
        MediaServiceManager.instance().removeAccountListener(this);
    }
}
