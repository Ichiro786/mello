package com.convx.music.di

import com.convx.music.db.DatabaseDao
import com.convx.music.db.InternalDatabase
import com.convx.music.db.MusicDatabase
import com.convx.music.eq.EqualizerService
import com.convx.music.eq.data.EQProfileRepository
import com.convx.music.history.HistoryLocalDataSource
import com.convx.music.history.DataStoreListenHistorySettingsRepository
import com.convx.music.history.ListenHistoryRepository
import com.convx.music.history.ListenHistorySettingsRepository
import com.convx.music.history.RoomHistoryLocalDataSource
import com.convx.music.library.LocalPlaylistSongDataSource
import com.convx.music.library.MusicLibraryRemoteDataSource
import com.convx.music.library.MusicPlaylistRemoteDataSource
import com.music.innertube.InnertubeRepository
import com.music.innertube.YouTube
import com.music.innertube.library.InnertubeMusicLibraryDataSource
import com.music.innertube.library.InnertubeMusicPlaylistDataSource
import com.convx.music.library.DataStorePlaylistDisplayPreferencesRepository
import com.convx.music.library.DataStorePendingPlaylistDeletionRepository
import com.convx.music.library.PendingPlaylistDeletionRepository
import com.convx.music.library.PlaylistDisplayPreferencesRepository
import com.convx.music.library.PlaylistRepository
import com.convx.music.library.RoomPlaylistRepository
import com.convx.music.jam.JamManager
import com.convx.music.listentogether.ListenTogetherClient
import com.convx.music.listentogether.ListenTogetherManager
import com.convx.music.listentogether.ListenTogetherPlayerConnectionBridge
import com.convx.music.lyrics.LyricsHelper
import com.convx.music.lyrics.LyricsProviderRepository
import com.convx.music.playback.MediaLibrarySessionCallback
import com.convx.music.playback.PlaybackServiceConnector
import com.convx.music.utils.NetworkConnectivityObserver
import com.convx.music.utils.SyncUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val androidAppDependenciesModule = musicDependencies(null)

internal fun ownedMusicDependencies(owner: MusicStoreScope) = musicDependencies(owner)

private fun musicDependencies(owner: MusicStoreScope?) = module {
    if (owner != null) single<MusicStoreScope> { owner }
    single<CoroutineScope> { owner?.scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single<MusicDatabase> {
        if (owner == null) InternalDatabase.newInstance(androidContext()) else owner.database
    }
    single<InternalDatabase> { get<MusicDatabase>().delegate }
    single<DatabaseDao> { get<MusicDatabase>() }
    single<InnertubeRepository> {
        if (owner == null) YouTube else com.convx.music.TubioMusicRuntime.embeddedNetwork(owner)
    }
    single<MusicLibraryRemoteDataSource> { InnertubeMusicLibraryDataSource(get()) }
    single<MusicPlaylistRemoteDataSource> { InnertubeMusicPlaylistDataSource(get()) }
    registerMusicCaches()
    single { NetworkConnectivityObserver(androidContext()) }
    single { RoomHistoryLocalDataSource(get()) }
    single<HistoryLocalDataSource> { get<RoomHistoryLocalDataSource>() }
    single<ListenHistoryRepository> { get<RoomHistoryLocalDataSource>() }
    single<ListenHistorySettingsRepository> {
        DataStoreListenHistorySettingsRepository(androidContext())
    }
    single<RoomPlaylistRepository> { RoomPlaylistRepository(get()) }
    single<PlaylistRepository> { get<RoomPlaylistRepository>() }
    single<LocalPlaylistSongDataSource> { get<RoomPlaylistRepository>() }
    single<PlaylistDisplayPreferencesRepository> {
        DataStorePlaylistDisplayPreferencesRepository(androidContext())
    }
    single<PendingPlaylistDeletionRepository> {
        DataStorePendingPlaylistDeletionRepository(androidContext())
    }
    single { ListenTogetherPlayerConnectionBridge() }
    single { ListenTogetherClient(androidContext()) }
    single { ListenTogetherManager(get(), androidContext(), get()) }
    single { JamManager(androidContext(), get(), ValueProvider { owner?.requireCurrent(); getKoin().get() }) }
    single { LyricsProviderRepository(androidContext()) }
    single { LyricsHelper(androidContext(), get(), get()) }
    single {
        SyncUtils(androidContext(), get(), get(), get()).also { sync ->
            owner?.onRetire { sync.retireEmbedded() }
        }
    }
    single {
        EqualizerService().also { equalizer ->
            owner?.onRetire {
                kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                    equalizer.forgetOwnerTuning()
                }
            }
        }
    }
    single { EQProfileRepository(androidContext()) }
    factory { MediaLibrarySessionCallback(androidContext(), get(), get()) }
    factory { PlaybackServiceConnector(ValueProvider { owner?.requireCurrent(); getKoin().get() }, get()) }
}
