package com.celsoazevedo.radiohz.playback

import android.content.ContentResolver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.metadata.MetadataRenderer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.MappingTrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelectorResult
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.MpegAudioUtil
import androidx.media3.extractor.metadata.id3.Id3Decoder
import com.celsoazevedo.radiohz.data.AddressRefusedException
import com.celsoazevedo.radiohz.data.model.BufferBeforePlaying
import com.celsoazevedo.radiohz.data.validation.TooLargeException
import com.celsoazevedo.radiohz.playback.cast.CastRelay
import com.celsoazevedo.radiohz.playback.recording.Recorder
import com.celsoazevedo.radiohz.playback.recording.isFolderAddress
import java.io.IOException

/**
 * The offload Media3 is built to allow (docs/playback.md, audio offload), which the player gives
 * back after decoding a saved recording for a device. A value of its own, so that the player need
 * not read it from Media3, which may be read only on its own thread. A function, since Android's
 * lint takes Media3's opt-in from a function and not from a property.
 */
@OptIn(UnstableApi::class)
internal fun builtOffload(): AudioOffloadPreferences =
    AudioOffloadPreferences.Builder()
        .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED)
        .build()

/**
 * Builds the one ExoPlayer (docs/playback.md, the player and its service): audio only, through
 * [recorder]'s audio renderer, with a metadata renderer for song information; stations through
 * [connections]' client alone, each source wrapped by [recorder], and saved recordings from
 * recordings' addresses alone; both wrapped by [relay], which can send them to a Cast device;
 * [loadControl], which starts the sound after Buffer before playing; and the four settings Media3
 * leaves off by default: audio focus, pausing when headphones are unplugged, the network wake lock
 * and audio offload. Its track selector can offload the audio beside song information. It runs on
 * the main thread. Tests add a clock with [configure].
 *
 * Outside debug builds Media3 logs nothing: it logs every playback error with its message, which
 * can quote a stream's address or a line of its playlist, and some addresses carry listener IDs.
 */
@OptIn(UnstableApi::class)
internal fun buildExoPlayer(
    context: Context,
    recorder: Recorder,
    connections: StreamConnections,
    loadControl: StationLoadControl,
    relay: CastRelay,
    configure: ExoPlayer.Builder.() -> Unit = {},
): ExoPlayer {
    if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) {
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
    }
    val tracks = OffloadingTrackSelector(context)
    val renderers = RenderersFactory { handler, _, audioListener, _, metadataOutput ->
        arrayOf(
            recorder.audioRenderer(handler, audioListener, tracks::reselect),
            // Media3 runs its playback loop as often as the most eager renderer asks, and a started
            // metadata renderer asks every 10 ms. It only has to output what the audio has reached,
            // so it leaves the pace to the audio renderer.
            object :
                ForwardingRenderer(
                    MetadataRenderer(metadataOutput, handler.looper, MetadataDecoders),
                ) {
                override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long) =
                    Renderer.DEFAULT_IDLE_DURATION_TO_PROGRESS_US
            },
        )
    }
    tracks.parameters =
        tracks.parameters.buildUpon().setAudioOffloadPreferences(builtOffload()).build()
    return ExoPlayer.Builder(
            context,
            renderers,
            StreamSources(context, connections, recorder, relay),
        )
        .setTrackSelector(tracks)
        .setLoadControl(loadControl)
        .setLooper(Looper.getMainLooper())
        .setAudioAttributes(MEDIA_AUDIO, /* handleAudioFocus= */ true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .apply(configure)
        .build()
}

/** How the player's sound is played, except while an alarm rings. */
@OptIn(UnstableApi::class)
internal val MEDIA_AUDIO: AudioAttributes =
    AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

/**
 * How an alarm's sound is played while it rings: on Android's alarm stream, at the alarm volume,
 * which Do Not Disturb lets through, and which Android 17 lets play from the background with the
 * exact alarm permission (docs/playback.md, alarms).
 */
@OptIn(UnstableApi::class)
internal val ALARM_AUDIO: AudioAttributes =
    AudioAttributes.Builder()
        .setUsage(C.USAGE_ALARM)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

/**
 * Moves the sound to [audio], of another of Android's streams, in the audio session [sessionId],
 * which must be new, with Media3's focus handling or not. A player that plays goes on.
 *
 * Android refuses an output of one stream in a session that still holds one of another, and Media3
 * lets an output go only 20 ms and more after it has stopped it
 * (`AudioTrackAudioOutput.releaseAudioTrackAsync`, Media3 1.11). So the stream and the session
 * change together, in one message to the audio renderer: Media3's own two calls reach the playback
 * thread one after the other, and in either order an output made between them has the new one of
 * the two with the old one of the other. The calls still tell Media3 what plays, and the renderer,
 * which has both by then, does nothing for them.
 */
@OptIn(UnstableApi::class)
internal fun ExoPlayer.moveSoundTo(
    audio: AudioAttributes,
    handleAudioFocus: Boolean,
    sessionId: Int,
) {
    // The first of the renderers buildExoPlayer gives.
    val renderer = getRenderer(0)
    val together = PlayerMessage.Target { _, _ ->
        renderer.handleMessage(Renderer.MSG_SET_AUDIO_SESSION_ID, sessionId)
        renderer.handleMessage(Renderer.MSG_SET_AUDIO_ATTRIBUTES, audio)
    }
    createMessage(together).send()
    audioSessionId = sessionId
    setAudioAttributes(audio, handleAudioFocus)
}

/**
 * Media3's own track selector, except that it lets the audio be offloaded beside song information
 * (docs/playback.md, player settings). Media3's selector offloads, when the parameters ask for it,
 * only while no track of another kind is selected (`DefaultTrackSelector`'s
 * `maybeConfigureRendererForOffload`, Media3 1.11), and a station's song information is a metadata
 * track, so almost no station would be offloaded. This one asks for offload whenever the parameters
 * do and the audio renderer can offload the one track selected. Media3 keeps its playback loop
 * running while a track other than audio plays
 * (`ExoPlayerImplInternal.maybeUpdateOffloadScheduling`), so song information still arrives.
 *
 * Whether the audio renderer can offload a track whose format gives no sample rate or channel
 * count, as an HLS multivariant playlist's does not, is known only once its frames arrive
 * (`CapturingAudioRenderer.supportsFormat`); the renderer then has the tracks selected again
 * ([reselect]).
 */
@OptIn(UnstableApi::class)
private class OffloadingTrackSelector(context: Context) : TrackSelector() {
    private val media3 = DefaultTrackSelector(context)

    override fun init(listener: InvalidationListener, bandwidthMeter: BandwidthMeter) {
        super.init(listener, bandwidthMeter)
        media3.init(listener, bandwidthMeter)
    }

    override fun release() {
        media3.release()
        super.release()
    }

    override fun selectTracks(
        rendererCapabilities: Array<out RendererCapabilities>,
        trackGroups: TrackGroupArray,
        periodId: MediaSource.MediaPeriodId,
        timeline: Timeline,
    ): TrackSelectorResult {
        val result = media3.selectTracks(rendererCapabilities, trackGroups, periodId, timeline)
        val offload = media3.parameters.audioOffloadPreferences.audioOffloadMode
        if (offload == AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED) return result
        val info = result.info as MappingTrackSelector.MappedTrackInfo
        val configurations = result.rendererConfigurations.copyOf()
        for (renderer in configurations.indices) {
            val configuration = configurations[renderer] ?: continue
            val selection = result.selections[renderer] ?: continue
            // As in Media3's own selector: only a selection of one track is offloaded.
            if (info.getRendererType(renderer) != C.TRACK_TYPE_AUDIO || selection.length() != 1) {
                continue
            }
            val group = info.getTrackGroups(renderer).indexOf(selection.trackGroup)
            val support = info.getCapabilities(renderer, group, selection.getIndexInTrackGroup(0))
            if (
                RendererCapabilities.getAudioOffloadSupport(support) !=
                    RendererCapabilities.AUDIO_OFFLOAD_NOT_SUPPORTED
            ) {
                configurations[renderer] =
                    RendererConfiguration(
                        AudioSink.OFFLOAD_MODE_ENABLED_GAPLESS_NOT_REQUIRED,
                        configuration.tunneling,
                    )
            }
        }
        return TrackSelectorResult(configurations, result.selections, result.tracks, result.info)
    }

    /**
     * Has Media3 select the tracks again, without new parameters: the audio renderer's capabilities
     * for the track selected have changed. Media3's own way to report that a renderer's
     * capabilities changed would also seek to the playing position, disabling every renderer
     * (`ExoPlayerImplInternal.reselectTracksInternalAndSeek`, Media3 1.11), and
     * `DefaultTrackSelector` passes it on only when its parameters allow it, for every renderer.
     */
    fun reselect() = invalidate(null)

    override fun onSelectionActivated(info: Any?) = media3.onSelectionActivated(info)

    override fun onParametersActivated(parameters: TrackSelectionParameters?) =
        media3.onParametersActivated(parameters)

    override fun getParameters(): TrackSelectionParameters = media3.parameters

    override fun setParameters(parameters: TrackSelectionParameters) {
        media3.setParameters(parameters)
    }

    override fun isSetParametersSupported() = media3.isSetParametersSupported

    override fun setAudioAttributes(audioAttributes: AudioAttributes) =
        media3.setAudioAttributes(audioAttributes)

    override fun getRendererCapabilitiesListener(): RendererCapabilities.Listener? =
        media3.rendererCapabilitiesListener
}

/** The largest HLS playlist or key read, in bytes (docs/data.md, caps and time-outs: 1 MB). */
internal const val MAX_HLS_PLAYLIST_BYTES = 1024L * 1024

/** The item for a station's stream; HLS is told to Media3 by its MIME type. */
internal fun StreamAddress.mediaItem(): MediaItem =
    MediaItem.Builder()
        .setUri(url.toString())
        .setMimeType(if (hls) MimeTypes.APPLICATION_M3U8 else null)
        .build()

/**
 * Whether [uri] is a recording's address, the only kind a saved recording plays from: a media store
 * address, or a document in a folder of the storage's documents provider.
 */
internal fun isRecordingAddress(uri: Uri): Boolean =
    uri.scheme == ContentResolver.SCHEME_CONTENT &&
        (uri.authority == MEDIA_STORE_AUTHORITY || isFolderAddress(uri))

private const val MEDIA_STORE_AUTHORITY = "media"

/**
 * Media sources for the two kinds of item: a saved recording, by its `content` address, reads only
 * from a recording's address ([isRecordingAddress]), with constant-bitrate seeking so that seeking
 * works in MP3 and ADTS files, wrapped by [relay] alone, which sends it to a Cast device; anything
 * else is a station, read only through OkHttp, as HLS when its MIME type says so, otherwise with
 * its changes of format played through ([StationExtractors]) and opened again underneath when it
 * drops ([ReconnectingDataSource], steered by [connections]), and wrapped by [recorder] and [relay]
 * so that they see the station's frames. A progressive load fails at the first error
 * ([FailAtOnce]); HLS loads each playlist and segment again a few times ([RetryHls]).
 */
@OptIn(UnstableApi::class)
private class StreamSources(
    context: Context,
    connections: StreamConnections,
    private val recorder: Recorder,
    private val relay: CastRelay,
) : MediaSource.Factory {
    private val network = OkHttpDataSource.Factory(connections.client)
    private val progressive =
        ProgressiveMediaSource.Factory(
            {
                ReconnectingDataSource(connections) { calls ->
                    Id3CappedDataSource(
                        OkHttpDataSource.Factory(calls).createDataSource(),
                        icy = true,
                    )
                }
            },
            StationExtractors(),
        )
    private val hls = HlsMediaSource.Factory(hlsDataSources(network))
    private val saved =
        ProgressiveMediaSource.Factory(
            { RecordingDataSource(ContentDataSource(context)) },
            DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true),
        )
    private val all = listOf(progressive, hls, saved)

    init {
        setLoadErrorHandlingPolicy(FailAtOnce)
        hls.setLoadErrorHandlingPolicy(RetryHls)
    }

    override fun setDrmSessionManagerProvider(
        drmSessionManagerProvider: DrmSessionManagerProvider,
    ): MediaSource.Factory = apply {
        all.forEach { it.setDrmSessionManagerProvider(drmSessionManagerProvider) }
    }

    override fun setLoadErrorHandlingPolicy(
        loadErrorHandlingPolicy: LoadErrorHandlingPolicy,
    ): MediaSource.Factory = apply {
        all.forEach { it.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy) }
    }

    override fun getSupportedTypes(): IntArray =
        intArrayOf(C.CONTENT_TYPE_HLS, C.CONTENT_TYPE_OTHER)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val item = checkNotNull(mediaItem.localConfiguration)
        return when {
            item.uri.scheme == ContentResolver.SCHEME_CONTENT ->
                relay.capture(saved.createMediaSource(mediaItem))
            item.mimeType == MimeTypes.APPLICATION_M3U8 ->
                captured(hls.createMediaSource(mediaItem))
            else -> captured(progressive.createMediaSource(mediaItem))
        }
    }

    private fun captured(source: MediaSource): MediaSource = relay.capture(recorder.capture(source))
}

/**
 * The data sources of HLS: [network] for the audio, with the ID3 cap at the start of each segment,
 * and for playlists and keys [network] capped at [MAX_HLS_PLAYLIST_BYTES]. Media3 reads a playlist
 * or a key whole into memory, however long, so the cap is enforced while reading.
 */
@OptIn(UnstableApi::class)
internal fun hlsDataSources(network: DataSource.Factory) = HlsDataSourceFactory { type ->
    val source = network.createDataSource()
    if (type == C.DATA_TYPE_MEDIA) {
        Id3CappedDataSource(source, icy = false)
    } else {
        CappedDataSource(source, MAX_HLS_PLAYLIST_BYTES)
    }
}

/**
 * The most the ID3 tags at the start of a stream or an HLS segment may declare, together, headers
 * included, in bytes (docs/data.md, caps and time-outs: 12 MB).
 *
 * It stays under what Media3's buffer takes. Media3's ADTS reader puts the leading tags in the
 * buffer of samples read, and until it has read the audio after them the stream's tracks are not
 * known, so that buffer is `DefaultLoadControl.DEFAULT_MIN_BUFFER_SIZE`, 13,107,200 bytes: 200
 * blocks of 64 KB. Once that much is in use the loader stops at its next check, every 1 MB it
 * reads; with the tags not yet whole, nothing is left to play, Media3 fails the player as stuck
 * after 4 seconds, and the next connection downloads the tags again. 12 MB leaves 512 KB of the
 * buffer for the audio and ICY blocks read with the tags.
 */
internal const val MAX_LEADING_ID3_BYTES = 12L * 1024 * 1024

/**
 * How far Media3's MP3 reader looks for an ID3 tag, from the start or from the end of the last tag
 * (`Mp3Extractor.MAX_SEARCH_BYTES`).
 */
private const val ID3_SEARCH_BYTES = 128 * 1024

private const val ID3_HEADER_BYTES = 10

/**
 * Fails with [TooLargeException] when the ID3 tags at the start of what [source] reads declare more
 * than [MAX_LEADING_ID3_BYTES] together, as one of Media3's readers would find them. Media3
 * allocates the whole of each tag it finds there at once, by the size its header declares (up to
 * about 514 MB), before any of the tag arrives, and checks that size at most against a known
 * length, which a live stream has not. So each header is judged as it is read, and the read that
 * would hand it to Media3 fails instead.
 *
 * Media3's readers find tags in two ways, and both are followed at once, each with its own count:
 * - The chain, as the ADTS, AC-3 and AC-4 readers and HLS find tags: a header of any version at the
 *   start, and each one that starts where the last one's tag ends, until something else is there.
 * - The MP3 reader's search: a header of version 2 to 4 starting anywhere up to [ID3_SEARCH_BYTES]
 *   after the start or after the end of the last such tag, until something that looks like an MP3
 *   frame. A header of another version is not a tag to it, so it searches on through what that
 *   header declares, byte by byte.
 *
 * Once both have ended, the rest passes untouched. With [icy], the ICY metadata blocks a station
 * puts between its audio, which Media3 takes out before reading, are left out of the count. An
 * encrypted HLS segment is decrypted by Media3 after this source, so its tags are not seen here.
 *
 * The search does not stop early for a stream that is surely not MP3, such as ADTS, whose headers
 * never look like MP3 frames. Media3 picks the reader, not this source: it tries first the one the
 * response's type names, which the server chooses, and the MP3 reader's first look at a stream
 * searches for tags through the same 128 KB, whatever the bytes before them are. Real AAC soon has
 * bytes that look like an MP3 frame, within the first 2 KB of each of the test recordings, which
 * ends the search there; silence, or bytes made never to look like one, take it through 128 KB, in
 * HLS most of every segment. So each byte of the search costs only a store and a few comparisons,
 * and allocates nothing.
 */
@OptIn(UnstableApi::class)
internal class Id3CappedDataSource(private val source: DataSource, private val icy: Boolean) :
    DataSource by source {
    /** The last [ID3_HEADER_BYTES] bytes of audio, in a ring: the oldest is at [next]. */
    private val last = ByteArray(ID3_HEADER_BYTES)
    private var next = 0
    private var position = 0L
    private var chaining = true
    /** Where the chain's next header would start. */
    private var chainNext = 0L
    private var chainBytes = 0L
    private var mp3Searching = true
    /** Where the MP3 reader's search starts: at the start, or at the end of the last tag found. */
    private var mp3SearchFrom = 0L
    private var mp3Bytes = 0L
    private var searching = true
    private var icyInterval = 0
    private var untilIcyBlock = 0
    private var icyBlockLeft = 0

    override fun open(dataSpec: DataSpec): Long {
        val length = source.open(dataSpec)
        next = 0
        position = 0
        chaining = true
        chainNext = 0
        chainBytes = 0
        mp3Searching = true
        mp3SearchFrom = 0
        mp3Bytes = 0
        searching = true
        icyInterval = if (icy) icyInterval(source.responseHeaders) else 0
        untilIcyBlock = icyInterval
        icyBlockLeft = 0
        return length
    }

    // A default method of the Java interface, which delegation leaves out: Media3 finds ICY here.
    override fun getResponseHeaders(): Map<String, List<String>> = source.responseHeaders

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = source.read(buffer, offset, length)
        var index = offset
        while (searching && index < offset + read) see(buffer[index++])
        return read
    }

    private fun see(byte: Byte) {
        if (icyInterval > 0 && icyBlockLeft > 0) {
            icyBlockLeft--
            return
        }
        if (icyInterval > 0 && untilIcyBlock == 0) {
            // The block's length byte, in units of 16 bytes.
            icyBlockLeft = (byte.toInt() and 0xff) * 16
            untilIcyBlock = icyInterval
            return
        }
        if (icyInterval > 0) untilIcyBlock--
        last[next] = byte
        next = if (next == ID3_HEADER_BYTES - 1) 0 else next + 1
        position++
        // Where a header that ends with this byte would start.
        val start = position - ID3_HEADER_BYTES
        if (chaining && start == chainNext) {
            if (isId3Header()) {
                chainBytes = counted(chainBytes)
                chainNext = start + tagLength()
            } else {
                chaining = false
            }
        }
        if (mp3Searching && start >= mp3SearchFrom) {
            if (start > mp3SearchFrom + ID3_SEARCH_BYTES) {
                mp3Searching = false
            } else if (isId3Header()) {
                if (Id3Decoder.isSupportedMajorVersion(at(3))) {
                    mp3Bytes = counted(mp3Bytes)
                    mp3SearchFrom = start + tagLength()
                }
            } else if (at(0) == 0xff) {
                val header = (0xff shl 24) or (at(1) shl 16) or (at(2) shl 8) or at(3)
                if (MpegAudioUtil.getFrameSize(header) != C.LENGTH_UNSET) mp3Searching = false
            }
        }
        if (!chaining && !mp3Searching) searching = false
    }

    private fun isId3Header() = at(0) == 'I'.code && at(1) == 'D'.code && at(2) == '3'.code

    /**
     * The length of the tag whose header is the last ten bytes, header included, with its size read
     * as Media3 reads it: synchsafe, but without masking off the top bit of each byte.
     */
    private fun tagLength(): Long =
        ID3_HEADER_BYTES + ((at(6) shl 21) or (at(7) shl 14) or (at(8) shl 7) or at(9)).toLong()

    /** [total] with the tag of the last ten bytes added, failing past [MAX_LEADING_ID3_BYTES]. */
    private fun counted(total: Long): Long {
        val sum = total + tagLength()
        if (sum > MAX_LEADING_ID3_BYTES) throw TooLargeException(MAX_LEADING_ID3_BYTES)
        return sum
    }

    /** The byte [offset] places after the oldest of the last ten, from 0 to 255. */
    private fun at(offset: Int): Int {
        val index = next + offset
        val inRing = if (index < ID3_HEADER_BYTES) index else index - ID3_HEADER_BYTES
        return last[inRing].toInt() and 0xff
    }
}

/** Reads at most [maxBytes] from each address [source] opens, failing with [TooLargeException]. */
@OptIn(UnstableApi::class)
private class CappedDataSource(private val source: DataSource, private val maxBytes: Long) :
    DataSource by source {
    private var total = 0L

    override fun open(dataSpec: DataSpec): Long {
        total = 0
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = source.read(buffer, offset, length)
        if (read > 0) total += read
        if (total > maxBytes) throw TooLargeException(maxBytes)
        return read
    }
}

/**
 * Media3 retries a failed load by itself, a few times and with its own waits. A progressive station
 * opens its connection again itself ([ReconnectingDataSource]), and the player has one policy for
 * every other failure (docs/playback.md, live behaviour), so a failure ends the load at once and
 * reaches the player as an error. Nor does it switch to another HLS variant.
 */
@OptIn(UnstableApi::class)
private object FailAtOnce : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        C.TIME_UNSET

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? = null
}

/**
 * HLS keeps Media3's own retries (docs/playback.md, network sources): a playlist or segment that
 * fails is loaded again after waits of 0, 1, 2, 3, 4 and then 5 seconds, over the default network
 * of the moment, while the buffered audio plays on; once the player has nothing left to play and a
 * load has failed more than 3 times in a row, the failure reaches the player. A stream too large or
 * an address refused fails at once, as no other try would mend it. It never switches to another
 * variant.
 */
@OptIn(UnstableApi::class)
private object RetryHls : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val causes = generateSequence<Throwable>(loadErrorInfo.exception) { it.cause }
        return if (causes.any { it is TooLargeException || it is AddressRefusedException }) {
            C.TIME_UNSET
        } else {
            super.getRetryDelayMsFor(loadErrorInfo)
        }
    }

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? = null
}

/**
 * Media3's own load control, except that the audio loaded before a station's sound starts, and
 * starts again after it stopped, is Settings' Buffer before playing ([startAfterMs]), read each
 * time Media3 asks, so that a new choice applies from the next start (docs/playback.md, live
 * behaviour). Media3's own builder fixes its values as the player is built, and the player lives as
 * long as the process. As Media3's, it starts sooner for a live stream whose target offset is
 * shorter than twice that: an HLS stream's, which Media3 holds three segments behind the live edge.
 * Audio offload changes nothing here: the audio counted is what Media3 has loaded ahead of the
 * playing position, written ahead to the audio hardware or not.
 */
@OptIn(UnstableApi::class)
internal class StationLoadControl : DefaultLoadControl() {
    @Volatile var startAfterMs = BufferBeforePlaying.Standard.millis

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val buffered =
            Util.getPlayoutDurationForMediaDuration(
                parameters.bufferedDurationUs,
                parameters.playbackSpeed,
            )
        var needed = Util.msToUs(startAfterMs)
        if (parameters.targetLiveOffsetUs != C.TIME_UNSET) {
            needed = minOf(parameters.targetLiveOffsetUs / 2, needed)
        }
        return buffered >= needed
    }
}

/** The failure of the saved recordings' source on an address that is not a recording's. */
internal class NotRecordingAddressException : IOException("Not a recording's address")

/** Media3's content data source, [content], refusing every address but a recording's. */
@OptIn(UnstableApi::class)
private class RecordingDataSource(private val content: DataSource) : DataSource by content {
    override fun open(dataSpec: DataSpec): Long {
        if (!isRecordingAddress(dataSpec.uri)) throw NotRecordingAddressException()
        return content.open(dataSpec)
    }
}
