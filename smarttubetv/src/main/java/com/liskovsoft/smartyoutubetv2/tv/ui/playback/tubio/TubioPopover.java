package com.liskovsoft.smartyoutubetv2.tv.ui.playback.tubio;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.leanback.widget.VerticalGridView;
import androidx.recyclerview.widget.RecyclerView;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Popover: small dark glass panel anchored above a player icon, header + plain text rows,
 * focused row = white pill, check mark on the active one.<br/>
 * Lives inside the playback fragment's view tree (no window switch). While open it traps D-pad focus,
 * BACK only closes the popover and picking a row applies it immediately.<br/>
 * No blur, no shadows: the glass look is a static drawable. Animations: fade + slight scale, 150ms in / 120ms out.
 */
public class TubioPopover extends FrameLayout {
    public interface Listener {
        void onPopoverShown();
        void onPopoverDismissed();
    }

    private final PopoverAdapter mAdapter = new PopoverAdapter();
    private View mPanel;
    private TextView mTitle;
    private VerticalGridView mList;
    private View mFade;
    private View mAnchor;
    private Listener mListener;
    private boolean mOpen;
    private int mMaxRows;
    private int mRowHeight;

    public TubioPopover(Context context) {
        this(context, null);
    }

    public TubioPopover(Context context, AttributeSet attrs) {
        super(context, attrs);

        mMaxRows = getResources().getInteger(R.integer.tubio_player_popover_max_rows);
        mRowHeight = getResources().getDimensionPixelSize(R.dimen.tubio_player_popover_row_height);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();

        mPanel = findViewById(R.id.tubio_popover_panel);
        mTitle = findViewById(R.id.tubio_popover_title);
        mList = findViewById(R.id.tubio_popover_list);
        mFade = findViewById(R.id.tubio_popover_fade);

        mList.setAdapter(mAdapter);
        // Rows may stick out sideways (the focused pill is wider than the panel) but never above/below the list:
        // scrolled rows would draw over the header and under the panel's bottom edge
        final int overhang = getResources().getDimensionPixelSize(R.dimen.tubio_player_popover_screen_margin);
        mList.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop || v.getClipBounds() == null) {
                v.setClipBounds(new Rect(-overhang, 0, right - left + overhang, bottom - top));
            }
        });
        mList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                updateFade();
            }
        });
    }

    public void setListener(Listener listener) {
        mListener = listener;
    }

    public boolean isOpen() {
        return mOpen;
    }

    /**
     * @param anchor player button the popover grows from (may be null: bottom-right fallback)
     */
    public void show(View anchor, String title, List<OptionItem> items) {
        if (items == null || items.isEmpty() || mPanel == null) {
            return;
        }

        mAnchor = anchor;
        mTitle.setText(title != null ? title.toUpperCase(Locale.getDefault()) : null);

        int selected = 0;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).isSelected()) {
                selected = i;
                break;
            }
        }

        mAdapter.setItems(items);

        // Max rows visible; a half row peeks out when the list scrolls 
        int count = items.size();
        mList.getLayoutParams().height = count > mMaxRows ? (int) ((mMaxRows + 0.5f) * mRowHeight) : count * mRowHeight;
        mList.setSelectedPosition(selected);
        mFade.setVisibility(GONE);

        positionPanel();

        mPanel.animate().cancel();
        mPanel.setAlpha(0f);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setVisibility(VISIBLE);
        mOpen = true;

        final ViewTreeObserver observer = getViewTreeObserver();
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                ViewTreeObserver vto = getViewTreeObserver();
                if (vto.isAlive()) {
                    vto.removeOnPreDrawListener(this);
                }

                if (!mOpen) {
                    return true;
                }

                // Grow from the anchor: pivot at the bottom, horizontally under the anchor center
                float pivotX = mPanel.getWidth();
                if (mAnchor != null) {
                    int[] anchorPos = new int[2];
                    int[] panelPos = new int[2];
                    mAnchor.getLocationInWindow(anchorPos);
                    mPanel.getLocationInWindow(panelPos);
                    pivotX = Math.max(0, Math.min(mPanel.getWidth(), anchorPos[0] + mAnchor.getWidth() / 2f - panelPos[0]));
                }
                mPanel.setPivotX(pivotX);
                mPanel.setPivotY(mPanel.getHeight());
                mPanel.setScaleX(0.94f);
                mPanel.setScaleY(0.94f);
                ConvxMotion.animatePopIn(mPanel);

                mList.requestFocus();
                updateFade();

                return true;
            }
        });

        if (mListener != null) {
            mListener.onPopoverShown();
        }
    }

    /**
     * @param restoreFocus give the focus back to the anchor button
     */
    public void dismiss(boolean restoreFocus) {
        if (!mOpen) {
            return;
        }

        mOpen = false;

        // Stop holding focus right away: the fade out must not eat key presses
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

        if (restoreFocus && mAnchor != null && mAnchor.isAttachedToWindow()) {
            mAnchor.requestFocus();
        }

        ConvxMotion.animatePopOut(mPanel, 0.96f, () -> {
            if (!mOpen) {
                setVisibility(GONE);
            }
        });

        mAnchor = null;

        if (mListener != null) {
            mListener.onPopoverDismissed();
        }
    }

    /**
     * Instant close without animation (controls are going away, view is destroyed...)
     */
    public void dismissNow() {
        if (mPanel != null) {
            ConvxMotion.cancelAll(mPanel);
        }

        boolean wasOpen = mOpen;
        mOpen = false;
        mAnchor = null;
        setVisibility(GONE);

        if (wasOpen && mListener != null) {
            mListener.onPopoverDismissed();
        }
    }

    private void positionPanel() {
        View parent = getParent() instanceof View ? (View) getParent() : null;
        int parentWidth = parent != null ? parent.getWidth() : 0;
        int parentHeight = parent != null ? parent.getHeight() : 0;
        int margin = getResources().getDimensionPixelSize(R.dimen.tubio_player_popover_screen_margin);
        int gap = getResources().getDimensionPixelSize(R.dimen.tubio_player_popover_gap);

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mPanel.getLayoutParams();
        lp.gravity = Gravity.BOTTOM | Gravity.RIGHT;

        if (mAnchor != null && parent != null && parentWidth > 0) {
            int[] anchorPos = new int[2];
            int[] parentPos = new int[2];
            mAnchor.getLocationInWindow(anchorPos);
            parent.getLocationInWindow(parentPos);

            int anchorRight = anchorPos[0] - parentPos[0] + mAnchor.getWidth();
            int anchorTop = anchorPos[1] - parentPos[1];

            // Right edge of the panel = right edge of the anchor (stay inside the screen margins)
            lp.rightMargin = Math.max(margin, parentWidth - anchorRight);
            lp.bottomMargin = Math.max(margin, parentHeight - anchorTop + gap);
        } else {
            lp.rightMargin = margin * 2;
            lp.bottomMargin = parentHeight > 0 ? parentHeight / 4 : margin * 4;
        }

        mPanel.setLayoutParams(lp);
    }

    private void updateFade() {
        mFade.setVisibility(mList.canScrollVertically(1) ? VISIBLE : GONE);
    }

    private void onRowClicked(OptionItem item) {
        // Close first (snappy), then apply: callbacks may be slow (track switch, dialogs...)
        dismiss(true);
        item.onSelect(true);
    }

    // Focus trap + BACK handling

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (!mOpen) {
            return super.dispatchKeyEvent(event);
        }

        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                // Closes the popover only (not the controls, not the player)
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    dismiss(true);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                // Children get the key first (they rarely use it). Then move the focus ourselves: returning true below
                // stops ViewRootImpl's own focus navigation, which would otherwise be the thing moving between rows.
                if (!super.dispatchKeyEvent(event) && event.getAction() == KeyEvent.ACTION_DOWN) {
                    moveFocus(toFocusDirection(event.getKeyCode()));
                }
                return true; // never leak navigation to the controls underneath
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    private void moveFocus(int direction) {
        View focused = findFocus();

        if (focused == null) {
            mList.requestFocus();
            return;
        }

        // Goes through the grid's layout manager: scrolls the list when the next row is off screen
        View next = focused.focusSearch(direction);

        if (next != null && next != focused && isInside(next)) {
            next.requestFocus(direction);
        }
    }

    private boolean isInside(View view) {
        for (Object parent = view; parent instanceof View; parent = ((View) parent).getParent()) {
            if (parent == this) {
                return true;
            }
        }

        return false;
    }

    private static int toFocusDirection(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return FOCUS_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return FOCUS_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return FOCUS_LEFT;
            default:
                return FOCUS_RIGHT;
        }
    }

    @Override
    public View focusSearch(View focused, int direction) {
        // Nothing inside the list to move to: stay where we are instead of jumping to the controls
        return mOpen && focused != null ? focused : super.focusSearch(focused, direction);
    }

    private class PopoverAdapter extends RecyclerView.Adapter<PopoverAdapter.RowHolder> {
        private final List<OptionItem> mItems = new ArrayList<>();

        void setItems(List<OptionItem> items) {
            mItems.clear();
            mItems.addAll(items);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public RowHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RowHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.tubio_player_popover_row, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RowHolder holder, int position) {
            OptionItem item = mItems.get(position);
            holder.text.setText(item.getTitle());
            holder.check.setVisibility(item.isSelected() ? VISIBLE : GONE);
            holder.itemView.setActivated(item.isSelected());
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        class RowHolder extends RecyclerView.ViewHolder {
            final TextView text;
            final View check;

            RowHolder(View itemView) {
                super(itemView);
                text = itemView.findViewById(R.id.tubio_popover_row_text);
                check = itemView.findViewById(R.id.tubio_popover_row_check);
                itemView.setOnClickListener(v -> {
                    int position = getAdapterPosition();
                    if (position != RecyclerView.NO_POSITION && position < mItems.size()) {
                        onRowClicked(mItems.get(position));
                    }
                });
            }
        }
    }
}
