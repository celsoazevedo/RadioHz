package com.celsoazevedo.radiohz.data.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff

/**
 * What a logo with transparency is put on when it is stored, unless it is light: white, as most
 * such logos are drawn for a white page (docs/design-system.md, station logos).
 */
internal const val LOGO_LIGHT_BACKGROUND = Color.WHITE

/**
 * What a light logo with transparency, as white marks drawn for a dark page, is put on: a fixed
 * near-black, which reads in light and dark mode alike. A theme colour would not do: the logo is
 * stored once for every theme and mode.
 */
internal const val LOGO_DARK_BACKGROUND = 0xFF212121.toInt()

/** The side of the small copy of a logo that its background is worked out from, in pixels. */
internal const val LOGO_SAMPLE_SIDE = 32

/** The alpha, from 0 to 255, from which a pixel of the small copy counts as visible. */
internal const val VISIBLE_ALPHA = 128

/**
 * The average relative luminance of a logo's visible pixels, from 0 to 1, above which the logo is
 * light and goes on [LOGO_DARK_BACKGROUND]: white and near-white, and the palest colours, such as
 * pure yellow, which do not read on white either.
 */
internal const val LIGHT_LOGO_LUMINANCE = 0.5f

/**
 * Puts [bitmap], which must be mutable, on its background, [logoBackground], in place, so that it
 * is stored with no transparency and shows the same on every page, in the notification and on the
 * lock screen. A bitmap with no transparency is left as it is.
 */
internal fun putOnBackground(bitmap: Bitmap) {
    if (!bitmap.hasAlpha()) return
    // DST_OVER draws the colour behind what is there, blending the logo's soft edges into it.
    Canvas(bitmap).drawColor(logoBackground(bitmap), PorterDuff.Mode.DST_OVER)
    bitmap.setHasAlpha(false)
}

/**
 * The background [bitmap] goes on: [LOGO_DARK_BACKGROUND] when the visible pixels of a copy of
 * [LOGO_SAMPLE_SIDE] by [LOGO_SAMPLE_SIDE] average a relative luminance above
 * [LIGHT_LOGO_LUMINANCE], else [LOGO_LIGHT_BACKGROUND], as for a logo with nothing visible.
 */
internal fun logoBackground(bitmap: Bitmap): Int {
    val sample = Bitmap.createScaledBitmap(bitmap, LOGO_SAMPLE_SIDE, LOGO_SAMPLE_SIDE, true)
    val pixels = IntArray(LOGO_SAMPLE_SIDE * LOGO_SAMPLE_SIDE)
    sample.getPixels(pixels, 0, LOGO_SAMPLE_SIDE, 0, 0, LOGO_SAMPLE_SIDE, LOGO_SAMPLE_SIDE)
    if (sample !== bitmap) sample.recycle()
    var luminance = 0f
    var visible = 0
    for (pixel in pixels) {
        if (Color.alpha(pixel) >= VISIBLE_ALPHA) {
            luminance += Color.luminance(pixel)
            visible++
        }
    }
    val light = visible > 0 && luminance / visible > LIGHT_LOGO_LUMINANCE
    return if (light) LOGO_DARK_BACKGROUND else LOGO_LIGHT_BACKGROUND
}

/**
 * Whether the WebP [bytes] may have transparency: a lossless one, or an extended one whose header
 * says it has. A backup's logo that may is put on its background ([ownLogoFromBackup]).
 */
internal fun webpMayHaveAlpha(bytes: ByteArray): Boolean {
    if (bytes.size < WEBP_FIRST_CHUNK + 4) return true
    return when (bytes.decodeToString(WEBP_FIRST_CHUNK, WEBP_FIRST_CHUNK + 4)) {
        "VP8 " -> false
        "VP8X" -> bytes.size <= VP8X_FLAGS || (bytes[VP8X_FLAGS].toInt() and VP8X_ALPHA_FLAG) != 0
        else -> true
    }
}

/** Where a WebP file's first chunk starts: after "RIFF", the size and "WEBP". */
private const val WEBP_FIRST_CHUNK = 12

/** The byte of an extended WebP's feature flags: after the chunk's type and size. */
private const val VP8X_FLAGS = WEBP_FIRST_CHUNK + 8

/** The flag of an extended WebP that says it has transparency. */
private const val VP8X_ALPHA_FLAG = 0x10
