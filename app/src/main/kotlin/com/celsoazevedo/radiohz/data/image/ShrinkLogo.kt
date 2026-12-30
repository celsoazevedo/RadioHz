package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/** The longest side of a logo or a song's artwork, in pixels (docs/data.md, logos). */
internal const val MAX_LOGO_SIDE = 1280

/**
 * The most pixels a logo's header may claim: 4096 by 4096. Checked before any pixel is decoded, so
 * a few bytes that claim an enormous picture (a decompression bomb) cost nothing. It also bounds
 * the worst case of a decoder that must build a whole frame before scaling it: 64 MB at 4 bytes a
 * pixel.
 */
internal const val MAX_LOGO_PIXELS = 4096L * 4096

/** The WebP quality logos are stored at, from 0 to 100. */
internal const val LOGO_QUALITY = 80

/** Thrown when a download is not a logo the store keeps. */
internal class LogoRefusedException(message: String) : IOException(message)

/**
 * Checks an untrusted download and returns it as a lossy WebP of at most [MAX_LOGO_SIDE] pixels on
 * its longer side, never enlarged, on its background ([putOnBackground]) and square ([squared]).
 * Only PNG, JPEG, WebP, GIF, BMP and ICO are accepted, told by their first bytes, whatever the
 * server called them; anything else, SVG included, is refused before any decoder sees it. An
 * animated image gives its first frame. A truncated or broken image fails: ImageDecoder throws on
 * incomplete input unless asked for a partial picture.
 *
 * Throws [LogoRefusedException] for a format or size refused here, and [IOException] when Android
 * cannot decode or encode it. Blocks: call it off the main thread.
 */
internal fun shrinkLogo(download: ByteArray): ByteArray {
    val bitmap = shrinkPicture(download)
    try {
        return webp(bitmap, LOGO_QUALITY)
    } finally {
        bitmap.recycle()
    }
}

/**
 * Checks and shrinks an untrusted download as [shrinkLogo] does, and gives the picture itself, as a
 * song's artwork is kept (docs/data.md, song artwork). Throws as [shrinkLogo] does. Blocks.
 */
internal fun shrinkPicture(download: ByteArray): Bitmap {
    if (!isAcceptedRaster(download)) throw LogoRefusedException("Not a raster format the app keeps")
    return madeSquare(
        shrinkBitmap(ImageDecoder.createSource(ByteBuffer.wrap(download)), MAX_LOGO_PIXELS),
    )
}

/**
 * The most pixels an image from the phone, chosen as the logo of a station the user added, may
 * have: 16384 by 16384, above any photo a phone takes. Photos are decoded sampled while they are
 * read, so a large one costs the memory of the small logo, not of its pixels.
 */
internal const val MAX_PHONE_IMAGE_PIXELS = 16384L * 16384

/**
 * An image from the phone, from [source], made a logo of a station the user added (docs/data.md,
 * logos of stations the user added): any picture Android decodes, HEIF included, at most
 * [MAX_LOGO_SIDE] pixels on its longer side, on its background ([putOnBackground]) and square
 * ([squared]), as lossy WebP at [LOGO_QUALITY] or lower, down to the quality that makes it at most
 * [MAX_OWN_LOGO_BYTES]. Throws [IOException] when it cannot be decoded or made that small. Blocks:
 * call it off the main thread.
 */
internal fun ownLogo(source: ImageDecoder.Source): ByteArray =
    fitted(madeSquare(shrinkBitmap(source, MAX_PHONE_IMAGE_PIXELS)))

/**
 * A logo from a backup, [logo], checked as a download is and made small as an image from the phone
 * is ([ownLogo]); one that is already a WebP of at most [MAX_LOGO_SIDE] pixels on its longer side
 * and [MAX_OWN_LOGO_BYTES], with no transparency, which decodes whole, is kept as it is, so that a
 * logo is not made worse each time it is exported and imported. Throws [IOException] when it is
 * refused.
 */
internal fun ownLogoFromBackup(logo: ByteArray): ByteArray {
    if (!isAcceptedRaster(logo)) throw LogoRefusedException("Not a raster format the app keeps")
    var small = false
    val bitmap =
        shrinkBitmap(ImageDecoder.createSource(ByteBuffer.wrap(logo)), MAX_LOGO_PIXELS) {
            width,
            height ->
            small = max(width, height) <= MAX_LOGO_SIDE
        }
    if (small && isWebP(logo) && !webpMayHaveAlpha(logo) && logo.size <= MAX_OWN_LOGO_BYTES) {
        bitmap.recycle()
        return logo
    }
    return fitted(madeSquare(bitmap))
}

/**
 * [source] decoded straight to at most [MAX_LOGO_SIDE] pixels on its longer side, never enlarged,
 * refused before any pixel is decoded when its header claims more than [maxPixels], and put on its
 * background ([putOnBackground]). [onSize] is given the width and height its header claims.
 */
private fun shrinkBitmap(
    source: ImageDecoder.Source,
    maxPixels: Long,
    onSize: (width: Int, height: Int) -> Unit = { _, _ -> },
): Bitmap {
    val bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            if (width.toLong() * height > maxPixels) {
                throw LogoRefusedException("$width by $height pixels is too large")
            }
            onSize(width, height)
            val scale = minOf(1.0, MAX_LOGO_SIDE.toDouble() / max(width, height))
            // Decodes straight to the smaller size: the decoder samples while it reads.
            decoder.setTargetSize(
                max(1, (width * scale).roundToInt()),
                max(1, (height * scale).roundToInt()),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            // Mutable, so the logo is put on its background in place, with no second bitmap.
            decoder.isMutableRequired = true
        }
    putOnBackground(bitmap)
    return bitmap
}

/**
 * [bitmap] made square ([squared]), the last step before a logo is encoded, and recycled when the
 * square is another.
 */
private fun madeSquare(bitmap: Bitmap): Bitmap =
    squared(bitmap).also { if (it !== bitmap) bitmap.recycle() }

/**
 * [bitmap] as WebP of at most [MAX_OWN_LOGO_BYTES], at [LOGO_QUALITY] or, when that is larger, at
 * each lower quality in [OWN_LOGO_QUALITIES] until one fits; recycles it.
 */
private fun fitted(bitmap: Bitmap): ByteArray {
    try {
        for (quality in OWN_LOGO_QUALITIES) {
            val webp = webp(bitmap, quality)
            if (webp.size <= MAX_OWN_LOGO_BYTES) return webp
        }
        throw LogoRefusedException("The logo does not fit in $MAX_OWN_LOGO_BYTES bytes")
    } finally {
        bitmap.recycle()
    }
}

/**
 * The qualities an image from the phone is tried at, highest first. At the last, even noise of the
 * largest side fits.
 */
internal val OWN_LOGO_QUALITIES = listOf(LOGO_QUALITY, 70, 60, 40, 20, 10)

/** [bitmap] as lossy WebP at [quality]. */
private fun webp(bitmap: Bitmap, quality: Int): ByteArray {
    val out = ByteArrayOutputStream()
    if (!bitmap.compress(LOSSY_WEBP, quality, out)) throw IOException("WebP encoding failed")
    return out.toByteArray()
}

/**
 * Lossy WebP. API 30 added WEBP_LOSSY; on API 29 the older WEBP is lossy at any quality below 100.
 */
@Suppress("DEPRECATION")
private val LOSSY_WEBP =
    if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
    else Bitmap.CompressFormat.WEBP

/** Whether [bytes] start as PNG, JPEG, GIF, WebP, BMP or ICO do. */
private fun isAcceptedRaster(bytes: ByteArray): Boolean {
    fun startsWith(vararg prefix: Int, at: Int = 0) =
        bytes.size >= at + prefix.size &&
            prefix.indices.all { bytes[at + it] == prefix[it].toByte() }
    return startsWith(0x89, 'P'.code, 'N'.code, 'G'.code, 0x0D, 0x0A, 0x1A, 0x0A) ||
        startsWith(0xFF, 0xD8, 0xFF) ||
        startsWith('G'.code, 'I'.code, 'F'.code, '8'.code) ||
        isWebP(bytes) ||
        startsWith('B'.code, 'M'.code) ||
        startsWith(0, 0, 1, 0)
}

/** Whether [bytes] start as WebP does: a RIFF file of the WebP kind. */
internal fun isWebP(bytes: ByteArray): Boolean =
    bytes.size >= 12 &&
        "RIFF".indices.all { bytes[it] == "RIFF"[it].code.toByte() } &&
        "WEBP".indices.all { bytes[8 + it] == "WEBP"[it].code.toByte() }
