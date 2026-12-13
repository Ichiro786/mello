package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse;

import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import android.graphics.drawable.Drawable;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion;

import java.util.ArrayList;
import java.util.List;

/**
 * TUBIO: "spotlight" hero of the browse screen (streaming-service look).<br/>
 * Big art of the focused video, full-bleed, fading into the background on the left and at the bottom,
 * with title / meta / description on the left.<br/>
 * Cheap on purpose: ONE ImageView, focus changes are debounced, a single Glide request in flight (Glide cancels the
 * previous request of the same ImageView), RGB_565 at screen size, 200ms crossfade.
 */
public class TubioSpotlightView extends FrameLayout {
    private static final long DEBOUNCE_MS = 300;
    /** Top of the first row while the hero row is selected: the row overlaps the bottom of the art ( look) */
    private static final float ROWS_TOP_PERCENT = 0.585f;
    private static final float DIMMED_IMAGE_ALPHA = 0.42f;
    private final ImageView mImage;
    private final View mText;
    private final TextView mTitle;
    private final TextView mMeta;
    private final TextView mDesc;
    private final RequestOptions mOptions;
    private final Runnable mApplyPending = this::applyPending;
    private Video mPending;
    private String mShownKey;
    private boolean mActive;
    private boolean mHasContent;
    private boolean mFirstRow = true;
    private boolean mSidebarShowing;

    public TubioSpotlightView(@NonNull Context context) {
        this(context, null);
    }

    public TubioSpotlightView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        LayoutInflater.from(context).inflate(R.layout.tubio_browse_spotlight, this, true);

        mImage = findViewById(R.id.tubio_spotlight_image);
        mText = findViewById(R.id.tubio_spotlight_text);
        mTitle = findViewById(R.id.tubio_spotlight_title);
        mMeta = findViewById(R.id.tubio_spotlight_meta);
        mDesc = findViewById(R.id.tubio_spotlight_desc);

        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        mOptions = new RequestOptions()
                .format(DecodeFormat.PREFER_RGB_565)
                .centerCrop()
                .override(metrics.widthPixels, getHeightPx(context));

        // Text block sits just above the first row
        LayoutParams textParams = (LayoutParams) mText.getLayoutParams();
        textParams.bottomMargin = getHeightPx(context) - getRowsTopPx()
                + context.getResources().getDimensionPixelSize(R.dimen.tubio_browse_spotlight_text_bottom);
        mText.setLayoutParams(textParams);

        setVisibility(GONE);
    }

    /**
     * Height of the hero: full screen (art is full-bleed, rows float over its bottom).<br/>
     * Context may be null (fragment not attached yet) - system metrics are used for that reason.
     */
    public static int getHeightPx(@Nullable Context context) {
        DisplayMetrics metrics = context != null ? context.getResources().getDisplayMetrics() : android.content.res.Resources.getSystem().getDisplayMetrics();
        return metrics.heightPixels;
    }

    /**
     * Top of the first row while the hero row is selected. Safe to call before the fragment is attached.
     */
    public static int getRowsTopPx() {
        return Math.round(android.content.res.Resources.getSystem().getDisplayMetrics().heightPixels * ROWS_TOP_PERCENT);
    }

    /**
     * Hero is shown for row sections only. Called on every section change: clears the previous art.
     */
    public void setActive(boolean active) {
        mActive = active;
        mPending = null;
        mShownKey = null;
        mHasContent = false;
        removeCallbacks(mApplyPending);
        clearImage();
        mText.animate().cancel();
        mText.setAlpha(0f);
        animate().cancel();
        setVisibility(GONE);
    }

    /**
     * Sidebar visible: hide the hero text (the sidebar floats over it)
     */
    public void setSidebarShowing(boolean showing) {
        mSidebarShowing = showing;
        updateMode(true);
    }

    /**
     * Focused video changed. Debounced.
     *
     * @param firstRow first row = full hero. Other rows = dimmed art only (rows cover the text area).
     */
    public void setVideo(Video video, boolean firstRow) {
        if (!mActive || video == null) {
            return;
        }

        mFirstRow = firstRow;
        updateMode(true);

        mPending = video;
        removeCallbacks(mApplyPending);
        postDelayed(mApplyPending, mHasContent ? DEBOUNCE_MS : 0);
    }

    private void applyPending() {
        Video video = mPending;

        if (!mActive || video == null) {
            return;
        }

        String key = video.videoId + "|" + video.playlistId + "|" + video.getCardImageUrl();

        if (key.equals(mShownKey)) {
            return;
        }

        mShownKey = key;

        mTitle.setText(video.getTitle());
        setTextOrHide(mMeta, getMeta(video));
        setTextOrHide(mDesc, video.description != null ? video.description.trim() : null);

        List<String> urls = getImageUrls(video);

        if (urls.isEmpty()) {
            clearImage();
        } else {
            loadImage(urls, 0, key);
        }

        if (!mHasContent) {
            mHasContent = true;
            setAlpha(0f);
            setVisibility(VISIBLE);
            ConvxMotion.animateArtworkReveal(this, 1f);
        }

        updateMode(false);
    }

    private void updateMode(boolean animated) {
        float textAlpha = mHasContent && mFirstRow && !mSidebarShowing ? 1f : 0f;
        float imageAlpha = mFirstRow ? 1f : DIMMED_IMAGE_ALPHA;

        if (animated) {
            ConvxMotion.animateFade(mText, textAlpha);
            ConvxMotion.animateFade(mImage, imageAlpha);
        } else {
            // cancel a running fade first, otherwise it overrides the value set here
            mText.animate().cancel();
            mImage.animate().cancel();
            mText.setAlpha(textAlpha);
            mImage.setAlpha(imageAlpha);
        }
    }

    private static CharSequence getMeta(Video video) {
        CharSequence meta = video.getCardSecondTitle();

        if (TextUtils.isEmpty(meta)) {
            meta = video.getAuthor();
        }

        return meta;
    }

    private static void setTextOrHide(TextView view, CharSequence text) {
        if (TextUtils.isEmpty(text)) {
            view.setVisibility(GONE);
        } else {
            view.setText(text);
            view.setVisibility(VISIBLE);
        }
    }

    /**
     * maxresdefault (clean 16:9) first, then the card thumbnail, then hqdefault.
     * maxresdefault does not exist for every video (404) - the Glide listener falls back to the next url.
     */
    private static List<String> getImageUrls(Video video) {
        List<String> urls = new ArrayList<>();

        if (video.videoId != null) {
            urls.add("https://i.ytimg.com/vi/" + video.videoId + "/maxresdefault.jpg");
        }

        if (video.getCardImageUrl() != null) {
            urls.add(video.getCardImageUrl());
        }

        if (video.videoId != null) {
            urls.add("https://i.ytimg.com/vi/" + video.videoId + "/hqdefault.jpg");
        }

        return urls;
    }

    private void loadImage(List<String> urls, int index, String key) {
        if (!key.equals(mShownKey)) {
            return; // outdated request
        }

        if (index >= urls.size()) {
            clearImage();
            return;
        }

        try {
            Glide.with(getContext())
                    .load(urls.get(index))
                    .apply(mOptions)
                    .transition(DrawableTransitionOptions.withCrossFade((int) ConvxMotion.artworkDurationMs()))
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                            post(() -> loadImage(urls, index + 1, key)); // 404 -> next quality
                            return true;
                        }

                        @Override
                        public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                            return false;
                        }
                    })
                    .into(mImage);
        } catch (IllegalArgumentException | ExceptionInInitializerError e) {
            // Destroyed activity / Glide init error
            e.printStackTrace();
        }
    }

    private void clearImage() {
        try {
            Glide.with(getContext()).clear(mImage);
        } catch (IllegalArgumentException | ExceptionInInitializerError e) {
            e.printStackTrace();
        }

        mImage.setImageDrawable(null);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();

        removeCallbacks(mApplyPending);
    }
}
