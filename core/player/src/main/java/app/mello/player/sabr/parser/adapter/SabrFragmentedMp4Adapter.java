package app.mello.player.sabr.parser.adapter;

import androidx.annotation.Nullable;

import androidx.media3.common.Format;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.text.SubtitleParser;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.TrackOutput;
import androidx.media3.extractor.mp4.FragmentedMp4Extractor;
import androidx.media3.extractor.mp4.Track;
import app.mello.player.sabr.parser.SabrStream;
import app.mello.player.sabr.parser.misc.SabrExtractorInput;
import androidx.media3.common.util.TimestampAdjuster;
import com.liskovsoft.sharedutils.mylogger.Log;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Feeds a SABR response to Media3's fragmented MP4 extractor. Media3 made {@code read} final on
 * its extractors, so this adapter delegates rather than extends (the 2.10 port extended).
 */
public class SabrFragmentedMp4Adapter implements Extractor {
    private static final String TAG = SabrFragmentedMp4Adapter.class.getSimpleName();
    public static final int FLAG_ENABLE_EMSG_TRACK = FragmentedMp4Extractor.FLAG_ENABLE_EMSG_TRACK;
    private final SabrStream sabrStream;
    private final SabrExtractorInput extractorInput;
    private final FragmentedMp4Extractor delegate;

    public SabrFragmentedMp4Adapter(SabrStream sabrStream) {
        this(0, null, null, Collections.emptyList(), null, sabrStream);
    }

    public SabrFragmentedMp4Adapter(
            int flags,
            @Nullable TimestampAdjuster timestampAdjuster,
            @Nullable Track sideloadedTrack,
            List<Format> closedCaptionFormats,
            @Nullable TrackOutput additionalEmsgTrackOutput,
            SabrStream sabrStream) {
        // Raw subtitle data: SABR carries no in-band text, and closed captions stay with the renderer.
        this.delegate = new FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED,
                flags | FragmentedMp4Extractor.FLAG_EMIT_RAW_SUBTITLE_DATA, timestampAdjuster, sideloadedTrack,
                closedCaptionFormats, additionalEmsgTrackOutput);
        this.sabrStream = sabrStream;
        this.extractorInput = new SabrExtractorInput(sabrStream);
    }

    @Override
    public boolean sniff(ExtractorInput input) throws IOException {
        return delegate.sniff(input);
    }

    @Override
    public void init(ExtractorOutput output) {
        delegate.init(output);
    }

    @Override
    public void seek(long position, long timeUs) {
        delegate.seek(position, timeUs);
    }

    @Override
    public void release() {
        delegate.release();
    }

    @Override
    public Extractor getUnderlyingImplementation() {
        return delegate;
    }

    @Override
    public int read(ExtractorInput input, PositionHolder seekPosition)
            throws IOException {
        int result = RESULT_END_OF_INPUT;

        try {
            extractorInput.init(input);
            result = delegate.read(extractorInput, seekPosition);
        } catch (IOException | IllegalStateException e) {
            IOException connectionError = SabrStream.getConnectionError(e);

            if (connectionError == null) {
                throw e;
            }

            // FIX: a retry would resume the response at a byte offset, which a SABR request can't do ("Unknown part
            // encountered"), and fail the playback. The chunk ends with the media it has instead: the next request
            // gets the segment again, and SabrSampleDeduplicator drops what is already queued.
            Log.e(TAG, "Mp4Adapter: the response broke off: %s", e.getClass().getSimpleName());
            sabrStream.setResponseError(connectionError);
        } finally {
            if (result != RESULT_CONTINUE) {
                Log.e(TAG, "Mp4Adapter: disposing, result=%s", result);
                extractorInput.dispose();
            }
        }

        return result;
    }
}
