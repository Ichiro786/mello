package app.mello.player.sabr.manifest;

import androidx.annotation.Nullable;
import androidx.media3.common.Format;

/**
 * SABR-only facts about a format. The ExoPlayer 2.10 fork carried these as extra fields on
 * {@code Format} ({@code isDrc}, {@code lastModified}); Media3 keeps them in
 * {@link Format#customData} instead, so the player core needs no forked Media3.
 */
public final class SabrFormatData {
    public final boolean isDrc;
    /** Last-modified ("lmt") of the format, or {@link Format#NO_VALUE}. */
    public final long lastModified;

    public SabrFormatData(boolean isDrc, long lastModified) {
        this.isDrc = isDrc;
        this.lastModified = lastModified;
    }

    @Nullable
    private static SabrFormatData of(@Nullable Format format) {
        return format != null && format.customData instanceof SabrFormatData
                ? (SabrFormatData) format.customData : null;
    }

    public static long lastModified(@Nullable Format format) {
        SabrFormatData data = of(format);
        return data != null ? data.lastModified : Format.NO_VALUE;
    }

    public static boolean isDrc(@Nullable Format format) {
        SabrFormatData data = of(format);
        return data != null && data.isDrc;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof SabrFormatData)) {
            return false;
        }
        SabrFormatData other = (SabrFormatData) obj;
        return isDrc == other.isDrc && lastModified == other.lastModified;
    }

    @Override
    public int hashCode() {
        return 31 * (isDrc ? 1 : 0) + (int) (lastModified ^ (lastModified >>> 32));
    }

    @Override
    public String toString() {
        return "SabrFormatData(drc=" + isDrc + ", lmt=" + lastModified + ")";
    }
}
