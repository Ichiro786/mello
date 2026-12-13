/*
 * Mello · Tubio/Convx integration, GPL-3.0.
 */
package com.convx.music.di

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.convx.music.constants.MaxSongCacheSizeKey
import com.convx.music.playback.DownloadUtil
import com.convx.music.playback.MusicDownloadLease
import com.convx.music.utils.dataStore
import com.convx.music.utils.get
import java.io.Closeable
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.core.qualifier.named

/**
 * Resolved only in a per-owner Koin graph, never by querying the newest account from a
 * callback. The unchanged standalone graph has no MusicStoreScope.
 */
@UnstableApi
internal fun Module.registerMusicCaches() {
    single {
        val context = androidContext()
        val scope = getOrNull<MusicStoreScope>()
        if (scope == null) {
            check(!MusicStores.embedded(context)) { "Missing embedded media owner" }
        } else {
            scope.requireCurrent()
            check(scope.context === context && MusicStores.scopeFromBoundContext(context) === scope)
        }
        MusicCacheResources(context, scope)
    }
    single<DatabaseProvider> { get<MusicCacheResources>().provider() }
    single<SimpleCache>(named("playerCache")) { get<MusicCacheResources>().playerCache() }
    single<SimpleCache>(named("downloadCache")) { get<MusicCacheResources>().downloadCache() }
    single {
        // Resolve dependencies OUTSIDE the resource lock. Koin can lock each factory individually.
        val resource = get<MusicCacheResources>()
        val context = androidContext()
        val database = get<com.convx.music.db.MusicDatabase>()
        val provider = get<DatabaseProvider>()
        val download = get<SimpleCache>(named("downloadCache"))
        val player = get<SimpleCache>(named("playerCache"))
        val lyrics = get<com.convx.music.lyrics.LyricsHelper>()
        resource.attach {
            DownloadUtil(context, database, provider, download, player, lyrics, resource)
        }
    }
}

/** StandaloneDatabaseProvider uses the process application database by name. Never share it. */
@UnstableApi
internal class MusicMediaIndex(context: Context, file: File) : DatabaseProvider, Closeable {
    private val db = object : SQLiteOpenHelper(context, file.absolutePath, null, 1) {
        override fun onCreate(db: SQLiteDatabase) = Unit // Media3 creates and versions its own tables.
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
            error("Unrecognized media database version")
    }
    private var closed = false

    @Synchronized override fun getReadableDatabase(): SQLiteDatabase {
        check(!closed)
        return db.readableDatabase
    }

    @Synchronized override fun getWritableDatabase(): SQLiteDatabase {
        check(!closed)
        return db.writableDatabase
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        db.close()
    }
}

@UnstableApi
internal class MusicCacheResources(private val context: Context, val owner: MusicStoreScope?) {
    companion object {
        /** Only a captured service or owner Context may resolve sidecar storage. */
        fun bound(context: Context): MusicCacheResources? {
            if (!MusicStores.embedded(context)) return null
            val scope = MusicStores.scopeFromBoundContext(context)
                ?: throw kotlinx.coroutines.CancellationException("Retired media context")
            return scope.resolve<MusicCacheResources>().also { check(it.owner === scope) }
        }
    }

    val lease = owner?.let { MusicDownloadLease(it::isCurrent) }
    private val directory = owner?.let {
        MusicDownloadLease.directory(context.noBackupFilesDir, it.namespace)
    }
    private var retired = false
    private var media: DatabaseProvider? = null
    private var player: SimpleCache? = null
    private var downloads: SimpleCache? = null
    private var control: DownloadUtil? = null

    init {
        owner?.onRetire { retire() }
    }

    fun path(name: String): File {
        val root = checkNotNull(directory) { "Standalone media has no private partition" }
        return MusicDownloadLease.checkedFile(root, name)
    }

    private fun available() {
        check(!retired)
        owner?.requireCurrent()
    }

    @Synchronized fun provider(): DatabaseProvider {
        available()
        return media ?: (if (owner != null) MusicMediaIndex(context, path("index.db"))
            else StandaloneDatabaseProvider(context)).also { media = it }
    }

    @Synchronized fun playerCache(): SimpleCache {
        available()
        return player ?: run {
            val mb = context.dataStore[MaxSongCacheSizeKey] ?: 1024
            SimpleCache(
                if (owner != null) path("playback") else context.filesDir.resolve("exoplayer"),
                if (mb == -1) NoOpCacheEvictor() else LeastRecentlyUsedCacheEvictor(mb * 1024 * 1024L),
                provider(),
            ).also { player = it }
        }
    }

    @Synchronized fun downloadCache(): SimpleCache {
        available()
        return downloads ?: SimpleCache(
            if (owner != null) path("downloads") else context.filesDir.resolve("download"),
            NoOpCacheEvictor(),
            provider(),
        ).also { downloads = it }
    }

    @Synchronized fun attach(create: () -> DownloadUtil): DownloadUtil {
        available()
        if (owner != null) check(Looper.myLooper() == Looper.getMainLooper()) {
            "The embedded Music download manager must be created on the application looper"
        }
        check(control == null)
        return create().also {
            control = it
            it.attachOwner()
        }
    }

    /** Called on IO once activity and player release has finished. A failure keeps admission closed. */
    private suspend fun retire() {
        val previous = synchronized(this) {
            check(!retired)
            retired = true
            lease?.retire()
            control.also { control = null }
        }
        previous?.retireDownloads()
        lease?.closeReaders()
        lease?.awaitDrained()
        previous?.clearDownloads()
        // Both caches use the same SQLite helper. Neither may outlive it.
        try {
            player?.release()
        } finally {
            try {
                downloads?.release()
            } finally {
                (media as? MusicMediaIndex)?.close()
            }
        }
    }
}
