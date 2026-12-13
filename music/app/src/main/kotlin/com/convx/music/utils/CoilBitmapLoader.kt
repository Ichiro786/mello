/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.media3.common.util.BitmapLoader
import coil3.imageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.future
import timber.log.Timber

class CoilBitmapLoader internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    store: com.convx.music.di.MusicStoreScope? = null,
) : BitmapLoader {
    private val embedded = store != null || com.convx.music.di.MusicStores.embedded(context)
    private val session = com.convx.music.MusicAccountSession.boundOrNull(store)
    
    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    private fun createFallbackBitmap(): Bitmap =
        createBitmap(64, 64)

    private fun Bitmap.copyIfNeeded(): Bitmap {
        return if (isRecycled) {
            createFallbackBitmap()
        } else {
            try {
                copy(Bitmap.Config.ARGB_8888, false) ?: createFallbackBitmap()
            } catch (e: Exception) {
                createFallbackBitmap()
            }
        }
    }

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        scope.future(Dispatchers.IO) {
            if (embedded && session == null) return@future createFallbackBitmap()
            try {
                session?.requireActive()
                val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size)
                session?.requireActive()
                (bitmap?.copyIfNeeded() ?: createFallbackBitmap()).also { session?.requireActive() }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.tag("CoilBitmapLoader").w(e, "Failed to decode bitmap data")
                createFallbackBitmap()
            }
        }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        scope.future(Dispatchers.IO) {
            val images = if (!embedded) context.imageLoader
                else session?.imagesOrNull() ?: return@future createFallbackBitmap()
            val request = ImageRequest.Builder(context)
                .data(uri)
                .allowHardware(false)
                .build()

            session?.requireActive()
            val result = images.execute(request)
            session?.requireActive()

            when (result) {
                is ErrorResult -> {
                    createFallbackBitmap()
                }
                is SuccessResult -> {
                    try {
                        val bitmap = result.image.toBitmap()
                        bitmap.copyIfNeeded()
                    } catch (e: Exception) {
                        Timber.tag("CoilBitmapLoader").w(e, "Failed to convert image to bitmap")
                        createFallbackBitmap()
                    }
                }
            }.also { session?.requireActive() }
        }
}
