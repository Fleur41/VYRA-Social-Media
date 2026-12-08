package com.vyra.feature.create

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject

interface PhotoEncoder {
    /** A JPEG that's quick to upload, the right way up and without the photo's metadata. `null` if unreadable. */
    suspend fun encode(uri: String): ByteArray?
}

internal class CoilPhotoEncoder @Inject constructor(@param:ApplicationContext private val context: Context) : PhotoEncoder {

    override suspend fun encode(uri: String): ByteArray? = withContext(Dispatchers.Default) {
        val request = ImageRequest.Builder(context)
            .data(uri)
            .size(MAX_SIDE, MAX_SIDE)
            .scale(Scale.FIT)
            .precision(Precision.INEXACT)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
        result?.image?.toBitmap()?.let { photo ->
            // JPEG has no transparency: without this, see-through areas turn black.
            val flat = createBitmap(photo.width, photo.height)
            Canvas(flat).apply {
                drawColor(Color.WHITE)
                drawBitmap(photo, 0f, 0f, null)
            }
            ByteArrayOutputStream().use { out ->
                flat.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
                out.toByteArray()
            }
        }
    }

    private companion object {
        const val MAX_SIDE = 2048
        const val QUALITY = 88
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface PhotoEncoderModule {
    @Binds fun encoder(encoder: CoilPhotoEncoder): PhotoEncoder
}
