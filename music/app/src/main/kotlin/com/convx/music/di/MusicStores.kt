/*
 * Mello · Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.di

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.convx.music.MusicAccountSession
import com.convx.music.R
import com.convx.music.TubioMusicRuntime
import com.convx.music.db.InternalDatabase
import com.convx.music.db.MusicDatabase
import com.convx.music.library.freshLibraryCoreModule
import com.convx.music.playback.PlaybackSnapshotOwner
import com.convx.music.ui.tv.TubioBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.core.context.GlobalContext
import org.koin.core.qualifier.Qualifier
import org.koin.dsl.koinApplication
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Bound once per Android component; a stale one must never capture its successor. */
interface MusicStoreClient {
    val musicStoreScope: MusicStoreScope?
}

private class ProfileContext(
    base: Context,
    override val musicStoreScope: MusicStoreScope,
) : ContextWrapper(base), MusicStoreClient {
    // Libraries that correctly retain applicationContext must retain the lease as well.
    override fun getApplicationContext(): Context = this
}

object MusicStores {
    private val registry = MusicStoreRegistry<MusicStoreScope> { work ->
        Handler(Looper.getMainLooper()).post(work)
    }

    @JvmStatic fun revokeEmbedded(): Boolean = registry.revokeEmbedded()
    @JvmStatic fun refresh() = registry.refresh()

    fun embedded(context: Context): Boolean {
        val app = context.applicationContext
        return (context as? MusicStoreClient)?.musicStoreScope != null || app is ProfileContext ||
            app is PlaybackSnapshotOwner.Source || TubioBridge.isEmbedded ||
            context.packageName == context.getString(R.string.tubio_music_package_id)
    }

    /** Pure lookup only. Never binds an unmarked Application to whatever is currently selected. */
    fun scopeFromBoundContext(context: Context): MusicStoreScope? {
        var item: Context? = context
        repeat(16) {
            val candidate = item ?: return null
            if (candidate is MusicStoreClient) return candidate.musicStoreScope?.takeIf { it.isCurrent() }
            item = (candidate as? ContextWrapper)?.baseContext
        }
        return null
    }

    /** Only the two fresh Android component entry points supply an admitted lifetime. */
    internal fun capture(context: Context, admitted: PlaybackSnapshotOwner): MusicStoreScope? {
        if (context !is MusicStoreClient || context.musicStoreScope != null ||
            admitted.isStandalone || Looper.myLooper() != Looper.getMainLooper()
        ) return null
        val app = context.applicationContext
        val source = app as? PlaybackSnapshotOwner.Source ?: return null
        if (!admitted.sameAuthority(PlaybackSnapshotOwner.bind(source, true))) return null
        return registry.capture(admitted) { lease -> MusicStoreScope(app, lease) }
    }
}

internal inline fun <reified T : Any> Context.musicInject(qualifier: Qualifier? = null): Lazy<T> =
    lazy {
        if (!MusicStores.embedded(this)) {
            GlobalContext.get().get<T>(qualifier)
        } else {
            val owner = MusicStores.scopeFromBoundContext(this)
                ?: throw CancellationException("No active Music binding")
            owner.resolve<T>(qualifier)
        }
    }

/**
 * Embedded graph only. No current-owner redirect from any property. One cold activation per
 * lease; no graph shares a Room handle, preference factory, or Koin single with its successor.
 */
class MusicStoreScope internal constructor(
    app: Context,
    internal val lease: MusicStoreLease,
) : MusicStoreRegistry.Resources {
    val namespace: String get() = lease.namespace
    val generation: String get() = lease.generation
    val context: Context = ProfileContext(app, this)
    private val lock = Any()
    private val retiring = AtomicBoolean()
    private val graphJob = SupervisorJob()
    private val preferenceJob = SupervisorJob()
    val scope = CoroutineScope(Dispatchers.Default + graphJob)
    private val preferenceScope = CoroutineScope(Dispatchers.IO + preferenceJob)
    private var sealed = false
    private var graph: KoinApplication? = null
    private var room: MusicDatabase? = null
    private var settings: OwnerPreferences? = null
    private var session: MusicAccountSession? = null
    private val cleanups = mutableListOf<suspend () -> Unit>()
    internal val queries = Executors.newFixedThreadPool(4)
    internal val transactions = Executors.newSingleThreadExecutor()

    fun isCurrent(): Boolean = !retiring.get() && lease.isCurrent()
    fun requireCurrent() {
        if (!isCurrent()) throw CancellationException("Music scope retired")
    }

    /** Synchronization covers constructing dependencies and registering their finalizers, not handoff. */
    internal fun <T> admitted(block: () -> T): T = synchronized(lock) {
        requireCurrent()
        val value = block()
        requireCurrent()
        value
    }

    internal val koin: Koin get() = admitted { checkNotNull(graph).koin }
    internal inline fun <reified T : Any> resolve(qualifier: Qualifier? = null): T =
        admitted { koin.get<T>(qualifier) }

    internal val musicSession: MusicAccountSession
        get() = admitted { session ?: MusicAccountSession(this).also { session = it } }

    internal val database: MusicDatabase
        get() = admitted { room ?: InternalDatabase.openOwned(this).also { room = it } }

    val preferences: DataStore<Preferences>
        get() = admitted {
            settings ?: OwnerPreferences(lease, context.noBackupFilesDir, preferenceScope).also { settings = it }
        }

    fun onRetire(close: suspend () -> Unit) {
        synchronized(lock) {
            check(!sealed) { "Music cleanups have been sealed" }
            cleanups += close
        }
    }

    internal fun openGraph() {
        admitted {
            check(graph == null)
            // The standalone process uses its original GlobalContext. Never start/stop it here.
            val application = koinApplication(createEagerInstances = false)
            graph = application
            application.androidContext(context)
            application.modules(ownedMusicDependencies(this), freshLibraryCoreModule())
        }
    }

    override fun start() {
        openGraph()
        requireCurrent()
        TubioMusicRuntime.startEmbedded(this)
    }

    override fun retire(completion: MusicStoreRegistry.Completion) {
        if (!retiring.compareAndSet(false, true)) return
        // Separate from graphJob: this work must outlive cancellation of all users of the graph.
        CoroutineScope(Dispatchers.IO).launch {
            var ok = true
            suspend fun finish(block: suspend () -> Unit) {
                try { block() } catch (_: Exception) { ok = false }
            }
            graphJob.cancel()
            preferenceJob.cancel()
            finish { graphJob.join() }
            finish { preferenceJob.join() }
            val hooks = synchronized(lock) {
                // Include finalizers registered by a previously admitted constructor during revocation.
                sealed = true
                cleanups.reversed().also { cleanups.clear() }
            }
            for (hook in hooks) finish(hook)
            finish { graph?.close() }
            finish { room?.close() }
            for (executor in listOf(transactions, queries)) {
                finish {
                    executor.shutdown()
                    // A slow database task cannot authorize another profile by timing out.
                    while (!executor.awaitTermination(1L, TimeUnit.MINUTES)) Unit
                }
            }
            synchronized(lock) {
                graph = null
                room = null
                settings = null
                session = null
            }
            completion.complete(ok)
        }
    }
}
