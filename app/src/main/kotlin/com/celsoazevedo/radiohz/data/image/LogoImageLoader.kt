package com.celsoazevedo.radiohz.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import coil3.Extras
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.getExtra
import coil3.key.Keyer
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.serviceLoaderEnabled
import com.celsoazevedo.radiohz.data.model.Station
import java.io.IOException
import kotlin.math.roundToInt
import okio.Buffer
import okio.FileSystem

/**
 * Asks the logo store's image loader for the media session's artwork: when the station has no logo,
 * the result is the radio icon on the station's colour, drawn as a bitmap, instead of an error. The
 * bitmap is a software one, which a notification can use.
 */
fun ImageRequest.Builder.artwork(): ImageRequest.Builder = apply {
    extras[DRAW_ICON] = true
    allowHardware(false)
}

/**
 * Asks for a logo ahead of its row, as a list does for the rows about to scroll into view
 * (docs/data.md, fetching): while the phone is offline, a logo that is not stored is not
 * downloaded, and the result is an error.
 */
fun ImageRequest.Builder.ahead(): ImageRequest.Builder = apply { extras[AHEAD] = true }

/** The error a screen gets for a station with no usable logo; it draws the radio icon itself. */
class NoLogoException : IOException("No logo")

private val DRAW_ICON = Extras.Key(default = false)

private val AHEAD = Extras.Key(default = false)

/**
 * The image loader: requests take a [Station] and read only from [store], or from [ownLogos] for a
 * station the user added whose logo is an image from the phone. Coil's own disk cache is off, since
 * the store is the disk cache, and its service loader too, so no fetcher other than the ones given
 * here (such as Coil's network part, should it ever be on the class path) can join. Coil's memory
 * cache stays on, keyed by the logo's address, so a scrolled list reuses what it has decoded, and
 * Clear cache empties it ([FileLogoStore.clear]); stored logos are at most [MAX_LOGO_SIDE] pixels
 * and Coil samples them down to the size shown.
 */
internal fun logoImageLoader(
    context: Context,
    store: FileLogoStore,
    ownLogos: OwnLogos,
): ImageLoader =
    ImageLoader.Builder(context)
        .diskCache(null)
        .serviceLoaderEnabled(false)
        .components {
            add(
                Keyer<Station> { station, options ->
                    if (options.getExtra(DRAW_ICON)) {
                        "artwork:${station.id}:${station.favicon}"
                    } else {
                        "logo:${station.favicon}"
                    }
                },
            )
            add(
                Fetcher.Factory<Station> { station, options, _ ->
                    Fetcher {
                        val webp =
                            if (isOwnLogo(station.favicon)) ownLogos.read(station.favicon)
                            else store.logo(station.favicon, options.getExtra(AHEAD))
                        when {
                            webp != null ->
                                SourceFetchResult(
                                    ImageSource(Buffer().write(webp), FileSystem.SYSTEM),
                                    mimeType = "image/webp",
                                    dataSource = DataSource.DISK,
                                )
                            options.getExtra(DRAW_ICON) ->
                                ImageFetchResult(
                                    noLogoBitmap(context, station).asImage(),
                                    isSampled = false,
                                    dataSource = DataSource.MEMORY,
                                )
                            else -> throw NoLogoException()
                        }
                    }
                },
            )
        }
        .build()

/**
 * The radio icon in white on the station's colour (docs/design-system.md, station logos), as a
 * square of [MAX_LOGO_SIDE] pixels: the icon at [NO_LOGO_ICON_SHARE] of the side, centred.
 */
internal fun noLogoBitmap(context: Context, station: Station): Bitmap {
    val bitmap = Bitmap.createBitmap(MAX_LOGO_SIDE, MAX_LOGO_SIDE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(noLogoColour(station.id))
    val side = (MAX_LOGO_SIDE * NO_LOGO_ICON_SHARE).roundToInt()
    val start = (MAX_LOGO_SIDE - side) / 2
    checkNotNull(context.getDrawable(NO_LOGO_ICON)).mutate().apply {
        setTint(NO_LOGO_ICON_COLOUR)
        setBounds(start, start, start + side, start + side)
        draw(canvas)
    }
    return bitmap
}
