/* Mello · Tubio/Convx integration. GPL-3.0. */
package com.convx.music

import android.app.ActivityManager
import android.graphics.Bitmap
import android.os.Build
import coil3.ImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import com.convx.music.constants.AppLanguageKey
import com.convx.music.constants.ContentCountryKey
import com.convx.music.constants.ContentLanguageKey
import com.convx.music.constants.CountryCodeToName
import com.convx.music.constants.LanguageCodeToName
import com.convx.music.constants.SYSTEM_DEFAULT
import com.convx.music.di.MusicStoreScope
import com.convx.music.ui.tv.TubioBridge
import com.convx.music.utils.ArtworkQualityInterceptor
import com.music.innertube.InnerTube
import com.music.innertube.InnertubeRepository
import com.music.innertube.YouTubeRepository
import com.music.innertube.models.YouTubeLocale
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The QR account remains in the host. Never seed a music cookie from an older
 * installation, a webview, another graph or a display name. The public catalog
 * and image caches have exactly the lifetime of this store, not its disk label.
 */
internal class MusicAccountSession(private val owner: MusicStoreScope) {
    companion object {
        // A switch can race the initial composition or notification setup.
        // Do not bind again or recover through process-global dependencies.
        fun boundOrNull(store: MusicStoreScope?): MusicAccountSession? = try {
            store?.musicSession?.takeIf { it.isActive() }
        } catch (_: CancellationException) {
            null
        }
    }

    private val started = AtomicBoolean()
    private val retired = AtomicBoolean()
    private val lock = Any()
    @Volatile private var profile: OwnedTvAccount? = null
    private var transport: InnerTube? = null
    private var repository: InnertubeRepository? = null
    private var artwork: ImageLoader? = null
    private var locale = YouTubeLocale(gl = "US", hl = "en")

    fun isActive(): Boolean = started.get() && !retired.get() && owner.isCurrent()

    fun requireActive() {
        if (!isActive()) throw CancellationException("Music owner retired")
    }

    fun start() {
        owner.requireCurrent()
        check(started.compareAndSet(false, true)) { "Duplicate Music session" }
        // Capture this instance for cleanup. A revoked graph cannot be resolved again.
        owner.onRetire { retire() }
        synchronized(lock) {
            requireActive()
            // Namespace only restricts operations; authority always comes from the lease.
            profile = OwnedTvAccount(::isActive, !owner.namespace.startsWith("p_"), TubioBridge.account)
            requireActive()
        }
        // This is the only account-runtime preference observer in embedded mode.
        // It is a child of the owner, reads no authentication fields, and publishes
        // only to the instance it was created with.
        owner.scope.launch(Dispatchers.IO) {
            owner.preferences.data.map {
                Triple(it[ContentCountryKey], it[ContentLanguageKey], it[AppLanguageKey])
            }.distinctUntilChanged().catch { failure ->
                // A missing preference snapshot leaves the public locale at its
                // safe default. It never triggers a fallback to global settings.
                if (failure !is java.io.IOException) throw failure
            }.collect { (country, language, appLanguage) ->
                requireActive()
                val system = Locale.getDefault()
                val app = appLanguage?.takeUnless { it == SYSTEM_DEFAULT }?.let(Locale::forLanguageTag) ?: system
                val target = YouTubeLocale(
                    gl = country?.takeUnless { it == SYSTEM_DEFAULT }
                        ?: app.country.takeIf { it in CountryCodeToName }
                        ?: system.country.takeIf { it in CountryCodeToName }
                        ?: "US",
                    hl = language?.takeUnless { it == SYSTEM_DEFAULT }
                        ?: app.toLanguageTag().takeIf { it in LanguageCodeToName }
                        ?: app.language.takeIf { it in LanguageCodeToName }
                        ?: system.language.takeIf { it in LanguageCodeToName }
                        ?: "en",
                )
                synchronized(lock) {
                    requireActive()
                    locale = target
                    repository?.locale = target
                }
            }
        }
    }

    fun profileOrNull(): OwnedTvAccount? = profile?.takeIf { it.canOfferProfile() }

    fun network(): InnertubeRepository = synchronized(lock) {
        requireActive()
        repository ?: run {
            val client = InnerTube(::isActive)
            transport = client
            YouTubeRepository(client).also {
                it.locale = locale
                repository = it
                requireActive()
            }
        }
    }

    fun imagesOrNull(): ImageLoader? = synchronized(lock) {
        if (!isActive()) return@synchronized null
        artwork ?: ImageLoader.Builder(owner.context).apply {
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
                add(ArtworkQualityInterceptor(::isActive))
            }
            memoryCache {
                val lowRam = owner.context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
                MemoryCache.Builder().maxSizePercent(owner.context, if (lowRam) 0.05 else 0.10).build()
            }
            // No fallback to Coil's shared singleton disk cache.
            diskCache(null)
        }.build().also { artwork = it }.takeIf { isActive() }
    }

    private suspend fun retire() {
        if (!retired.compareAndSet(false, true)) return
        val (client, images) = synchronized(lock) {
            profile?.close()
            profile = null
            val old = transport to artwork
            transport = null
            repository = null
            artwork = null
            old
        }
        try {
            images?.shutdown()
        } finally {
            client?.retireOwnedCatalog()
        }
    }
}
