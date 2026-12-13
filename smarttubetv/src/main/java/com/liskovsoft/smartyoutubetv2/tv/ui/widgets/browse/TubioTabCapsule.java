package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion;

import java.util.ArrayList;
import java.util.List;

/**
 * TUBIO: floating glass tab capsule at the top of the browse screen (top navigation).<br/>
 * Tabs = the essential sections (Home, Subscriptions, History, Playlists, More...), Music shortcut, and Search.<br/>
 * Uses Convx's MotionTokens springs & push curve via [ConvxMotion].
 */
public class TubioTabCapsule extends LinearLayout {
    private static final long SWITCH_DEBOUNCE_MS = 280;
    public static final int SEARCH_ID = Integer.MIN_VALUE;
    public static final int MUSIC_ID = Integer.MIN_VALUE + 1;

    public interface Listener {
        void onTabSelected(int sectionId);

        void onMusic();

        void onSearch();
    }

    public static class Tab {
        final int id;
        final CharSequence title;

        public Tab(int id, CharSequence title) {
            this.id = id;
            this.title = title;
        }
    }

    private final List<Tab> mTabs = new ArrayList<>();
    private Listener mListener;
    private int mActiveId = -1;
    private int mPendingId = -1;
    private boolean mHiddenBySidebar;
    private final Runnable mSwitch = this::applyPendingSwitch;

    public TubioTabCapsule(@NonNull Context context) {
        this(context, null);
    }

    public TubioTabCapsule(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundResource(R.drawable.tubio_browse_capsule_bg);
        int inset = dp(4);
        setPadding(inset, inset, inset, inset + dp(4)); // + shadow plate (see tubio_browse_capsule_bg)
        setClipChildren(false);
        setClipToPadding(false);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
    }

    public void setListener(Listener listener) {
        mListener = listener;
    }

    /**
     * Rebuild the tabs. Cheap no-op when nothing changed.
     */
    public void setTabs(List<Tab> tabs) {
        if (sameTabs(tabs)) {
            return;
        }

        View focused = findFocus();
        int focusedId = focused != null && focused.getTag() instanceof Integer ? (int) focused.getTag() : Integer.MAX_VALUE;

        mTabs.clear();
        mTabs.addAll(tabs);
        removeAllViews();

        for (Tab tab : mTabs) {
            addView(createTab(tab));
        }

        addView(createMusic());
        addView(createSearch());

        setVisibility(mTabs.isEmpty() ? GONE : VISIBLE);
        updateActive();

        if (focusedId != Integer.MAX_VALUE) {
            View again = findViewWithTag(focusedId);
            if (again != null) {
                again.requestFocus();
            }
        }
    }

    public void setActiveId(int sectionId) {
        mActiveId = sectionId;
        updateActive();
    }

    /**
     * The sidebar shows the full section list: the capsule steps aside while it is open
     */
    public void setHiddenBySidebar(boolean hidden) {
        if (mHiddenBySidebar == hidden) {
            return;
        }

        mHiddenBySidebar = hidden;
        ConvxMotion.animateFade(this, hidden ? 0f : 1f);
        setDescendantFocusability(hidden ? FOCUS_BLOCK_DESCENDANTS : FOCUS_AFTER_DESCENDANTS);
    }

    public boolean hasTabs() {
        return !mTabs.isEmpty() && getVisibility() == VISIBLE && !mHiddenBySidebar;
    }

    /**
     * Focus the active tab (entering the capsule from the rows below)
     */
    public boolean focusActiveTab() {
        if (!hasTabs()) {
            return false;
        }

        View active = findViewWithTag(mActiveId);

        if (active == null) {
            active = getChildAt(0);
        }

        return active != null && active.requestFocus();
    }

    /**
     * Left / right inside the capsule. Stays on the edge tab instead of leaking focus to the sidebar.
     */
    public View findNextTab(View focused, int direction) {
        View next = FocusFinder.getInstance().findNextFocus(this, focused, direction);
        return next != null ? next : focused;
    }

    private TextView createTab(Tab tab) {
        TextView view = new TextView(getContext());
        view.setTag(tab.id);
        view.setText(tab.title);
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER);
        view.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.tubio_browse_capsule_text));
        view.setTextColor(ContextCompat.getColorStateList(getContext(), R.color.tubio_browse_capsule_text));
        int pad = getResources().getDimensionPixelSize(R.dimen.tubio_browse_capsule_tab_padding);
        view.setPadding(pad, 0, pad, 0);
        view.setMinWidth(dp(64));
        setupFocusable(view, tab.id);
        view.setLayoutParams(new LayoutParams(LayoutParams.WRAP_CONTENT, getResources().getDimensionPixelSize(R.dimen.tubio_browse_capsule_tab_height)));
        return view;
    }

    private ImageView createMusic() {
        ImageView view = new ImageView(getContext());
        view.setTag(MUSIC_ID);
        view.setImageResource(R.drawable.tubio_browse_ic_music);
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int size = getResources().getDimensionPixelSize(R.dimen.tubio_browse_capsule_tab_height);
        int iconPad = (size - getResources().getDimensionPixelSize(R.dimen.tubio_browse_capsule_icon)) / 2;
        view.setPadding(iconPad + dp(4), iconPad, iconPad + dp(4), iconPad);
        view.setContentDescription(getContext().getString(R.string.tubio_browse_music));
        setupFocusable(view, MUSIC_ID);
        view.setLayoutParams(new LayoutParams(LayoutParams.WRAP_CONTENT, size));
        return view;
    }

    private ImageView createSearch() {
        ImageView view = new ImageView(getContext());
        view.setTag(SEARCH_ID);
        view.setImageResource(R.drawable.tubio_browse_ic_search);
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int size = getResources().getDimensionPixelSize(R.dimen.tubio_browse_capsule_tab_height);
        int iconPad = (size - getResources().getDimensionPixelSize(R.dimen.tubio_browse_capsule_icon)) / 2;
        view.setPadding(iconPad + dp(4), iconPad, iconPad + dp(4), iconPad);
        view.setContentDescription(getContext().getString(R.string.tubio_browse_search));
        setupFocusable(view, SEARCH_ID);
        view.setLayoutParams(new LayoutParams(LayoutParams.WRAP_CONTENT, size));
        return view;
    }

    private void setupFocusable(View view, int id) {
        view.setBackgroundResource(R.drawable.tubio_browse_capsule_tab);
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setOnClickListener(v -> {
            removeCallbacks(mSwitch);
            if (id == SEARCH_ID) {
                if (mListener != null) {
                    mListener.onSearch();
                }
            } else if (id == MUSIC_ID) {
                if (mListener != null) {
                    mListener.onMusic();
                }
            } else {
                switchTo(id);
            }
        });
        view.setOnFocusChangeListener((v, hasFocus) -> {
            ConvxMotion.animateCapsuleTabFocus(v, hasFocus, 1.04f);
            if (hasFocus && id != SEARCH_ID && id != MUSIC_ID && id != mActiveId) {
                mPendingId = id;
                removeCallbacks(mSwitch);
                postDelayed(mSwitch, SWITCH_DEBOUNCE_MS);
            } else if (hasFocus) {
                removeCallbacks(mSwitch);
            }
        });
    }

    private void applyPendingSwitch() {
        View focused = findFocus();

        // Only switch when the pending tab still has focus (user did not leave the capsule)
        if (focused != null && focused.getTag() instanceof Integer && (int) focused.getTag() == mPendingId) {
            switchTo(mPendingId);
        }
    }

    private void switchTo(int id) {
        if (id == mActiveId) {
            return;
        }

        setActiveId(id);

        if (mListener != null) {
            mListener.onTabSelected(id);
        }
    }

    private void updateActive() {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.setActivated(child.getTag() instanceof Integer && (int) child.getTag() == mActiveId);
        }
    }

    private boolean sameTabs(List<Tab> tabs) {
        if (tabs.size() != mTabs.size()) {
            return false;
        }

        for (int i = 0; i < tabs.size(); i++) {
            Tab a = tabs.get(i);
            Tab b = mTabs.get(i);
            if (a.id != b.id || !String.valueOf(a.title).equals(String.valueOf(b.title))) {
                return false;
            }
        }

        return true;
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(mSwitch);
    }
}
