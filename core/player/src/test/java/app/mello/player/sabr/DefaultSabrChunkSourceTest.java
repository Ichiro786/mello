package app.mello.player.sabr;

import androidx.media3.exoplayer.source.MediaLoadData;
import androidx.media3.exoplayer.source.LoadEventInfo;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy;
import androidx.media3.exoplayer.source.SampleStream;
import androidx.media3.exoplayer.LoadingInfo;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.exoplayer.FormatHolder;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.source.SampleQueue;
import androidx.media3.common.TrackGroup;
import androidx.media3.exoplayer.source.chunk.BaseMediaChunkOutput;
import androidx.media3.exoplayer.source.chunk.ChunkHolder;
import androidx.media3.exoplayer.source.chunk.ContainerMediaChunk;
import androidx.media3.exoplayer.source.chunk.InitializationChunk;
import androidx.media3.exoplayer.source.chunk.MediaChunk;
import androidx.media3.exoplayer.source.chunk.SingleSampleMediaChunk;
import app.mello.player.sabr.manifest.AdaptationSet;
import app.mello.player.sabr.manifest.Period;
import app.mello.player.sabr.manifest.RangedUri;
import app.mello.player.sabr.manifest.Representation;
import app.mello.player.sabr.manifest.SabrManifest;
import app.mello.player.sabr.manifest.SegmentBase.SingleSegmentBase;
import app.mello.player.sabr.protos.videostreaming.StreamerContext.ClientInfo;
import androidx.media3.exoplayer.trackselection.FixedTrackSelection;
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection;
import androidx.media3.exoplayer.upstream.BandwidthMeter;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import androidx.media3.datasource.ByteArrayDataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import androidx.media3.exoplayer.upstream.LoaderErrorThrower;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.Util;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class DefaultSabrChunkSourceTest {
    private static final String CAPTION_URL =
            "https://www.youtube.com/api/timedtext?v=test&lang=en&fmt=vtt";
    private static final String SABR_URL =
            "https://rr1---sn-primary.googlevideo.com/videoplayback?"
                    + "mn=sn-primary%2Csn-secondary";
    private static final long DURATION_MS = 60_000;
    private static final byte[] CAPTIONS =
            Util.getUtf8Bytes("WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nTest captions\n");

    @Test
    public void webvttUsesCaptionGetInsteadOfSabrContainer() {
        assertRawTextRequest(MimeTypes.TEXT_VTT);
    }

    @Test
    public void ttmlUsesCaptionGetInsteadOfSabrContainer() {
        assertRawTextRequest(MimeTypes.APPLICATION_TTML);
    }

    @Test
    public void textWithoutContainerMimeTypeUsesCaptionGet() {
        assertRawTextRequest(null);
    }

    @Test
    public void enablingSubtitlesMidPlaybackKeepsOriginalCueTimestamps() {
        SabrManifest manifest = createManifest(createTextFormat(MimeTypes.TEXT_VTT), DURATION_MS);
        DefaultSabrChunkSource source = createSource(manifest);
        ChunkHolder out = new ChunkHolder();

        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(30_000_000).build(), 30_000_000, Collections.emptyList(), out);

        assertTrue(out.chunk instanceof SingleSampleMediaChunk);
        assertEquals(0, out.chunk.startTimeUs);
        assertEquals(DURATION_MS * 1_000, out.chunk.endTimeUs);
    }

    @Test
    public void loadedCaptionFileEndsStreamEvenWhenDurationIsUnknown() {
        SabrManifest manifest = createManifest(createTextFormat(MimeTypes.TEXT_VTT), C.TIME_UNSET);
        DefaultSabrChunkSource source = createSource(manifest);
        ChunkHolder out = new ChunkHolder();
        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), 0, Collections.emptyList(), out);
        MediaChunk captionChunk = (MediaChunk) out.chunk;
        out.clear();

        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), C.TIME_UNSET, Collections.singletonList(captionChunk), out);

        assertTrue(out.endOfStream);
        assertNull(out.chunk);
    }

    @Test
    public void seekingWithEmptyQueueReloadsTheWholeCaptionFile() {
        SabrManifest manifest = createManifest(createTextFormat(MimeTypes.TEXT_VTT), DURATION_MS);
        DefaultSabrChunkSource source = createSource(manifest);
        ChunkHolder out = new ChunkHolder();
        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(30_000_000).build(), 30_000_000, Collections.emptyList(), out);
        out.clear();

        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(5_000_000).build(), 5_000_000, Collections.emptyList(), out);

        assertTrue(out.chunk instanceof SingleSampleMediaChunk);
        assertEquals(CAPTION_URL, out.chunk.dataSpec.uri.toString());
        assertEquals(0, out.chunk.startTimeUs);
        assertFalse(out.endOfStream);
    }

    @Test
    public void loadsCaptionBytesAsOneTextSample() throws Exception {
        Format format = createTextFormat(MimeTypes.TEXT_VTT);
        DefaultSabrChunkSource source = createSource(createManifest(format, DURATION_MS));
        ChunkHolder out = new ChunkHolder();
        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), 0, Collections.emptyList(), out);
        assertTrue(out.chunk instanceof SingleSampleMediaChunk);
        SingleSampleMediaChunk chunk = (SingleSampleMediaChunk) out.chunk;
        SampleQueue sampleQueue = SampleQueue.createWithoutDrm(new DefaultAllocator(true, 1024));
        chunk.init(new BaseMediaChunkOutput(
                new int[] {C.TRACK_TYPE_TEXT}, new SampleQueue[] {sampleQueue}));

        chunk.load();
        source.onChunkLoadCompleted(chunk);

        assertTrue(chunk.isLoadCompleted());
        assertEquals(1, sampleQueue.getWriteIndex());
        FormatHolder formatHolder = new FormatHolder();
        DecoderInputBuffer buffer =
                new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL);
        assertEquals(C.RESULT_FORMAT_READ, sampleQueue.read(formatHolder, buffer, SampleStream.FLAG_REQUIRE_FORMAT, true));
        assertEquals(MimeTypes.TEXT_VTT, formatHolder.format.sampleMimeType);
        assertEquals(C.RESULT_BUFFER_READ, sampleQueue.read(formatHolder, buffer, 0, true));
        assertEquals(0, buffer.timeUs);
        buffer.flip();
        byte[] actual = new byte[buffer.data.remaining()];
        buffer.data.get(actual);
        assertArrayEquals(CAPTIONS, actual);
        out.clear();
        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), chunk.endTimeUs, Collections.singletonList(chunk), out);
        assertTrue(out.endOfStream);
        assertNull(out.chunk);
        sampleQueue.reset();
    }

    @Test
    public void captionRequestIncludesVisitorCookieWithoutSabrHeaders() {
        SabrManifest manifest = createManifest(
                DURATION_MS, "VISITOR_INFO1_LIVE=test",
                createAdaptationSet(createTextFormat(MimeTypes.TEXT_VTT), C.TRACK_TYPE_TEXT));
        ChunkHolder out = new ChunkHolder();

        createSource(manifest).getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), 0, Collections.emptyList(), out);

        assertEquals(Collections.singletonMap("Cookie", "VISITOR_INFO1_LIVE=test"),
                out.chunk.dataSpec.httpRequestHeaders);
        assertEquals(CAPTION_URL, out.chunk.dataSpec.uri.toString());
    }

    @Test
    public void enablingCaptionsDoesNotAdvertiseThemAsSabrFormats() {
        Format video = createVideoFormat();
        SabrManifest manifest = createManifest(
                DURATION_MS, null,
                createAdaptationSet(video, C.TRACK_TYPE_VIDEO),
                createAdaptationSet(createTextFormat(MimeTypes.TEXT_VTT), C.TRACK_TYPE_TEXT));
        DefaultSabrChunkSource videoSource = createSource(manifest, 0);
        createSource(manifest, 1);
        ChunkHolder out = new ChunkHolder();

        videoSource.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), 0, Collections.emptyList(), out);

        assertTrue(out.chunk instanceof ContainerMediaChunk);
        assertEquals(0, manifest.createVideoPlaybackAbrRequest(C.TRACK_TYPE_VIDEO, true)
                .getPreferredSubtitleFormatIdsCount());
        assertEquals(1, manifest.createVideoPlaybackAbrRequest(C.TRACK_TYPE_VIDEO, true)
                .getPreferredVideoFormatIdsCount());
    }

    @Test
    public void captionNetworkErrorsDoNotSwitchSabrCdn() {
        SabrManifest manifest = spy(createManifest(createTextFormat(MimeTypes.TEXT_VTT), DURATION_MS));
        DefaultSabrChunkSource source = createSource(manifest);
        ChunkHolder out = new ChunkHolder();
        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), 0, Collections.emptyList(), out);

        boolean handled = source.onChunkLoadError(
                out.chunk, true, new LoadErrorHandlingPolicy.LoadErrorInfo(
                        new LoadEventInfo(0, out.chunk.dataSpec, 0), new MediaLoadData(C.DATA_TYPE_MEDIA),
                        new IOException("caption connection failed"), 1),
                new DefaultLoadErrorHandlingPolicy());

        assertFalse(handled);
        verify(manifest, never()).maybeUseNextCdn(anyString());
    }

    @Test
    public void adaptiveSelectionCanProbeBothTracksBeforeFirstSabrResponse() {
        Format hd = createVideoFormat();
        Format sd = hd.buildUpon().setId("134").setWidth(640).setHeight(360)
                .setAverageBitrate(400_000).setPeakBitrate(400_000).build();
        AdaptationSet video = new AdaptationSet(0, C.TRACK_TYPE_VIDEO, Arrays.asList(
                Representation.newInstance(hd, SABR_URL, new SingleSegmentBase()),
                Representation.newInstance(sd, SABR_URL, new SingleSegmentBase())));
        BandwidthMeter meter = mock(BandwidthMeter.class);
        when(meter.getBitrateEstimate()).thenReturn(2_000_000L);
        AdaptiveTrackSelection tracks = new AdaptiveTrackSelection(
                new TrackGroup(hd, sd), new int[]{0, 1}, meter);
        DefaultSabrChunkSource source = new DefaultSabrChunkSource(
                new LoaderErrorThrower.Placeholder(), createManifest(DURATION_MS, null, video),
                0, new int[]{0}, tracks, C.TRACK_TYPE_VIDEO, new ByteArrayDataSource(CAPTIONS),
                0, 1, false, Collections.emptyList(), null);
        ChunkHolder out = new ChunkHolder();
        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(),
                0, Collections.emptyList(), out);
        assertTrue(out.chunk instanceof ContainerMediaChunk);
        assertEquals(DataSpec.HTTP_METHOD_POST, out.chunk.dataSpec.httpMethod);
        assertTrue(out.chunk.dataSpec.httpBody.length > 0);
    }

    @Test
    public void videoStillUsesSabrContainerPost() {
        assertSabrRequest(createVideoFormat(), C.TRACK_TYPE_VIDEO);
    }

    @Test
    public void audioStillUsesSabrContainerPost() {
        Format audio = new Format.Builder().setId("140").setContainerMimeType(MimeTypes.AUDIO_MP4).setSampleMimeType(MimeTypes.AUDIO_AAC).setAverageBitrate(128_000).setPeakBitrate(128_000).setChannelCount(2).setSampleRate(44_100).setLanguage("en").build();
        assertSabrRequest(audio, C.TRACK_TYPE_AUDIO);
    }

    @Test
    public void videoInitializationStillUsesSabrPost() {
        Representation representation = Representation.newInstance(
                createVideoFormat(), SABR_URL,
                new SingleSegmentBase(new RangedUri(null, 0, 100), 1, 0, 0, 0));
        SabrManifest manifest = createManifest(
                DURATION_MS, null,
                new AdaptationSet(0, C.TRACK_TYPE_VIDEO, Collections.singletonList(representation)));
        ChunkHolder out = new ChunkHolder();

        createSource(manifest).getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), 0, Collections.emptyList(), out);

        assertTrue(out.chunk instanceof InitializationChunk);
        assertEquals(DataSpec.HTTP_METHOD_POST, out.chunk.dataSpec.httpMethod);
        assertEquals(SABR_URL + "&rn=0", out.chunk.dataSpec.uri.toString());
    }

    private static void assertSabrRequest(Format format, int trackType) {
        SabrManifest manifest = createManifest(
                DURATION_MS, "VISITOR_INFO1_LIVE=test", createAdaptationSet(format, trackType));
        ChunkHolder out = new ChunkHolder();

        createSource(manifest).getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), 0, Collections.emptyList(), out);

        assertTrue(out.chunk instanceof ContainerMediaChunk);
        assertEquals(DataSpec.HTTP_METHOD_POST, out.chunk.dataSpec.httpMethod);
        assertEquals(SABR_URL + "&rn=0", out.chunk.dataSpec.uri.toString());
        assertEquals("application/x-protobuf", out.chunk.dataSpec.httpRequestHeaders.get("Content-Type"));
        assertFalse(out.chunk.dataSpec.httpRequestHeaders.containsKey("Cookie"));
        assertTrue(out.chunk.dataSpec.httpBody.length > 0);
    }

    private static void assertRawTextRequest(String containerMimeType) {
        SabrManifest manifest = createManifest(createTextFormat(containerMimeType), DURATION_MS);
        DefaultSabrChunkSource source = createSource(manifest);
        ChunkHolder out = new ChunkHolder();

        source.getNextChunk(new LoadingInfo.Builder().setPlaybackPositionUs(0).build(), 0, Collections.emptyList(), out);

        assertTrue(out.chunk instanceof SingleSampleMediaChunk);
        assertEquals(CAPTION_URL, out.chunk.dataSpec.uri.toString());
        assertEquals(DataSpec.HTTP_METHOD_GET, out.chunk.dataSpec.httpMethod);
        assertNull(out.chunk.dataSpec.httpBody);
        assertTrue(out.chunk.dataSpec.httpRequestHeaders.isEmpty());
        assertEquals(-1, manifest.getSabrRequestNumber());
    }

    private static Format createTextFormat(String containerMimeType) {
        return new Format.Builder().setId("en").setContainerMimeType(containerMimeType)
                .setSampleMimeType(containerMimeType == null ? MimeTypes.TEXT_VTT : containerMimeType)
                .setRoleFlags(C.ROLE_FLAG_SUBTITLE).setLanguage("en").build();
    }

    private static SabrManifest createManifest(Format format, long durationMs) {
        return createManifest(durationMs, null, createAdaptationSet(format, C.TRACK_TYPE_TEXT));
    }

    private static Format createVideoFormat() {
        return new Format.Builder().setId("137").setContainerMimeType(MimeTypes.VIDEO_MP4).setSampleMimeType(MimeTypes.VIDEO_H264).setAverageBitrate(1_000_000).setPeakBitrate(1_000_000).setWidth(1920).setHeight(1080).setFrameRate(30).build();
    }

    private static AdaptationSet createAdaptationSet(Format format, int trackType) {
        Representation representation =
                Representation.newInstance(format,
                        trackType == C.TRACK_TYPE_TEXT ? CAPTION_URL : SABR_URL,
                        new SingleSegmentBase());
        return new AdaptationSet(trackType, trackType, Collections.singletonList(representation));
    }

    private static SabrManifest createManifest(
            long durationMs, String visitorCookie, AdaptationSet... adaptationSets) {
        Period period = new Period("test", 0, Arrays.asList(adaptationSets));
        return new SabrManifest(
                C.TIME_UNSET, durationMs, 1_500, false,
                C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET,
                Collections.singletonList(period), SABR_URL, "", null, "test",
                ClientInfo.getDefaultInstance(), visitorCookie);
    }

    private static DefaultSabrChunkSource createSource(SabrManifest manifest) {
        return createSource(manifest, 0);
    }

    private static DefaultSabrChunkSource createSource(SabrManifest manifest, int adaptationSetIndex) {
        AdaptationSet adaptationSet = manifest.getPeriod(0).adaptationSets.get(adaptationSetIndex);
        Format format = adaptationSet.representations.get(0).format;
        return new DefaultSabrChunkSource(
                new LoaderErrorThrower.Placeholder(), manifest, 0, new int[] {adaptationSetIndex},
                new FixedTrackSelection(new TrackGroup(format), 0), adaptationSet.type,
                new ByteArrayDataSource(CAPTIONS), 0, 1, false, Collections.emptyList(), null);
    }
}
