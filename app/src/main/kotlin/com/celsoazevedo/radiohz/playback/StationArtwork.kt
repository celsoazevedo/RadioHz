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
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.validation.stationIdOrNull
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The media session's only bitmap loader (docs/playback.md, notification and lock screen): the
 * station's stored logo, or the radio icon, from the logo store's [imageLoader]. It reads only
 * [artworkUri] addresses, which [SessionPlayer] gives every item, and never decodes artwork bytes,
 * so artwork sent inside a stream never shows and nothing is fetched by Media3. The same picture is
 * what a device gets with a station cast through the phone ([jpeg]).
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
            stations.station(stationId).first()?.let { bitmap(it) }
                ?: throw IOException("No artwork for $stationId")
        }
    }

    private suspend fun bitmap(station: Station): Bitmap? {
        val request = ImageRequest.Builder(context).data(station).artwork().build()
        return (imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
    }

    /** [station]'s artwork as a JPEG, which every Cast device and DLNA renderer reads. */
    suspend fun jpeg(station: Station): ByteArray? {
        val bitmap = bitmap(station) ?: return null
        return withContext(Dispatchers.Default) {
            val out = ByteArrayOutputStream()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) out.toByteArray()
            else null
        }
    }

    /** Only the artwork address, never the artwork bytes a stream may carry. */
    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? =
        metadata.artworkUri?.let(::loadBitmap)

    private fun refused(): ListenableFuture<Bitmap> =
        Futures.immediateFailedFuture(IOException("Artwork comes only from the logo store"))
}

/**
 * The artwork address of [station]: `radiohz://artwork/<id>?logo=<n>`, where `n` changes with its
 * logo, so that Media3, which keeps the last bitmap by its address, loads a logo the user changed.
 * The logo's own address is not in it: other apps read the session's metadata.
 */
internal fun artworkUri(station: Station): Uri =
    Uri.Builder()
        .scheme(ARTWORK_SCHEME)
        .authority(ARTWORK_AUTHORITY)
        .appendPath(station.id)
        .appendQueryParameter(LOGO_PARAMETER, Integer.toHexString(station.favicon.hashCode()))
        .build()

private fun stationIdOf(uri: Uri): String? =
    if (uri.scheme == ARTWORK_SCHEME && uri.authority == ARTWORK_AUTHORITY) {
        stationIdOrNull(uri.pathSegments.singleOrNull())
    } else {
        null
    }

/** The quality of the JPEG a Cast device is given, from 0 to 100. */
private const val JPEG_QUALITY = 90

private const val ARTWORK_SCHEME = "radiohz"
private const val ARTWORK_AUTHORITY = "artwork"
private const val LOGO_PARAMETER = "logo"
