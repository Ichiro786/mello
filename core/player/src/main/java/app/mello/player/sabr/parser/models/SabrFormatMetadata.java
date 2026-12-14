package app.mello.player.sabr.parser.models;

import androidx.media3.common.Metadata;

import java.util.Objects;

/**
 * Carries YouTube's SABR format discriminator through Media3 track selection. Media3 metadata
 * entries are no longer Parcelable, so the 2.10 parcel plumbing is gone.
 */
public final class SabrFormatMetadata implements Metadata.Entry {
    public final String xTags;
    public final String audioTrackId;

    public SabrFormatMetadata(String xTags, String audioTrackId) {
        this.xTags = xTags;
        this.audioTrackId = audioTrackId;
    }

    @Override
    public boolean equals(Object obj) {
        return this == obj || obj instanceof SabrFormatMetadata
                && Objects.equals(xTags, ((SabrFormatMetadata) obj).xTags)
                && Objects.equals(audioTrackId, ((SabrFormatMetadata) obj).audioTrackId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(xTags, audioTrackId);
    }
}
