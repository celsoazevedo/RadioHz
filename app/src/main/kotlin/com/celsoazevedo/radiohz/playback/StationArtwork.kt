package com.celsoazevedo.radiohz.playback

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.celsoazevedo.radiohz.data.StationRepository
import com.celsoazevedo.radiohz.data.image.artwork
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first

/**
 * The media session's only bitmap loader (docs/playback.md, notification and lock screen): the
 * station's stored logo, or the radio icon, from the logo store's [imageLoader]. It reads only
 * [artworkUri] addresses, which [SessionPlayer] gives every item, and never decodes artwork bytes,
 * so artwork sent inside a stream never shows and nothing is fetched by Media3.
 */
@OptIn(UnstableApi::class)
internal class StationArtwork(
    private val context: Context,
    private val stations: StationRepository,
    private val imageLoader: ImageLoader,
    private val scope: CoroutineScope,
) : BitmapLoader {
    override fun supportsMimeType(mimeType: String): Boolean = false

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = refused()

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val stationId = stationIdOf(uri) ?: return refused()
        return scope.future {
            val station = stations.station(stationId).first()
            val image = station?.let {
                imageLoader.execute(ImageRequest.Builder(context).data(it).artwork().build())
            }
            (image as? SuccessResult)?.image?.toBitmap()
                ?: throw IOException("No artwork for $stationId")
        }
    }

    /** Only the artwork address, never the artwork bytes a stream may carry. */
    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? =
        metadata.artworkUri?.let(::loadBitmap)

    private fun refused(): ListenableFuture<Bitmap> =
        Futures.immediateFailedFuture(IOException("Artwork comes only from the logo store"))
}

/** The artwork address of the station with [stationId]: `radiohz://artwork/<id>`. */
internal fun artworkUri(stationId: String): Uri =
    Uri.Builder().scheme(ARTWORK_SCHEME).authority(ARTWORK_AUTHORITY).appendPath(stationId).build()

private fun stationIdOf(uri: Uri): String? =
    if (uri.scheme == ARTWORK_SCHEME && uri.authority == ARTWORK_AUTHORITY) {
        stationIdOrNull(uri.pathSegments.singleOrNull())
    } else {
        null
    }

private const val ARTWORK_SCHEME = "radiohz"
private const val ARTWORK_AUTHORITY = "artwork"
