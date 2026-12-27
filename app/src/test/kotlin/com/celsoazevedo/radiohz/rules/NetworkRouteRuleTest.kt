package com.celsoazevedo.radiohz.rules

import org.junit.Assert.fail
import org.junit.Test

/**
 * The app reaches the network only through its own OkHttp client factory, but for casting's own
 * connections to devices on the local network ([LOCAL_NETWORK], [LOCAL_CLIENT]). These checks
 * forbid the other routes that Android and the libraries offer, some of them by default. Comments
 * are ignored.
 */
class NetworkRouteRuleTest {
    @Test
    fun mainCodeUsesNoOtherNetworkRoute() {
        assertNoViolations(
            rule =
                "Main code must not use DefaultDataSource, DefaultHttpDataSource, " +
                    "DataSourceBitmapLoader, DefaultMediaSourceFactory, " +
                    "HttpURLConnection, java.net.URL (openConnection, openStream, readText, " +
                    "readBytes), Android's or Cronet's HTTP engine, MediaPlayer and the players " +
                    "built on it (VideoView, AsyncPlayer), setDataSource with a network address " +
                    "or request headers, DownloadManager, WebView or sockets (java.net's or NIO " +
                    "channels), nor hide a Media3 builder behind an alias or a nested import.",
            fix =
                "Fetch through the app's OkHttp client factory: OkHttpDataSource.Factory for Media3, " +
                    "the logo store for images. Name builders in full: ExoPlayer.Builder, " +
                    "MediaSession.Builder.",
            violations =
                SourceTree.mainSources.flatMap { forbiddenRoutes(it, SourceTree.code(it)) },
        )
    }

    /** Every file allowed casting's sockets or client is there: the lists name nothing gone. */
    @Test
    fun theLocalNetworkFilesAreThere() {
        val missing = (LOCAL_NETWORK + LOCAL_CLIENT).filter { it !in SourceTree.files }
        if (missing.isNotEmpty()) fail("Allowed for the local network, but not there: $missing")
    }

    /**
     * ExoPlayer.Builder without a media source factory uses DefaultDataSource, and a session
     * builder without setBitmapLoader uses DataSourceBitmapLoader. A text scan cannot see those
     * defaults, so any file that builds one must also call the setter; ExoPlayer.Builder may
     * instead take the factory in its constructor.
     */
    @Test
    fun buildersReplaceTheirNetworkDefaults() {
        assertNoViolations(
            rule =
                "ExoPlayer.Builder must be given a media source factory, and every media session " +
                    "builder a bitmap loader, in the same file.",
            fix =
                "Pass a factory built on OkHttpDataSource.Factory to the ExoPlayer.Builder " +
                    "constructor or to setMediaSourceFactory, and call setBitmapLoader with a " +
                    "loader that reads only the logo store.",
            violations = SourceTree.mainSources.flatMap { missingSetters(it, SourceTree.code(it)) },
        )
    }

    @Test
    fun buildFilesDeclareNoCoilNetworkArtefact() {
        val violations =
            SourceTree.files
                .filter { it.endsWith(".gradle.kts") || it.endsWith(".toml") }
                .flatMap { path -> linesMatching(path) { it.contains("coil-network") } }
        assertNoViolations(
            rule = "No coil-network artefact may be declared: it is a second HTTP stack.",
            fix = "Coil reads logos only through the app's own fetcher for the logo store.",
            violations = violations,
        )
    }

    /** Catches a coil-network artefact that arrives transitively, which the build files hide. */
    @Test
    fun coilNetworkIsNotOnTheClasspath() {
        try {
            Class.forName("coil3.network.NetworkFetcher")
            fail(
                "coil3.network.NetworkFetcher is on the classpath. Find what brings in coil-network.",
            )
        } catch (_: ClassNotFoundException) {
            // Expected.
        }
    }

    companion object {
        /** The client factory, the one place that may say how OkHttp opens its sockets. */
        const val FACTORY = "app/src/main/kotlin/com/celsoazevedo/radiohz/data/HttpClientFactory.kt"

        /**
         * The phone's own alarm sound, the one place that may use Android's MediaPlayer. It gives
         * it only what the phone's content resolver opened, which is never the network.
         */
        const val PHONE_SOUND =
            "app/src/main/kotlin/com/celsoazevedo/radiohz/playback/PhoneSound.kt"

        private const val CAST = "app/src/main/kotlin/com/celsoazevedo/radiohz/playback/cast"
        private const val OWN_CAST = "app/src/foss/kotlin/com/celsoazevedo/radiohz/playback/cast"

        /**
         * Casting's DLNA client, the one OkHttp client built outside the factory: it speaks only to
         * devices on the local network, looks no name up and follows no redirect (docs/quality.md,
         * Network).
         */
        const val LOCAL_CLIENT = "$CAST/dlna/LocalClient.kt"

        /**
         * Casting's own sockets, each to or from devices on the local network only
         * (docs/quality.md, Network), the owner's choice: the app's own Cast client and its TLS,
         * the relay's server, the route to a device read from a UDP socket that sends nothing,
         * DLNA's network and its search, and the test log's probe, which goes with it before
         * casting is released.
         */
        val LOCAL_NETWORK =
            setOf(
                "$OWN_CAST/CastSockets.kt",
                "$OWN_CAST/CastV2Client.kt",
                "$CAST/RelayServer.kt",
                "$CAST/RelayAddress.kt",
                "$CAST/dlna/LocalNetwork.kt",
                "$CAST/dlna/Ssdp.kt",
                "$CAST/CastProbe.kt",
            )

        /** Where [code], the comment-free text of [path], uses a forbidden route. */
        fun forbiddenRoutes(path: String, code: String): List<Violation> {
            val patterns =
                when (path) {
                    FACTORY -> FORBIDDEN + PLAYERS
                    PHONE_SOUND -> FORBIDDEN + SOCKETS + NOT_OPENED
                    in LOCAL_NETWORK -> FORBIDDEN + PLAYERS
                    else -> FORBIDDEN + SOCKETS + PLAYERS
                }
            val routes = patterns.flatMap { pattern ->
                pattern.findAll(code).map { it.range.first }
            }
            val dataSources =
                SET_DATA_SOURCE.findAll(code)
                    .filter { call ->
                        callArguments(code, call.range.last).any {
                            NETWORK_ADDRESS.containsMatchIn(it.text)
                        }
                    }
                    .map { it.range.first }
            return (routes + dataSources).sorted().map { violationAt(path, code, it) }.distinct()
        }

        /** Where [code], the comment-free text of [path], builds a builder without its setter. */
        fun missingSetters(path: String, code: String): List<Violation> =
            BUILDERS.flatMap { builder ->
                if (Regex("""\.\s*${builder.setter}\s*\(""").containsMatchIn(code)) {
                    emptyList()
                } else {
                    builder.pattern
                        .findAll(code)
                        .filterNot { call ->
                            builder.factoryInConstructor &&
                                setsMediaSourceFactory(callArguments(code, call.range.last))
                        }
                        .map { call ->
                            violationAt(path, code, call.range.first).let {
                                it.copy(text = "${it.text.trim()}  (no ${builder.setter})")
                            }
                        }
                        .toList()
                }
            }

        /**
         * ExoPlayer.Builder's public constructors take (context), (context, renderers factory),
         * (context, media source factory), or three or more arguments of which the third is the
         * media source factory (media3-exoplayer 1.11.1, ExoPlayer.java). A two-argument call is
         * taken to pass the media source factory when that argument's text names one.
         */
        private fun setsMediaSourceFactory(arguments: List<Argument>): Boolean =
            arguments.size >= 3 ||
                (arguments.size == 2 &&
                    arguments[1].text.contains("mediaSource", ignoreCase = true))

        private class Builder(
            val pattern: Regex,
            val setter: String,
            val factoryInConstructor: Boolean = false,
        )

        private val BUILDERS =
            listOf(
                Builder(
                    Regex("""\bExoPlayer\.Builder\s*\("""),
                    "setMediaSourceFactory",
                    factoryInConstructor = true,
                ),
                Builder(Regex("""\bMediaSession\.Builder\s*\("""), "setBitmapLoader"),
                Builder(Regex("""\bMediaLibrarySession\.Builder\s*\("""), "setBitmapLoader"),
            )

        /** Types whose builder or constructor the other checks find by name. */
        private const val NAMED_TYPES =
            "ExoPlayer|MediaSession|MediaLibraryService|MediaLibrarySession|" +
                "DefaultMediaSourceFactory"

        private val FORBIDDEN =
            listOf(
                Regex("""\bDefaultDataSource\b"""),
                Regex("""\bDefaultDataSourceFactory\b"""),
                Regex("""\bDefaultHttpDataSource\b"""),
                Regex("""\bDataSourceBitmapLoader\b"""),
                Regex("""\bHttpURLConnection\b"""),
                Regex("""\bHttpsURLConnection\b"""),
                // Android's HTTP engine (android.net.http, Cronet in the platform from API 34) and
                // Cronet itself are HTTP stacks of their own.
                Regex("""\bandroid\.net\.http\b"""),
                Regex("""\b(HttpEngine|CronetEngine|AndroidHttpClient)\b"""),
                Regex("""\borg\.chromium\.net\b"""),
                Regex("""\.openConnection\s*\("""),
                Regex("""\.openStream\s*\("""),
                // Kotlin's URL.readText() and readBytes() call openStream() inside the standard
                // library. java.net.URL is the way to all three, and URI.toURL() the way to a URL.
                Regex("""\bjava\.net\.(URL\b|\*)"""),
                Regex("""\.toURL\s*\("""),
                Regex("""(?i:url)\w*(\(\s*\))?\s*\.\s*read(Text|Bytes)\s*\("""),
                // Its Context constructors build a DefaultDataSource internally, whatever the
                // context's name, and the app builds its own media source factory on OkHttp.
                Regex("""\bDefaultMediaSourceFactory\b"""),
                // Android's own downloaders and browsers fetch with their own stacks.
                Regex("""\bDownloadManager\b"""),
                Regex("""\bWebView"""),
                Regex("""\bandroidx?\.webkit\b"""),
                // An alias or a nested import hides a builder from the checks that look for
                // ExoPlayer.Builder(, MediaSession.Builder( or DefaultMediaSourceFactory(.
                Regex(
                    """\bimport\s+androidx\.media3\.[\w.]*\b($NAMED_TYPES)(\.Builder)?\s+as\b""",
                ),
                Regex("""\bimport\s+androidx\.media3\.[\w.]*\b($NAMED_TYPES)\.Builder\b"""),
                Regex("""\btypealias\s+\w+\s*(<[^>]*>)?\s*=\s*[\w.]*\b($NAMED_TYPES)\b"""),
            )

        /** Android's own players, which fetch with their own stack. */
        private val PLAYERS = listOf(Regex("""\b(MediaPlayer|VideoView|AsyncPlayer)\b"""))

        /** What gives MediaPlayer anything but a descriptor the phone opened. */
        private val NOT_OPENED =
            listOf(
                Regex("""\b(VideoView|AsyncPlayer)\b"""),
                Regex("""\bMediaPlayer\s*\.\s*create\b"""),
                Regex("""\bsetDataSource\b(?!\(checkNotNull\(opened\)\))"""),
            )

        private val SOCKETS =
            listOf(
                Regex("""\bjava\.net\.(Socket|DatagramSocket|MulticastSocket)\b"""),
                Regex("""\bjavax\.net\.(SocketFactory|ssl\.SSLSocket\w*)\b"""),
                Regex("""\b(Socket|DatagramSocket|MulticastSocket)\s*\("""),
                Regex("""\.createSocket\s*\("""),
                // Java's NIO channels, and the provider that opens them, are sockets too.
                Regex("""\b(Asynchronous)?(Server)?SocketChannel\b|\bDatagramChannel\b"""),
                Regex("""\bopen(Server)?(Socket|Datagram)Channel\s*\("""),
            )

        /**
         * MediaMetadataRetriever and MediaExtractor fetch a network address themselves. A call is
         * taken to pass one when an argument is an http or https literal, names a URL, an address
         * or a stream, or is a map of request headers (only the overloads that fetch take one);
         * recordings are passed as a file, descriptor or content URI.
         */
        private val SET_DATA_SOURCE = Regex("""\.\s*setDataSource\s*\(""")
        private val NETWORK_ADDRESS =
            Regex("""(?i)"https?:|url|address|stream|header|\b(empty|mutable|hash)?Map(Of)?\b""")
    }
}
