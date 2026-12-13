package com.liskovsoft.smartyoutubetv2.tv.presenter;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.leanback.widget.HeaderItem;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.PageRow;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.RowHeaderPresenter;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.util.ViewUtil;

public class IconHeaderItemPresenter extends RowHeaderPresenter {
    private static final String TAG = IconHeaderItemPresenter.class.getSimpleName();
    private final int mResId;
    private final String mIconUrl;
    private final GroupStartResolver mGroupResolver;
    private Drawable mDefaultIcon;

    /**
     * TUBIO: tells whether a header is the first user-pinned item (channel/playlist), which gets a dimmed group label above it.
     */
    public interface GroupStartResolver {
        boolean isGroupStart(Object row);
    }

    public IconHeaderItemPresenter(int resId, String iconUrl) {
        this(resId, iconUrl, null);
    }

    public IconHeaderItemPresenter(int resId, String iconUrl, GroupStartResolver groupResolver) {
        mResId = resId;
        mIconUrl = iconUrl;
        mGroupResolver = groupResolver;
    }

    @Override
    public ViewHolder onCreateViewHolder(ViewGroup viewGroup) {
        LayoutInflater inflater = (LayoutInflater) viewGroup.getContext()
                .getSystemService(Context.LAYOUT_INFLATER_SERVICE);
        mDefaultIcon = new ColorDrawable(ContextCompat.getColor(viewGroup.getContext(), R.color.lb_grey));

        // TUBIO: inflate against the parent so the row gets its XML layout params (match_parent pill)
        View view = inflater.inflate(R.layout.icon_header_item, viewGroup, false);

        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(Presenter.ViewHolder viewHolder, Object item) {
        HeaderItem headerItem;

        if (item instanceof PageRow) {
            headerItem = ((PageRow) item).getHeaderItem();
        } else {
            headerItem = ((ListRow) item).getHeaderItem();
        }

        View rootView = viewHolder.view;
        rootView.setFocusable(true);

        ImageView iconView = rootView.findViewById(R.id.header_icon);
        if (iconView != null) {
            if (mIconUrl != null) {
                Glide.with(rootView.getContext())
                        .load(mIconUrl)
                        .apply(ViewUtil.glideOptions().error(mDefaultIcon))
                        .circleCrop() // channel avatars: keep them colorful, never tint
                        .listener(mErrorListener)
                        .into(iconView);

                ImageViewCompat.setImageTintList(iconView, null);
            } else {
                Drawable icon = mResId > 0 ? ContextCompat.getDrawable(rootView.getContext(), mResId) : mDefaultIcon;
                iconView.setImageDrawable(icon);

                // Section icons are monochrome glyphs: white when idle, dark on the white focused pill
                ColorStateList tint = mResId > 0 ?
                        ContextCompat.getColorStateList(rootView.getContext(), R.color.tubio_icon_on_pill) : null;
                ImageViewCompat.setImageTintList(iconView, tint);
            }
        }

        TextView label = rootView.findViewById(R.id.header_label);
        if (label != null) {
            label.setText(headerItem.getName());
        }

        View group = rootView.findViewById(R.id.header_group);
        if (group != null) {
            group.setVisibility(mGroupResolver != null && mGroupResolver.isGroupStart(item) ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    public void onUnbindViewHolder(Presenter.ViewHolder viewHolder) {
        // NOP
    }

    /**
     * TUBIO: leanback dims unselected headers to 50% alpha. That would stack with the already
     * translucent idle text color and wash out the white focus pill while it animates.
     * The look is fully state driven (tubio_pill_selector + tubio_text_on_pill), so never touch alpha.
     */
    @Override
    protected void onSelectLevelChanged(RowHeaderPresenter.ViewHolder holder) {
        holder.view.setAlpha(1f);
    }

    private final RequestListener<Drawable> mErrorListener = new RequestListener<Drawable>() {
        @Override
        public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
            Log.e(TAG, "Glide load failed: " + e);
            return false;
        }

        @Override
        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
            return false;
        }
    };
}
