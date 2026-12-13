/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music

import android.app.ActivityManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.StrictMode
import android.widget.Toast
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.convx.music.constants.AppLanguageKey
import com.convx.music.constants.ContentCountryKey
import com.convx.music.constants.ContentLanguageKey
import com.convx.music.constants.CountryCodeToName
import com.convx.music.constants.DataSaverEnabledKey
import com.convx.music.constants.DataSyncIdKey
import com.convx.music.constants.InnerTubeCookieKey
import com.convx.music.constants.IpVersionKey
import com.convx.music.constants.LanguageCodeToName
import com.convx.music.constants.LastFMSessionKey
import com.convx.music.constants.MaxImageCacheSizeKey
import com.convx.music.constants.ProxyEnabledKey
import com.convx.music.constants.ProxyPasswordKey
import com.convx.music.constants.ProxyTypeKey
import com.convx.music.constants.ProxyUrlKey
import com.convx.music.constants.ProxyUsernameKey
import com.convx.music.constants.SYSTEM_DEFAULT
import com.convx.music.constants.UseLoginForBrowse
import com.convx.music.constants.VisitorDataKey
import com.convx.music.di.MusicStoreScope
import com.convx.music.di.MusicStores
import com.convx.music.di.ValueProvider
import com.convx.music.di.appModules
import com.convx.music.extensions.toEnum
import com.convx.music.extensions.toInetSocketAddress
import com.convx.music.playback.MusicService
import com.convx.music.ui.tv.TubioBridge
import com.convx.music.utils.ArtworkQualityInterceptor
import com.convx.music.utils.DebugLogs
import com.convx.music.utils.cipher.CipherDeobfuscator
import com.convx.music.utils.dataStore
import com.convx.music.utils.get
import com.convx.music.utils.migrateSharedPreferencesToMMKV
import com.convx.music.utils.reportException
import com.convx.music.utils.warmPreferenceMirror
import com.music.innertube.InnertubeProxySettings
import com.music.innertube.ProxyType
import com.music.innertube.InnerTube
import com.music.innertube.InnertubeRepository
import com.music.innertube.YouTube
import com.music.innertube.models.IpVersion
import com.music.innertube.models.YouTubeLocale
import com.music.lastfm.LastFM
import com.tencent.mmkv.MMKV
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import timber.log.Timber
import java.net.Authenticator
import java.net.PasswordAuthentication
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared Convx / Tubio Music runtime initializer.
 * Works both inside unified Tubio (called from [MainApplication]) and standalone [App].
 */
object TubioMusicRuntime {
    private const val AUTH_CACHE_ID = "auth_seed"

    private val initialized = AtomicBoolean(false)
    private val deferredInitializationStarted = AtomicBoolean(false)

    @Volatile
    private var applicationScope: CoroutineScope? = null

    @Volatile
    private var cachedCoilCacheSize: Int? = null

    private fun authCache(): MMKV = MMKV.mmkvWithID(AUTH_CACHE_ID)

    @Volatile private var tvRuntime = false
    internal val isEmbeddedRuntime: Boolean get() = tvRuntime

    internal fun startEmbedded(scope: MusicStoreScope) {
        check(tvRuntime) { "Embedded Music is not initialized" }
        scope.requireCurrent()
        scope.musicSession.start()
    }

    internal fun embeddedNetwork(scope: MusicStoreScope): InnertubeRepository =
        scope.musicSession.network()

    internal fun embeddedImages(scope: MusicStoreScope): ImageLoader =
        scope.musicSession.imagesOrNull() ?: throw kotlinx.coroutines.CancellationException("Music owner retired")

    @JvmStatic
    @JvmOverloads
    fun init(application: Application, configureStrictMode: Boolean = false) {
        if (!initialized.compareAndSet(false, true)) return
        if (MusicStores.embedded(application)) {
            // One-way quarantine before any singleton graph, preferences, or auth seed.
            // Hosted Music uses only the TV QR provider plus a new public catalog per lease.
            InnerTube.restrictToTvProfile()
            LastFM.restrictToTvProfile()
            MMKV.initialize(application) // library bootstrap only; no migrations or account stores
            CipherDeobfuscator.initialize(application)
            tvRuntime = true
            return
        }

        if (GlobalContext.getOrNull() == null) {
            startKoin {
                androidContext(application)
                modules(appModules)
            }
        }
        val appKoin = GlobalContext.get()
        val scope: CoroutineScope = appKoin.get()
        applicationScope = scope


        val processName = if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            (application.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
                .runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        }
        if (processName == "${application.packageName}:crash") return

        if (!TubioBridge.isEmbedded) {
            com.convx.music.core.UpdateNotificationHelper.cancelUpdateNotification(application)
        }

        if (configureStrictMode && BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .detectCustomSlowCalls()
                    .penaltyLog()
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectActivityLeaks()
                    .penaltyLog()
                    .build()
            )
        }

        MMKV.initialize(application)
        com.convx.music.ui.theme.colorengine.ColorEngine.init(application)
        com.convx.music.ui.theme.colorengine.ColorEngine.setDebugEnabled(BuildConfig.DEBUG)
        migrateSharedPreferencesToMMKV(application, "widget_config")
        migrateSharedPreferencesToMMKV(application, "nanosonic_eq_profiles")
        migrateSharedPreferencesToMMKV(application, "vivi_eq_prefs")
        migrateSharedPreferencesToMMKV(application, "settings")

        YouTube.cookie = authSeed(application, InnerTubeCookieKey)
        YouTube.visitorData = authSeed(application, VisitorDataKey)
        YouTube.dataSyncId = authSeed(application, DataSyncIdKey)

        scope.launch(Dispatchers.IO) { application.dataStore.warmPreferenceMirror() }
        scope.launch(Dispatchers.IO) { com.convx.music.ai.AiDefaults.keepLegacyProvider(application) }

        if (application !is SingletonImageLoader.Factory) {
            SingletonImageLoader.setSafe { context -> newImageLoader(application, context) }
        }

        CipherDeobfuscator.initialize(application)

        if (BuildConfig.DEBUG && Timber.forest().isEmpty()) {
            Timber.plant(Timber.DebugTree())
            Timber.plant(DebugLogs.tree(application))
        }

        scope.launch(Dispatchers.IO) {
            cachedCoilCacheSize = application.dataStore.data.map { it[MaxImageCacheSizeKey] ?: 512 }.first()
        }

        scope.launch(Dispatchers.IO) {
            initializeSettings(application)
            observeSettingsChanges(application, scope)
        }
    }

    @JvmStatic
    fun initializeAfterFirstDraw(application: Application) {
        if (!com.convx.music.playback.smart.MusicMl.available) return
        if (tvRuntime || MusicStores.embedded(application)) return
        if (!deferredInitializationStarted.compareAndSet(false, true)) return
        val scope = applicationScope ?: run {
            init(application)
            applicationScope
        } ?: return
        scope.launch(Dispatchers.IO) {
            com.convx.music.playback.smart.MusicMl.afterFirstDraw(application)
        }
    }

    @JvmStatic
    fun newImageLoader(application: Application, context: PlatformContext): ImageLoader {
        check(!tvRuntime && !MusicStores.embedded(application)) { "Use the Music owner image loader" }
        val cacheSize = cachedCoilCacheSize ?: 512
        return ImageLoader.Builder(application).apply {
            crossfade(false)
            allowHardware(true)
            bitmapConfig(Bitmap.Config.HARDWARE)
            components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(SvgDecoder.Factory())
                add(ArtworkQualityInterceptor())
            }
            memoryCache {
                val activityManager = application.getSystemService(ActivityManager::class.java)
                val percent = if (activityManager?.isLowRamDevice == true) 0.15 else 0.25
                MemoryCache.Builder()
                    .maxSizePercent(context, percent)
                    .build()
            }
            if (cacheSize == 0) {
                diskCachePolicy(CachePolicy.DISABLED)
            } else {
                diskCache {
                    DiskCache.Builder()
                        .directory(application.filesDir.resolve("coil"))
                        .maxSizeBytes(cacheSize * 1024 * 1024L)
                        .build()
                }
            }
        }.build()
    }

    @JvmStatic
    @Suppress("DEPRECATION")
    fun onTrimMemory(application: Application, level: Int) {
        if (tvRuntime || MusicStores.embedded(application)) return
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching { SingletonImageLoader.get(application).memoryCache?.clear() }
        }
    }

    @JvmStatic
    fun pausePlayback() {
        MusicService.pauseIfRunning()
    }

    @JvmStatic
    fun isPlaying(): Boolean = MusicService.isPlayingNow()

    @JvmStatic
    fun remoteCommand(command: Int, argument: Long) = MusicService.remoteCommand(command, argument)

    @JvmStatic
    fun remoteState(callback: (String?, Long, Long, Boolean) -> Unit) = MusicService.remoteState(callback)

    suspend fun forgetAccount(context: Context) {
        // TV sign-out is managed by the host. In particular do not clear that host's
        // WebView cookie jar, a different profile, or any legacy sign-in records.
        check(!tvRuntime && !MusicStores.embedded(context)) { "Use the TV profile picker" }
        Timber.d("forgetAccount: Starting logout process")

        context.dataStore.edit { settings ->
            settings.remove(InnerTubeCookieKey)
            settings.remove(VisitorDataKey)
            settings.remove(DataSyncIdKey)
            settings.remove(AccountNameKeyForLogout)
            settings.remove(AccountEmailKeyForLogout)
            settings.remove(AccountChannelHandleKeyForLogout)
        }

        YouTube.cookie = null
        YouTube.visitorData = null
        YouTube.dataSyncId = null

        withContext(Dispatchers.Main) {
            android.webkit.CookieManager.getInstance().apply {
                removeAllCookies { removed ->
                    Timber.d("forgetAccount: CookieManager.removeAllCookies callback: removed=$removed")
                }
                flush()
            }
        }
        Timber.d("forgetAccount: Logout process complete")
    }

    private val AccountNameKeyForLogout get() = com.convx.music.constants.AccountNameKey
    private val AccountEmailKeyForLogout get() = com.convx.music.constants.AccountEmailKey
    private val AccountChannelHandleKeyForLogout get() = com.convx.music.constants.AccountChannelHandleKey

    private fun authSeed(context: Context, key: Preferences.Key<String>): String? {
        val cache = authCache()
        val raw = if (cache.containsKey(key.name)) {
            cache.decodeString(key.name, "").orEmpty()
        } else {
            context.dataStore.get(key, "").also { cache.encode(key.name, it) }
        }
        return raw.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun cacheAuthValue(key: Preferences.Key<String>, value: String?) {
        authCache().encode(key.name, value.orEmpty())
    }

    private suspend fun initializeSettings(application: Application) {
        val settings = application.dataStore.data.first()
        val locale = Locale.getDefault()
        val languageTag = locale.language

        YouTube.locale = YouTubeLocale(
            gl = settings[ContentCountryKey]?.takeIf { it != SYSTEM_DEFAULT }
                ?: locale.country.takeIf { it in CountryCodeToName }
                ?: "US",
            hl = settings[ContentLanguageKey]?.takeIf { it != SYSTEM_DEFAULT }
                ?: locale.language.takeIf { it in LanguageCodeToName }
                ?: languageTag.takeIf { it in LanguageCodeToName }
                ?: "en"
        )

        LastFM.initialize(
            apiKey = BuildConfig.LASTFM_API_KEY.takeIf { it.isNotEmpty() } ?: "",
            secret = BuildConfig.LASTFM_SECRET.takeIf { it.isNotEmpty() } ?: ""
        )

        if (settings[ProxyEnabledKey] == true) {
            val username = settings[ProxyUsernameKey].orEmpty()
            val password = settings[ProxyPasswordKey].orEmpty()
            val type = settings[ProxyTypeKey].toEnum(defaultValue = Proxy.Type.HTTP)

            if (username.isNotEmpty() || password.isNotEmpty()) {
                if (type == Proxy.Type.HTTP) {
                    YouTube.proxyAuth = Credentials.basic(username, password)
                } else {
                    Authenticator.setDefault(object : Authenticator() {
                        override fun getPasswordAuthentication(): PasswordAuthentication =
                            PasswordAuthentication(username, password.toCharArray())
                    })
                }
            }
            try {
                settings[ProxyUrlKey]?.takeIf { it.isNotBlank() }?.let {
                    val address = it.toInetSocketAddress()
                    YouTube.proxy = InnertubeProxySettings(
                        type = if (type == Proxy.Type.SOCKS) ProxyType.SOCKS else ProxyType.HTTP,
                        host = address.hostString,
                        port = address.port,
                    )
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(application, application.getString(R.string.failed_to_parse_proxy), Toast.LENGTH_SHORT).show()
                }
                reportException(e)
            }
        }

        YouTube.useLoginForBrowse = settings[UseLoginForBrowse] ?: true
        YouTube.ipVersion = settings[IpVersionKey]?.toEnum(defaultValue = IpVersion.IPV4) ?: IpVersion.IPV4

        if (!TubioBridge.isEmbedded) {
            val channel = NotificationChannel(
                "updates",
                application.getString(R.string.update_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = application.getString(R.string.update_channel_desc)
            }
            val nm = application.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun observeSettingsChanges(application: Application, scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            application.dataStore.data
                .map { it[VisitorDataKey] }
                .distinctUntilChanged()
                .collect { visitorData ->
                    YouTube.visitorData = visitorData?.takeIf { it.isNotBlank() && it != "null" }
                        ?: YouTube.visitorData().getOrNull()?.also { newVisitorData ->
                            application.dataStore.edit { settings ->
                                settings[VisitorDataKey] = newVisitorData
                            }
                        }
                    cacheAuthValue(VisitorDataKey, YouTube.visitorData)
                }
        }

        scope.launch(Dispatchers.IO) {
            application.dataStore.data
                .map { it[DataSyncIdKey] }
                .distinctUntilChanged()
                .collect { dataSyncId ->
                    YouTube.dataSyncId = dataSyncId
                    cacheAuthValue(DataSyncIdKey, dataSyncId)
                }
        }

        scope.launch(Dispatchers.IO) {
            application.dataStore.data
                .map { it[InnerTubeCookieKey] }
                .distinctUntilChanged()
                .collect { cookie ->
                    try {
                        YouTube.cookie = cookie?.takeIf { it.isNotBlank() && it != "null" }
                        cacheAuthValue(InnerTubeCookieKey, cookie)
                    } catch (e: Exception) {
                        Timber.e(e, "Could not parse cookie. Clearing existing cookie.")
                        forgetAccount(application)
                    }
                }
        }

        scope.launch(Dispatchers.IO) {
            application.dataStore.data
                .map { it[LastFMSessionKey] }
                .distinctUntilChanged()
                .collect { session ->
                    try {
                        LastFM.sessionKey = session
                    } catch (e: Exception) {
                        Timber.e("Error while loading last.fm session key. %s", e.message)
                    }
                }
        }

        scope.launch(Dispatchers.IO) {
            application.dataStore.data
                .map { Triple(it[ContentCountryKey], it[ContentLanguageKey], it[AppLanguageKey]) }
                .distinctUntilChanged()
                .collect { (contentCountry, contentLanguage, appLanguage) ->
                    val systemLocale = Locale.getDefault()
                    val effectiveAppLocale = appLanguage
                        ?.takeUnless { it == SYSTEM_DEFAULT }
                        ?.let { Locale.forLanguageTag(it) }
                        ?: systemLocale

                    YouTube.locale = YouTubeLocale(
                        gl = contentCountry?.takeIf { it != SYSTEM_DEFAULT }
                            ?: effectiveAppLocale.country.takeIf { it in CountryCodeToName }
                            ?: systemLocale.country.takeIf { it in CountryCodeToName }
                            ?: "US",
                        hl = contentLanguage?.takeIf { it != SYSTEM_DEFAULT }
                            ?: effectiveAppLocale.toLanguageTag().takeIf { it in LanguageCodeToName }
                            ?: effectiveAppLocale.language.takeIf { it in LanguageCodeToName }
                            ?: "en"
                    )
                }
        }

        scope.launch(Dispatchers.IO) {
            application.dataStore.data
                .map { it[IpVersionKey] }
                .distinctUntilChanged()
                .collect { ipVersion ->
                    YouTube.ipVersion = ipVersion?.toEnum(defaultValue = IpVersion.AUTO) ?: IpVersion.AUTO
                }
        }

    }
}
