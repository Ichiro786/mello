package app.mello.player.sabr.parser.adapter;

import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.text.SubtitleParser;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import app.mello.player.sabr.parser.SabrStream;
import app.mello.player.sabr.parser.exceptions.SabrReloadPlayerError;
import app.mello.player.sabr.parser.exceptions.PoTokenError;
import app.mello.player.sabr.parser.exceptions.SabrBackoffError;
import app.mello.player.sabr.parser.exceptions.SabrProtocolError;
import app.mello.player.sabr.parser.misc.SabrExtractorInput;
import com.liskovsoft.sharedutils.mylogger.Log;

import java.io.IOException;

/**
 * Feeds a SABR response to Media3's Matroska/WebM extractor. Media3 made
 * {@link MatroskaExtractor#read} final, so this adapter delegates rather than extends.
 */
public class SabrMatroskaAdapter implements Extractor {
    private static final String TAG = SabrMatroskaAdapter.class.getSimpleName();
    public static final int FLAG_DISABLE_SEEK_FOR_CUES = MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES;
    private final SabrStream sabrStream;
    private final SabrExtractorInput extractorInput;
    private final MatroskaExtractor delegate;

    public SabrMatroskaAdapter(SabrStream sabrStream) {
        this(0, sabrStream);
    }

    public SabrMatroskaAdapter(int flags, SabrStream sabrStream) {
        this.delegate = new MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED,
                flags | MatroskaExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA);
        this.sabrStream = sabrStream;
        this.extractorInput = new SabrExtractorInput(sabrStream, true); // a live WebM segment is a whole WebM file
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
        } catch (SabrReloadPlayerError | SabrBackoffError | PoTokenError | SabrProtocolError e) {
            // Swallowed below, a SabrProtocolError ended the chunk as if it had loaded, empty, and the app never heard of it
            Log.e(TAG, "Propagating SABR control signal: %s", e.getMessage());
            throw e;
        } catch (Exception e) {
            Log.e(TAG, "User doing seek? %s: %s", e.getClass().getSimpleName(), e.getMessage());
            e.printStackTrace();

            IOException connectionError = SabrStream.getConnectionError(e);

            if (connectionError != null) {
                // FIX: the connection broke in the middle of the response. A media network that stalls is left as after a
                // failed load (see DefaultSabrChunkSource.onChunkLoadCompleted).
                sabrStream.setResponseError(connectionError);
            }
        } finally {
            if (result != RESULT_CONTINUE) {
                Log.e(TAG, "MatroskaAdapter: disposing, result=%s", result);
                extractorInput.dispose();
            }
        }

        return result;
    }
}
