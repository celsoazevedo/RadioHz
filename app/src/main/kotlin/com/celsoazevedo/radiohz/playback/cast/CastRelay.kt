package com.celsoazevedo.radiohz.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import java.net.InetAddress

/**
 * Sends the station the phone plays on to a Cast device: for one the device cannot play itself, or
 * that only the phone can reach, as through a VPN. The player reads the station as always, with its
 * sound off; the relay converts each frame it reads to AAC with the phone's encoder and serves that
 * as one endless stream, on the network the phone shares with the device.
 */
@OptIn(UnstableApi::class)
internal interface CastRelay {
    /**
     * A station's media [source], wrapped so that the relay sees every encoded frame the player
     * reads from it. While the relay is stopped, the frames pass by unread.
     */
    fun capture(source: MediaSource): MediaSource

    /**
     * Starts serving what the player reads from now on, and returns the address to give the Cast
     * device at [device]; null when the phone has no address on that device's network, or no AAC
     * encoder. Starting again ends the stream before and gives another address.
     */
    suspend fun start(device: InetAddress): String?

    /**
     * Serves [jpeg] as the picture of the station, beside the stream, and returns the address to
     * give the device; null while stopped. The one before is no longer served.
     */
    fun picture(jpeg: ByteArray): String?

    /** Ends the stream and stops listening; does nothing when stopped. */
    fun stop()
}

/** The content type of the relay's stream: AAC-LC in ADTS. */
internal const val RELAY_CONTENT_TYPE = "audio/aac"
