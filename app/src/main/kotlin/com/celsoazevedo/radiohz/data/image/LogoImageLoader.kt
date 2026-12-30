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
import coil3.intercept.Interceptor
import coil3.key.Keyer
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.serviceLoaderEnabled
import coil3.size.Scale
import coil3.size.Size
import coil3.size.pxOrElse
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.data.validation.webAddress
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
 * Answers a request for a [SongArtwork]: with the picture at its address or, when that gives none
 * for any reason, by making the same request for the station instead. So the station's logo is
 * decoded, drawn and kept in memory only as the station's, and the memory never holds it as the
 * song's picture, which is asked for again the next time. When the address is the station's own
 * logo, as some stations send it, the request for the station is the one made, so that the logo is
 * stored once.
 */
private fun songArtworkOrLogo(store: FileLogoStore) = Interceptor { chain ->
    val artwork = chain.request.data as? SongArtwork ?: return@Interceptor chain.proceed()
    val picture =
        if (webAddress(artwork.address) == artwork.station.favicon) null
        else heldWhole(store, artwork, chain) ?: chain.proceed()
    if (picture == null || picture is ErrorResult) {
        chain.withRequest(chain.request.newBuilder().data(artwork.station).build()).proceed()
    } else {
        picture
    }
}

/**
 * The picture of [artwork] when it is in memory and the request of [chain] shows it whole, given at
 * once, as Coil gives a logo it holds. Coil itself never holds a whole picture, which the store
 * already does: it would count the same bitmap twice.
 */
private fun heldWhole(
    store: FileLogoStore,
    artwork: SongArtwork,
    chain: Interceptor.Chain,
): SuccessResult? =
    store
        .heldSongArtwork(artwork.address)
        ?.takeIf { halvings(it.width, it.height, chain.size, chain.request.scale) == 0 }
        ?.let { SuccessResult(it, chain.request, DataSource.MEMORY_CACHE) }

/**
 * The image loader: requests take a [Station] and read only from [store], or from [ownLogos] for a
 * station the user added whose logo is an image from the phone; or a [SongArtwork], whose picture
 * comes only from [store], and which falls back to its station ([songArtworkOrLogo]). Coil's own
 * disk cache is off, since the store is the disk cache, and its service loader too, so no fetcher
 * other than the ones given here (such as Coil's network part, should it ever be on the class path)
 * can join. Coil's memory cache stays on, keyed by the logo's address, so a scrolled list reuses
 * what it has decoded, and Clear cache empties it ([FileLogoStore.clear]); stored logos are at most
 * [MAX_LOGO_SIDE] pixels and Coil samples them down to the size shown.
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
            add(songArtworkOrLogo(store))
            // With the size, as Coil would give a copy made for a larger place to a smaller one.
            add(
                Keyer<SongArtwork> { artwork, options ->
                    "song:${options.size}:${artwork.address}"
                },
            )
            add(
                Fetcher.Factory<SongArtwork> { artwork, options, _ ->
                    Fetcher {
                        val picture =
                            store.songArtwork(artwork.address, options.getExtra(AHEAD))
                                ?: throw NoLogoException()
                        val shown = halvedFor(picture, options.size, options.scale)
                        ImageFetchResult(
                            // Coil holds what is shareable: a smaller copy ([heldWhole]).
                            shown.asImage(shareable = shown !== picture),
                            isSampled = shown !== picture,
                            dataSource = DataSource.MEMORY,
                        )
                    }
                },
            )
            add(
                Keyer<Station> { station, options ->
                    if (options.getExtra(DRAW_ICON)) {
                        "$ARTWORK_KEY${station.id}:${station.favicon}"
                    } else {
                        logoKey(station.favicon)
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

/** What the loader's memory holds the logo at [address] by, as screens are given it. */
internal fun logoKey(address: String) = "logo:$address"

/**
 * What the keys of the media session's artwork start with: the station's ID and its logo follow.
 */
private const val ARTWORK_KEY = "artwork:"

/** Whether [key] is what the loader's memory holds a media session's artwork of [address] by. */
internal fun isArtworkOf(key: String, address: String) =
    key.startsWith(ARTWORK_KEY) && key.endsWith(":$address")

/**
 * How often a picture of [width] by [height] pixels can be halved and stay at least [size], which
 * it fills or fits as [scale] says.
 */
private fun halvings(width: Int, height: Int, size: Size, scale: Scale): Int {
    val across = size.width.pxOrElse { width }.toFloat() / width
    val down = size.height.pxOrElse { height }.toFloat() / height
    var share = if (scale == Scale.FILL) maxOf(across, down) else minOf(across, down)
    var halvings = 0
    while (share <= 0.5f && minOf(width, height) shr halvings > 1) {
        halvings++
        share *= 2
    }
    return halvings
}

/**
 * [picture] halved for as long as it stays at least [size], which it fills or fits as [scale] says,
 * or itself when it is less than twice that. Coil sizes only what it decodes, and drawing a picture
 * many times larger than its place, as in the mini player, skips most of its pixels and looks
 * jagged; each halving averages four into one.
 */
internal fun halvedFor(picture: Bitmap, size: Size, scale: Scale): Bitmap {
    var shown = picture
    repeat(halvings(picture.width, picture.height, size, scale)) {
        val halved = Bitmap.createScaledBitmap(shown, shown.width / 2, shown.height / 2, true)
        if (shown !== picture) shown.recycle()
        shown = halved
    }
    return shown
}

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
