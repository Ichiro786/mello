/* Mello · GPL-3.0. Disposable Media3 fixtures only, no accounts, sign-in or network. */
package com.convx.music.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.convx.music.di.MusicMediaIndex
import java.io.File
import java.nio.file.Files
import java.util.UUID
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class OwnedMusicCachesAndroidTest {
    @Test fun sameIdDifferentBytesAndPendingIndexSurviveOwnerSwitch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "music-test-").toFile()
        val a = "p_" + UUID.randomUUID()
        val b = "p_" + UUID.randomUUID()
        val guest = "g_" + UUID.randomUUID()
        val id = "fixture-song"
        fun session(namespace: String, write: ByteArray?, expected: ByteArray?) {
            val base = MusicDownloadLease.directory(root, namespace)
            val helper = MusicMediaIndex(context, MusicDownloadLease.checkedFile(base, "index.db"))
            val directory = MusicDownloadLease.checkedFile(base, "downloads")
            val downloads = SimpleCache(directory, NoOpCacheEvictor(), helper)
            try {
                val index = DefaultDownloadIndex(helper)
                if (expected == null) {
                    check(index.getDownload(id) == null && downloads.getCachedSpans(id).isEmpty())
                } else {
                    val queued = checkNotNull(index.getDownload(id))
                    check(queued.state == Download.STATE_QUEUED)
                    check(queued.request.data.contentEquals(expected))
                    check(checkNotNull(downloads.getCachedSpans(id).first().file).readBytes().contentEquals(expected))
                }
                if (write != null) {
                    val request = DownloadRequest.Builder(id, Uri.parse("fixture://download/test"))
                        .setData(write).setCustomCacheKey(id).build()
                    index.putDownload(Download(request, Download.STATE_DOWNLOADING, 1L, 1L, 64L,
                        Download.STOP_REASON_NONE, Download.FAILURE_REASON_NONE))
                    val hole = downloads.startReadWrite(id, 0L, write.size.toLong())
                    try {
                        val file = downloads.startFile(id, 0L, write.size.toLong())
                        file.writeBytes(write)
                        downloads.commitFile(file, file.length())
                    } finally {
                        downloads.releaseHoleSpan(hole)
                    }
                    // Same persistence step Media3 performs during DownloadManager.release().
                    index.setDownloadingStatesToQueued()
                }
                check(File(base, "index.db").isFile)
            } finally {
                downloads.release()
                helper.close()
            }
            check(!SimpleCache.isCacheFolderLocked(directory))
            check(runCatching { helper.getReadableDatabase() }.isFailure)
        }
        try {
            val first = byteArrayOf(1, 2, 3, 4)
            val second = byteArrayOf(8, 8, 8, 8)
            session(a, first, null)
            session(b, second, null)
            session(guest, null, null)
            session(a, null, first)
            session(b, null, second)
        } finally {
            root.deleteRecursively()
        }
    }
}
