/* Mello · GPL-3.0. */
package com.convx.music.playback;

import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.offline.DownloadRequest;
import androidx.media3.exoplayer.offline.Downloader;
import androidx.media3.exoplayer.offline.DownloaderFactory;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;

/**
 * Media3 cancels but does not join its Task threads. An old task may not touch an index
 * after retirement, and interrupted resolution must not turn a resumable item into FAILED.
 */
@UnstableApi
final class OwnedDownloaderFactory implements DownloaderFactory {
    private final DownloaderFactory delegate;
    private final MusicDownloadLease lease;

    OwnedDownloaderFactory(DownloaderFactory delegate, MusicDownloadLease lease) {
        this.delegate = delegate;
        this.lease = lease;
    }

    @Override public Downloader createDownloader(DownloadRequest request) {
        // Do not throw during creation on Media3's internal handler: it owns manager release.
        return watch(delegate.createDownloader(request), lease);
    }

    static Downloader watch(Downloader inner, MusicDownloadLease lease) {
        return new Downloader() {
            private final CountDownLatch cancelled = new CountDownLatch(1);

            private void awaitCancellation() throws InterruptedException {
                // DownloadManager.release() detaches the task and calls cancel() before its
                // caller awaits lease drain. Do not report unauthorised work as a failure.
                cancelled.await();
                throw new InterruptedException("Music owner retired");
            }

            @Override public void download(ProgressListener listener) throws IOException, InterruptedException {
                if (!lease.enter()) {
                    awaitCancellation();
                    return;
                }
                try {
                    if (!lease.isCurrent()) awaitCancellation();
                    inner.download(listener == null ? null : (length, bytes, percent) -> {
                        if (lease.isCurrent()) listener.onProgress(length, bytes, percent);
                    });
                } catch (IOException | RuntimeException failure) {
                    if (!lease.isCurrent()) awaitCancellation();
                    throw failure;
                } finally {
                    lease.leave();
                }
            }

            @Override public void cancel() {
                cancelled.countDown();
                inner.cancel();
            }

            @Override public void remove() {
                if (!lease.enter()) {
                    try {
                        cancelled.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return;
                }
                try {
                    inner.remove();
                } finally {
                    lease.leave();
                }
            }
        };
    }
}
