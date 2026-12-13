package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import androidx.annotation.NonNull;
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;

import java.nio.charset.Charset;
import java.security.MessageDigest;

/**
 * TUBIO DESIGN SYSTEM: cheap backdrop blur for Glide.<br/>
 * Downsamples first (default 1/8) so the blur runs on a tiny bitmap, which is fast on any TV CPU.
 * Use it once per image (ambient backdrops, glass panels over a known image). Never per frame.
 * <pre>
 * Glide.with(ctx).load(url).transform(new BlurTransformation(18, 8)).into(imageView);
 * </pre>
 */
public class BlurTransformation extends BitmapTransformation {
    private static final String ID = "tubio.BlurTransformation.v1";
    private final int mRadius;
    private final int mSampling;

    public BlurTransformation() {
        this(18, 8);
    }

    public BlurTransformation(int radius, int sampling) {
        mRadius = Math.max(1, radius);
        mSampling = Math.max(1, sampling);
    }

    @Override
    protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap toTransform, int outWidth, int outHeight) {
        int width = Math.max(1, toTransform.getWidth() / mSampling);
        int height = Math.max(1, toTransform.getHeight() / mSampling);

        Bitmap bitmap = pool.get(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(1f / mSampling, 1f / mSampling);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(toTransform, 0, 0, paint);

        return StackBlur.blur(bitmap, mRadius);
    }

    @Override
    public void updateDiskCacheKey(@NonNull MessageDigest messageDigest) {
        messageDigest.update((ID + mRadius + mSampling).getBytes(Charset.forName("UTF-8")));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof BlurTransformation &&
                ((BlurTransformation) o).mRadius == mRadius &&
                ((BlurTransformation) o).mSampling == mSampling;
    }

    @Override
    public int hashCode() {
        return ID.hashCode() + mRadius * 1000 + mSampling * 10;
    }
}
