package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Proves that the static rules find what they claim to, including the ways round them found in
 * review, and accept the code they should. Each case feeds a small source to a rule's check.
 */
class RulesSelfTest {
    @Test
    fun commentsAreBlankedAndEverythingElseKept() {
        val source = "val a = \"// kept\" // gone\n/* gone /* nested */ gone */ val b = '\"'"
        val code = codeOf(source)

        assertEquals(source.length, code.length)
        assertEquals(listOf("val a = \"// kept\"", "val b = '\"'"), words(code))
        assertEquals(
            listOf("val a = \"       \"", "val b = '\"'"),
            words(codeOf(source, blankStrings = true)),
        )
    }

    @Test
    fun clientsAreBuiltOnlyInTheFactory() {
        val found =
            listOf(
                "val c = OkHttpClient()",
                "val c = OkHttpClient.Builder().build()",
                "val c = client.newBuilder().dns(Dns.SYSTEM).build()",
                "val c = factory.streamClient()\n    .newBuilder()\n    .build()",
                "val c = http.newBuilder()\n    .dns(Dns.SYSTEM)\n    .build()",
                "val c = base.newBuilder().callTimeout(Duration.ofSeconds(10)).proxy(p).build()",
                "import okhttp3.OkHttpClient as Http",
                "import okhttp3.OkHttpClient.Builder",
                // A constructor reference builds the client out of sight.
                "val make: () -> OkHttpClient = ::OkHttpClient",
                "val c = lazy(::OkHttpClient)",
                "val b = run(OkHttpClient::Builder)",
                "val rebuild = factory.streamClient()::newBuilder",
                // A client rebuilt from one not named after a client, without its time-outs.
                "val c = http.newBuilder().callTimeout(ZERO).readTimeout(ZERO).build()",
                "val c = base.newBuilder()\n    .connectTimeout(Duration.ZERO)\n    .build()",
                // A builder held in a value, configured on a statement of its own.
                "val b = http.newBuilder()\nb.dns(Dns.SYSTEM)",
                "val c = http.newBuilder().apply { callTimeout(ZERO) }.build()",
                "with(http.newBuilder()) {\n    writeTimeout(Duration.ZERO)\n    build()\n}",
                // A setter given a trailing lambda alone, a rebuild without a receiver, and a
                // builder handed in as a parameter.
                "val c = base.newBuilder().dns { host -> lookup(host) }.build()",
                "val c = base.newBuilder().hostnameVerifier { _, _ -> true }.build()",
                "val c = base.newBuilder().addInterceptor { it.proceed(it.request()) }.build()",
                "val c = factory.logoClient().run { newBuilder().cache(cache).build() }",
                "fun withLogging(builder: OkHttpClient.Builder) = builder.addInterceptor(logger)",
            )
        found.forEach { assertFound(it, HttpClientRuleTest::clientsBuilt) }

        val accepted =
            listOf(
                "val r = request.newBuilder().header(\"a\", \"b\").cacheControl(c).build()",
                "val u = url.newBuilder().addPathSegment(id).build()",
                "val u = server.newBuilder().addPathSegment(\"json\").build()",
                "val u = \"https://example.org\".toHttpUrl().newBuilder().build()",
                "class LogoStore(private val client: OkHttpClient)",
                "fun call(client: OkHttpClient, request: Request) = client.newCall(request)",
                "private fun dns(names: Map<String, List<InetAddress>>) = Dns { names[it] }",
                "val r = request.newBuilder().header(\"a\", \"b\").build()",
                "val u = url.newBuilder().apply { addPathSegment(id) }.build()",
                "// OkHttpClient() is built only in the factory",
            )
        accepted.forEach { assertAccepted(it, HttpClientRuleTest::clientsBuilt) }
    }

    @Test
    fun theFactoryIsBuiltOnlyAsTheDataGraphDoes() {
        val inGraph = { code: String ->
            HttpClientRuleTest.factoriesBuilt("DataGraph.kt", code, allowed = true)
        }
        val elsewhere = { code: String ->
            HttpClientRuleTest.factoriesBuilt("Other.kt", code, allowed = false)
        }
        assertEquals(0, inGraph("val httpClients = HttpClientFactory()").size)
        assertEquals(0, inGraph("val httpClients = HttpClientFactory(context)").size)
        assertEquals(1, inGraph("val f = HttpClientFactory(agent, dns) { true }").size)
        assertEquals(1, inGraph("val f = HttpClientFactory(agent, dns, allowed)").size)
        assertEquals(1, elsewhere("val f = HttpClientFactory(context)").size)
        assertEquals(
            1,
            elsewhere("val f = com.celsoazevedo.radiohz.data.HttpClientFactory(c)").size,
        )
        assertEquals(0, elsewhere("fun use(f: HttpClientFactory) = f.streamClient()").size)

        val test = { code: String -> HttpClientRuleTest.productionFactories("Test.kt", code) }
        assertEquals(1, test("val f = HttpClientFactory(context)").size)
        assertEquals(0, test("val f = testHttpClientFactory(names = mapOf())").size)
        assertEquals(0, test("val f = HttpClientFactory(agent, dns, allowed)").size)
        assertEquals(1, test("val f = HttpClientFactory({ agent }, Dns.SYSTEM) { true }").size)
        assertEquals(1, test("val dns = ServerDns.SYSTEM").size)
    }

    @Test
    fun otherNetworkRoutesAreFound() {
        val found =
            listOf(
                "val t = URI(address).toURL().readText()",
                "import java.net.URL",
                "val b = streamUrl.readBytes()",
                "val p = MediaPlayer()",
                "retriever.setDataSource(url, headers)",
                "retriever.setDataSource(context, Uri.parse(station.address))",
                "extractor.setDataSource(\"https://example.org/stream\")",
                "val d = context.getSystemService(DownloadManager::class.java)",
                "AndroidView(factory = { WebView(it) })",
                // Android's other players fetch with MediaPlayer.
                "AndroidView(factory = { VideoView(it).apply { setVideoURI(uri) } })",
                "AsyncPlayer(TAG).play(context, uri, false, attributes)",
                "val s = Socket(host, 80)",
                "import java.net.Socket",
                "import androidx.media3.exoplayer.ExoPlayer.Builder as PlayerBuilder",
                "import androidx.media3.exoplayer.ExoPlayer.Builder",
                "import androidx.media3.session.MediaSession.Builder as SessionBuilder",
                "import androidx.media3.exoplayer.source.DefaultMediaSourceFactory as Sources",
                "val f = DefaultMediaSourceFactory(context)",
                // Its Context constructors build Media3's own HTTP stack, whatever the context is
                // called, and its others are not needed.
                "val f = DefaultMediaSourceFactory(application)",
                "val f = DefaultMediaSourceFactory(service, extractors)",
                "val f = context.let(::DefaultMediaSourceFactory)",
                "val f = DefaultMediaSourceFactory(OkHttpDataSource.Factory(client))",
                // Media3's default data sources and artwork loader.
                "val d = DefaultDataSource.Factory(context)",
                "val d = DefaultDataSourceFactory(context, agent)",
                "val d = DefaultHttpDataSource.Factory().setUserAgent(agent)",
                "val l = DataSourceBitmapLoader(context)",
                // java.net's and Android's own HTTP.
                "val c = address.openConnection() as HttpURLConnection",
                "val c = connection as HttpsURLConnection",
                "val s = link.openStream()",
                "import java.net.*",
                "val c = AndroidHttpClient.newInstance(agent)",
                "import androidx.webkit.WebViewCompat",
                "import android.webkit.CookieManager",
                // A Media3 type behind an alias, or a nested builder imported.
                "typealias Player = ExoPlayer",
                "typealias Sources = androidx.media3.exoplayer.source.DefaultMediaSourceFactory",
                "import androidx.media3.session.MediaLibraryService.MediaLibrarySession.Builder",
                // Android's HTTP engine, Cronet in the platform, is an HTTP stack of its own.
                "fun engine(context: Context) = android.net.http.HttpEngine.Builder(context).build()",
                "import android.net.http.HttpEngine",
                "val e = HttpEngine.Builder(context).build()",
                "import android.net.http.UrlRequest",
                "import org.chromium.net.CronetEngine",
                // An address in a value not named after one is taken as one when passed with
                // request headers, which only the overloads that fetch take.
                "MediaMetadataRetriever().setDataSource(stream, emptyMap())",
                "retriever.setDataSource(link, mapOf(\"Icy-MetaData\" to \"1\"))",
                "extractor.setDataSource(context, Uri.parse(location), headers)",
            )
        found.forEach { assertFound(it, ::otherRoutes) }

        val accepted =
            listOf(
                "retriever.setDataSource(context, recording.uri)",
                "retriever.setDataSource(descriptor.fileDescriptor)",
                "extractor.setDataSource(file.absolutePath)",
                "val text = File(dir, name).readText()",
                "import java.net.URLEncoder",
                "import java.net.InetAddress",
                "// MediaPlayer and WebView are not used",
            )
        accepted.forEach { assertAccepted(it, ::otherRoutes) }
    }

    @Test
    fun socketsAreAllowedInTheFactoryOnly() {
        val code = "import java.net.Socket"
        assertEquals(1, NetworkRouteRuleTest.forbiddenRoutes("Other.kt", code).size)
        listOf(
                "val s = DatagramSocket()",
                "val s = MulticastSocket(5353)",
                "import java.net.DatagramSocket",
                "import java.net.MulticastSocket",
                "import javax.net.SocketFactory",
                "import javax.net.ssl.SSLSocketFactory",
                "val s = factory.createSocket(host, 443)",
            )
            .forEach { assertFound(it, ::otherRoutes) }
        assertEquals(
            0,
            NetworkRouteRuleTest.forbiddenRoutes(NetworkRouteRuleTest.FACTORY, code).size,
        )

        // The phone's own alarm sound plays with MediaPlayer, given only what the phone opened.
        val phoneSound = { line: String ->
            NetworkRouteRuleTest.forbiddenRoutes(NetworkRouteRuleTest.PHONE_SOUND, line).size
        }
        assertEquals(0, phoneSound("val p = MediaPlayer()"))
        assertEquals(0, phoneSound("p.setDataSource(checkNotNull(opened))"))
        assertEquals(1, phoneSound("p.setDataSource(context, sound)"))
        assertEquals(1, phoneSound("val p = MediaPlayer.create(context, sound)"))
        assertEquals(1, phoneSound("val c = java.net.Socket(host, 80)"))

        // Java's NIO channels open sockets of their own, outside OkHttp.
        val channels =
            listOf(
                "val c = java.nio.channels.SocketChannel.open(InetSocketAddress(host, 80))",
                "import java.nio.channels.SocketChannel",
                "val c = SocketChannel.open()",
                "val d = DatagramChannel.open()",
                "val a = AsynchronousSocketChannel.open()",
                "val s = ServerSocketChannel.open().bind(null)",
                "val s = AsynchronousServerSocketChannel.open()",
                "val p = SelectorProvider.provider().openSocketChannel()",
            )
        channels.forEach { assertFound(it, ::otherRoutes) }
        assertAccepted("import java.nio.channels.FileChannel", ::otherRoutes)
        assertAccepted("val c = FileChannel.open(path)", ::otherRoutes)
    }

    /** The shape the client factory is expected to take passes every rule that applies to it. */
    @Test
    fun aClientFactoryPasses() {
        val factory =
            """
            import java.net.InetAddress
            import okhttp3.Dns
            import okhttp3.OkHttpClient

            class HttpClientFactory(version: String, dns: Dns = GuardedDns(Dns.SYSTEM)) {
                private val base =
                    OkHttpClient.Builder()
                        .dns(dns)
                        .addInterceptor { chain ->
                            val request = chain.request().newBuilder()
                            chain.proceed(request.header("User-Agent", "RadioHz/${'$'}version").build())
                        }
                        .build()

                fun logoClient(): OkHttpClient = base.newBuilder().callTimeout(10, SECONDS).build()

                fun streamClient(): OkHttpClient = base.newBuilder().build()
            }
            """
        val code = codeOf(factory)
        val path = NetworkRouteRuleTest.FACTORY
        assertEquals(emptyList<Violation>(), NetworkRouteRuleTest.forbiddenRoutes(path, code))
        assertEquals(emptyList<Violation>(), NetworkRouteRuleTest.missingSetters(path, code))
        assertEquals(emptyList<Violation>(), HardcodedTextRuleTest.hardcodedText(path, code))
        assertEquals(emptyList<Violation>(), SecurityRuleTest.addressLogs(path, code))
        // The same code anywhere else builds a client, sets its DNS and rebuilds it with a
        // time-out, outside the factory.
        assertEquals(3, HttpClientRuleTest.clientsBuilt("Other.kt", code).size)
    }

    @Test
    fun buildersMustReplaceTheirNetworkDefaults() {
        val found =
            listOf(
                "val p = ExoPlayer.Builder(context).build()",
                "val p = ExoPlayer.Builder(context, renderersFactory).build()",
                // A setter named only in a comment does not count.
                "// setMediaSourceFactory(f)\nval p = ExoPlayer.Builder(context).build()",
                "val s = MediaSession.Builder(context, player).build()",
                "val s = MediaLibrarySession.Builder(service, player, callback).build()",
            )
        found.forEach { assertFound(it, NetworkRouteRuleTest::missingSetters) }

        val accepted =
            listOf(
                "val p = ExoPlayer.Builder(context).setMediaSourceFactory(f).build()",
                "val p = ExoPlayer.Builder(context, renderersFactory, mediaSourceFactory).build()",
                "val p = ExoPlayer.Builder(\n    context,\n    renderers,\n    sources,\n).build()",
                "val p = ExoPlayer.Builder(context, mediaSourceFactory).build()",
                "val s = MediaSession.Builder(context, player)\n    .setBitmapLoader(l).build()",
            )
        accepted.forEach { assertAccepted(it, NetworkRouteRuleTest::missingSetters) }
    }

    @Test
    fun dataAndPlaybackDoNotReachTheRootPackage() {
        val found =
            listOf(
                "(context.applicationContext as com.celsoazevedo.radiohz.RadioHzApplication)",
                "fun build(graph: AppGraph) = graph.player",
                "import com.celsoazevedo.radiohz.RadioHzGraph",
                // A function in the root package can hand ui to data.
                "import com.celsoazevedo.radiohz.showMessage",
                "val text = com.celsoazevedo.radiohz.formatForScreen(song)",
                "import com.celsoazevedo.radiohz.*",
                // The Application cast to an interface it implements hands over the graph.
                "val player = (context.applicationContext as PlayerOwner).player",
                "val graph = (application as? GraphOwner)?.graph",
            )
        found.forEach { assertFound(it, PackageImportRuleTest::rootPackageUses) }

        val accepted =
            listOf(
                "val graph = PlaybackGraph(context, data)",
                "import com.celsoazevedo.radiohz.R",
                "val name = context.getString(com.celsoazevedo.radiohz.R.string.app_name)",
                "import com.celsoazevedo.radiohz.data.db.StationEntity",
                "package com.celsoazevedo.radiohz.playback",
                "val stop = SessionCommand(\"com.celsoazevedo.radiohz.STOP_RECORDING\", Bundle.EMPTY)",
                "val store = SettingsStore(context.applicationContext)",
            )
        accepted.forEach { assertAccepted(it, PackageImportRuleTest::rootPackageUses) }
    }

    /** The rules for JVM tests read the tests of each flavour too, and no emulator test. */
    @Test
    fun theJvmTestsHoldEachFlavoursOwn() {
        for (folder in listOf("test", "testFoss", "testPlay")) {
            assertTrue(folder, SourceTree.jvmTests.any { it.startsWith("app/src/$folder/") })
        }
        assertEquals(
            emptyList<String>(),
            SourceTree.jvmTests.filter { it.startsWith("app/src/androidTest/") },
        )
    }

    @Test
    fun composeAccessibilityChecksInJvmTestsAreFound() {
        val (enable, perform) = JvmAccessibilityRuleTest.FUNCTIONS
        listOf("composeRule.$enable()", "composeRule.onRoot().$perform()").forEach {
            assertEquals(it, 1, JvmAccessibilityRuleTest.accessibilityChecks("x", it).size)
        }
        assertEquals(
            0,
            JvmAccessibilityRuleTest.accessibilityChecks("x", "composeRule.assertAccessible()")
                .size,
        )
    }

    @Test
    fun mutableValuesInModelTypesAreFound() {
        val found =
            listOf(
                "data class Station(var name: String)",
                "data class Tags(val names: MutableList<String>)",
                "data class Tags(val names: ArrayList<String>)",
                // A mutable collection by its function, in lower case, or of another kind.
                "data class Tags(val names: List<String> = mutableListOf())",
                "data class Extras(val values: Map<String, String> = hashMapOf())",
                "data class Bitrates(val values: IntArray)",
                "data class Bitrates(val values: List<Int> = intArrayOf(64, 128).toList())",
                "data class Queue(val tags: ArrayDeque<String>)",
                "data class Ids(val ids: LinkedHashMap<String, Int>)",
                "data class Counter(val count: AtomicInteger)",
                "data class Played(val at: java.util.Date)",
            )
        found.forEach {
            assertEquals(it, 1, ModelImmutabilityRuleTest.mutableHoldings("x", it).size)
        }

        val accepted =
            listOf(
                "data class Station(val name: String, val tags: List<String>)",
                "data class Session(val started: Instant, val length: Duration)",
                "/** Immutable: a copy() changes a value. */",
                "    * shown while the list updates",
                "// var is not used here",
            )
        accepted.forEach {
            assertEquals(it, 0, ModelImmutabilityRuleTest.mutableHoldings("x", it).size)
        }
    }

    @Test
    fun hardcodedTextIsFoundAcrossLines() {
        val found =
            listOf(
                "Text(\n    \"A long text that ktfmt put on its own line\",\n)",
                "Text(text = \"Play\")",
                "Icon(Icons.Default.Favorite, \"Add to favourites\")",
                "snackbarHostState.showSnackbar(\"Could not update\")",
                "snackbarHostState.showSnackbar(\n    message = \"Removed\",\n    actionLabel = \"Undo\",\n)",
                "CustomAccessibilityAction(\"Move up\") { true }",
                "Modifier.semantics { stateDescription = \"Playing\" }",
                "Modifier.semantics {\n    contentDescription =\n        \"Logo\"\n}",
                "builder.setContentTitle(\"Playing\")",
                "builder\n    .setContentText(\n        \"Radio\",\n    )",
                "CommandButton.Builder(icon).setDisplayName(\"Close\")",
                // A literal held in a value of the same file, then passed as user text.
                "val loading = \"Loading\"\nModifier.semantics { contentDescription = loading }",
                "private const val TITLE = \"Now playing\"\nText(TITLE)",
                "val label: String = \"Retry\"\nButton(onClick) { Text(text = label) }",
                // A value reached by a qualified name, and a value that holds another held value.
                "private object Labels { const val LOADING = \"Loading\" }\nText(Labels.LOADING)",
                "private object Labels { const val LOADING = \"Loading\" }\n" +
                    "val loading = Labels.LOADING\nModifier.semantics { contentDescription = loading }",
                "object Labels { const val PLAY = \"Play\" }\nIcon(icon, contentDescription = Labels.PLAY)",
                // A toast, a notification channel's name, the session's metadata and styled text.
                "Toast.makeText(context, \"Saved\", Toast.LENGTH_SHORT).show()",
                "val channel = NotificationChannel(id, \"Playback\", IMPORTANCE_LOW)",
                "MediaMetadata.Builder().setTitle(\"Radio\").setArtist(\"Unknown\")",
                "MediaMetadata.Builder().setStation(\"Radio\")",
                "Text(AnnotatedString(\"Now playing\"))",
                // Foundation's text, the display title, a notification action's title, a pane's.
                "BasicText(\"Loading\")",
                "androidx.compose.foundation.text.BasicText(\"Loading\")",
                "androidx.compose.material3.Text(\"Play\")",
                "BasicText(\n    \"Loading\",\n    style = style,\n)",
                "MediaMetadata.Builder().setDisplayTitle(\"Radio\")",
                "builder.addAction(R.drawable.stop, \"Stop\", stopIntent)",
                "val stop = NotificationCompat.Action(R.drawable.stop, \"Stop\", stopIntent)",
                "NotificationCompat.Action.Builder(icon, \"Stop\", intent).build()",
                "Notification.Action.Builder(icon, \"Stop\", intent).build()",
                "actions.createCustomAction(session, icon, \"Stop recording\", command, extras)",
                "actions.createMediaAction(session, icon, \"Pause\", COMMAND_PLAY_PAUSE)",
                "Modifier.semantics { paneTitle = \"Filters\" }",
            )
        found.forEach { assertFound(it, HardcodedTextRuleTest::hardcodedText) }

        val accepted =
            listOf(
                "Text(stringResource(R.string.play))",
                "Text(\" - \")",
                "Icon(Icons.Default.Favorite, contentDescription = null)",
                "Icon(painterResource(R.drawable.logo, \"x\"), stringResource(R.string.logo))",
                "snackbarHostState.showSnackbar(message, withDismissAction = true)",
                "// Text(\"Play\")",
                "val loading = stringResource(R.string.loading)\nText(loading)",
                "val separator = \" - \"\nText(separator)",
                "val tag = \"station_row\"\nModifier.testTag(tag)",
                "val heading = \"Now playing\"\nText(heading.length.toString())",
                "val name = station.name\nText(name)",
                "private object Tags { const val ROW = \"row\" }\nModifier.testTag(Tags.ROW)",
                "MediaMetadata.Builder().setTitle(station.name).setStation(station.name)",
                "Text(AnnotatedString(label))",
                "Toast.makeText(context, R.string.saved, Toast.LENGTH_SHORT)",
                "BasicText(text, style = style)",
                "builder.addAction(R.drawable.stop, getString(R.string.stop), stopIntent)",
                "val stop = CustomAction.Builder(\"STOP\", label, icon).build()",
                "actions.createCustomAction(session, icon, button.displayName, \"STOP\", extras)",
                "Modifier.semantics { paneTitle = filtersTitle }",
            )
        accepted.forEach { assertAccepted(it, HardcodedTextRuleTest::hardcodedText) }
    }

    @Test
    fun dashesAndCurlyQuotesAreFoundInEveryForm() {
        val emDash = Char(0x2014).toString()
        val rightQuote = Char(0x2019).toString()
        val found =
            listOf(
                "<string name=\"x\">18:20 $emDash 19:05</string>",
                "<string name=\"x\">18:20 &#" + "8212; 19:05</string>",
                "<string name=\"x\">18:20 &#x" + "2014; 19:05</string>",
                "<string name=\"x\">18:20 &" + "mdash; 19:05</string>",
                "<string name=\"x\">21:00 &" + "ndash; now</string>",
                "val range = \"18:20 \\" + "u2014 19:05\"",
                "val minus = '\\" + "u2212'",
                "Couldn${rightQuote}t update",
                "Couldn&#" + "8217;t update",
                "Couldn\\" + "u2019t update",
                "&" + "ldquo;Jazz&" + "rdquo;",
                // What stands in for an apostrophe, a quote or a dash.
                "Couldn${Char(0x00B4)}t update",
                "Couldn${Char(0x02BC)}t update",
                "Couldn&" + "acute;t update",
                "&#" + "180;",
                "${Char(0x201E)}Jazz\"",
                "&" + "bdquo;Jazz&" + "rdquo;",
                "18:20 ${Char(0xFF0D)} 19:05",
                "18:20 \\" + "u2E3A 19:05",
            )
        found.forEach { text ->
            assertEquals(text, 1, TypographyRuleTest.forbiddenTypography("x", text).size)
        }

        val breadcrumb = "Settings ${Char(0x203A)} Clear cache"
        val separator = "Washington ${Char(0x00B7)} AAC 128 kbps"
        listOf(breadcrumb, separator, "18:20 - 19:05", "Could not update", "\"Jazz\"").forEach {
            assertEquals(it, 0, TypographyRuleTest.forbiddenTypography("x", it).size)
        }
    }

    @Test
    fun contractionsInTextInTheAppAreFound() {
        val found =
            listOf(
                """<string name="x">Couldn\'t update</string>""",
                """<string name="x">This format can&apos;t be recorded</string>""",
                """<string name="x">"It doesn't play"</string>""",
                """<string name="x">Isn&#39;t it</string>""",
                """<item quantity="one">%1${'$'}s song isn\'t saved</item>""",
                """We\'re""",
                """you\'ll""",
                """We\'ve""",
                """You\'d""",
                """I\'m""",
                """It\'s damaged""",
                """That\'s all""",
                """There\'s none""",
                """What\'s on""",
                """Who\'s there""",
                """Let\'s go""",
                """Nothing\'s playing""",
                """Something\'s gone wrong""",
                """How\'s it""",
            )
        found.forEach { assertEquals(it, 1, TypographyRuleTest.contractions("x", it).size) }

        val accepted =
            listOf(
                """<string name="x">Could not update</string>""",
                """<string name="x">Visit the station\'s website</string>""",
                """<string name="x">Your phone\'s colours</string>""",
                """<string name="x">Côte d\'Ivoire</string>""",
                """<!-- A note: it's not shown, and can't be. -->""",
                "<!-- A note over\n     two lines that doesn't count -->",
            )
        accepted.forEach { assertEquals(it, 0, TypographyRuleTest.contractions("x", it).size) }

        // A comment keeps its lines, so a contraction after it is found on its own line.
        val afterComment = "<!-- one\n     two -->\n<string name=\"x\">Don\\'t</string>"
        assertEquals(listOf(3), TypographyRuleTest.contractions("x", afterComment).map { it.line })
    }

    @Test
    fun wrongNamesInTextForUsersAreFound() {
        val values = "app/src/main/res/values/strings.xml"
        val found =
            listOf(
                """<string name="x">Deleted from this phone</string>""",
                """<string name="x">Your Phone\'s colours</string>""",
                """<string name="x">View on radio-browser</string>""",
                """<string name="x">Radio-Browser counts it</string>""",
            )
        found.forEach { assertEquals(it, 1, TypographyRuleTest.wrongNames(values, it).size) }
        assertEquals(
            1,
            TypographyRuleTest.wrongNames("PRIVACY.md", "## What leaves the phone").size,
        )

        val accepted =
            listOf(
                """<string name="x">Deleted from this device</string>""",
                """<string name="x">View on Radio Browser</string>""",
                """<string name="x">Stations from %1${'$'}s</string>""",
                """<string name="recording_place_phone">On this device</string>""",
                """<!-- The address, "radio-browser.info", and phone-ins. -->""",
                "<!-- A note over\n     two lines about the phone -->",
            )
        accepted.forEach { assertEquals(it, 0, TypographyRuleTest.wrongNames(values, it).size) }
        listOf(
                "Works on phones, tablets and foldables.",
                "Stations from [radio-browser.info](https://www.radio-browser.info/).",
            )
            .forEach { assertEquals(it, 0, TypographyRuleTest.wrongNames("README.md", it).size) }

        // A comment keeps its lines, so a wrong name after it is found on its own line.
        val afterComment = "<!-- one\n     two -->\n<string name=\"x\">On the phone</string>"
        assertEquals(listOf(3), TypographyRuleTest.wrongNames(values, afterComment).map { it.line })

        listOf(
                values,
                "app/src/main/res/values-pt-rPT/strings.xml",
                "fastlane/metadata/android/en-GB/full_description.txt",
                "fastlane/metadata/android/en-GB/changelogs/1.txt",
                "PRIVACY.md",
                "README.md",
            )
            .forEach { assertTrue(it, TypographyRuleTest.isTextForUsers(it)) }
        listOf("docs/testing.md", "app/src/main/kotlin/A.kt", "fastlane/metadata/android/x.png")
            .forEach { assertFalse(it, TypographyRuleTest.isTextForUsers(it)) }
    }

    @Test
    fun pendingIntentsMadeMutableAreFound() {
        val found =
            listOf(
                // TaskStackBuilder makes the PendingIntent itself, from the flags it is given.
                "TaskStackBuilder.create(context)\n    .addNextIntentWithParentStack(intent)\n" +
                    "    .getPendingIntent(0, PendingIntent.FLAG_UPDATE_CURRENT)",
                "stack.getPendingIntent(0, 0, options)",
                "import android.app.PendingIntent as Intents",
                "import android.app.PendingIntent.getActivity",
                "import androidx.core.app.PendingIntentCompat as Compat",
                "val make = PendingIntent::getActivity",
                "val make = TaskStackBuilder::getPendingIntent",
                // Inside the builder's scope, as Android's documentation writes it.
                "TaskStackBuilder.create(context).run {\n    addNextIntentWithParentStack(intent)\n" +
                    "    getPendingIntent(0, PendingIntent.FLAG_UPDATE_CURRENT)\n}",
                "import android.app.PendingIntent.*",
            )
        found.forEach { assertFound(it, PendingIntentRuleTest::mutableIntents) }

        val accepted =
            listOf(
                "stack.getPendingIntent(0, FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE)",
                "import android.app.PendingIntent",
                "import android.app.PendingIntent.FLAG_IMMUTABLE",
                "import androidx.core.app.TaskStackBuilder",
                "fun getPendingIntent(code: Int): PendingIntent = make(code)",
            )
        accepted.forEach { assertAccepted(it, PendingIntentRuleTest::mutableIntents) }
    }

    @Test
    fun typographySkipsSavedResponsesAndLicenceTextsButNotTheirNotes() {
        listOf(
                "LICENSE",
                "app/src/main/assets/licences/Apache-2.0.txt",
                "app/src/test/resources/radio-browser/stations-tag-jazz.json",
                "app/src/test/resources/radio-browser/error-500-bad-order-tags.txt",
            )
            .forEach { assertTrue(it, TypographyRuleTest.isExcluded(it)) }
        listOf(
                "app/src/test/resources/radio-browser/README.md",
                "docs/text.md",
                "app/src/main/res/values/strings.xml",
            )
            .forEach { assertFalse(it, TypographyRuleTest.isExcluded(it)) }

        // Contractions are looked for in every English values file: plurals and arrays may be
        // apart, and a folder with no language is English.
        listOf(
                "app/src/main/res/values/strings.xml",
                "app/src/main/res/values/plurals.xml",
                "app/src/main/res/values-night/strings.xml",
                "app/src/main/res/values-v31/arrays.xml",
                "app/src/main/res/values-en-rUS/strings.xml",
                "app/src/main/res/values-b+en+US/strings.xml",
            )
            .forEach { assertTrue(it, TypographyRuleTest.isEnglishValuesFile(it)) }
        listOf(
                "app/src/main/res/drawable/logo.xml",
                "app/src/main/AndroidManifest.xml",
                "app/src/main/res/values-nl/strings.xml",
                "app/src/main/res/values-fr/strings.xml",
                "app/src/main/res/values-pt-rPT/arrays.xml",
                "app/src/main/res/values-b+es+419/strings.xml",
            )
            .forEach { assertFalse(it, TypographyRuleTest.isEnglishValuesFile(it)) }
        // Dutch writes "Zet 'm aan" ("Turn it on"), which reads as a contraction.
        assertEquals(
            1,
            TypographyRuleTest.contractions("x", """<string name="x">Zet \'m aan</string>""").size,
        )
    }

    @Test
    fun translationsAreHeldToHyphensAndStraightQuotes() {
        val path = "app/src/main/res/values-fr/strings.xml"
        val emDash = Char(0x2014)
        val rightQuote = Char(0x2019)
        assertFalse(TypographyRuleTest.isExcluded(path))
        listOf(
                "<string name=\"x\">18:20 $emDash 19:05</string>",
                "<string name=\"x\">Impossible d${rightQuote}enregistrer</string>",
            )
            .forEach { assertEquals(it, 1, TypographyRuleTest.forbiddenTypography(path, it).size) }
        assertEquals(
            0,
            TypographyRuleTest.forbiddenTypography(
                    path,
                    "<string name=\"x\">Impossible d\\'enregistrer</string>",
                )
                .size,
        )
    }

    /** The build checks find a setting that is missing, and accept the build file's form of it. */
    @Test
    fun buildSettingsAreFoundMissing() {
        val good =
            """
            android {
                buildTypes {
                    debug { isPseudoLocalesEnabled = true }
                    release {
                        isMinifyEnabled = true
                        vcsInfo { include = false }
                    }
                }
                dependenciesInfo {
                    includeInApk = false
                    includeInBundle = false
                }
            }
            androidComponents {
                onVariants(selector().withBuildType("release")) { variant ->
                    variant.packaging.resources.excludes.add("/DebugProbesKt.bin")
                    variant.packaging.resources.excludes.add("/kotlin/**.kotlin_builtins")
                    variant.packaging.jniLibs.excludes.add("**/libdatastore_shared_counter.so")
                }
            }
            """
                .trimIndent()
        assertEquals(emptyList<Violation>(), BuildRuleTest.versionControlInfo("b", good))
        assertEquals(emptyList<Violation>(), BuildRuleTest.dependencyBlock("b", good))
        assertEquals(emptyList<Violation>(), BuildRuleTest.unreadFiles("b", good))

        // Each missing setting is reported at the line of the block that should hold it.
        val inDebug =
            good
                .replace("vcsInfo { include = false }", "isShrinkResources = true")
                .replace("debug {", "debug { vcsInfo { include = false };")
        assertEquals(listOf(4), BuildRuleTest.versionControlInfo("b", inDebug).map { it.line })
        val included = good.replace("include = false", "include = true")
        assertEquals(listOf(4), BuildRuleTest.versionControlInfo("b", included).map { it.line })
        val inComment = codeOf(good.replace("vcsInfo {", "// vcsInfo {"))
        assertEquals(listOf(4), BuildRuleTest.versionControlInfo("b", inComment).map { it.line })
        val noBuildTypes = good.replace("buildTypes {", "other {")
        assertEquals(listOf(1), BuildRuleTest.versionControlInfo("b", noBuildTypes).map { it.line })

        val inBundle = good.replace("includeInBundle = false", "includeInBundle = true")
        assertEquals(listOf(9), BuildRuleTest.dependencyBlock("b", inBundle).map { it.line })
        val noBlock = good.replace("dependenciesInfo {", "other {")
        assertEquals(listOf(1), BuildRuleTest.dependencyBlock("b", noBlock).map { it.line })

        val inDebugVariant = good.replace("withBuildType(\"release\")", "withBuildType(\"debug\")")
        assertEquals(listOf(14), BuildRuleTest.unreadFiles("b", inDebugVariant).map { it.line })
        val wrongKind = good.replace("jniLibs.excludes", "resources.excludes")
        assertEquals(listOf(15), BuildRuleTest.unreadFiles("b", wrongKind).map { it.line })

        assertEquals(
            listOf(1, 2),
            BuildRuleTest.multiProcessStores(
                    "a.kt",
                    "import androidx.datastore.core.MultiProcessDataStoreFactory\n" +
                        "val c = createMultiProcessCoordinator(context, file)",
                )
                .map { it.line },
        )
        assertEquals(
            emptyList<Violation>(),
            BuildRuleTest.multiProcessStores(
                "a.kt",
                "val s = PreferenceDataStoreFactory.create(scope = s) {}",
            ),
        )
    }

    /** A release without the app's R8 rules, or rules that let R8 rename exceptions. */
    @Test
    fun renamedExceptionsAreFound() {
        val good =
            """
            android {
                buildTypes {
                    release {
                        proguardFiles(getDefaultProguardFile("a.txt"), "proguard-rules.pro")
                    }
                }
            }
            """
                .trimIndent()
        assertEquals(emptyList<Violation>(), BuildRuleTest.rulesFile("b", good))
        val without = good.replace(", \"proguard-rules.pro\"", "")
        assertEquals(listOf(3), BuildRuleTest.rulesFile("b", without).map { it.line })
        val inDebug = good.replace("release {", "debug {")
        assertEquals(listOf(1), BuildRuleTest.rulesFile("b", inDebug).map { it.line })

        val rule = BuildRuleTest.KEEP_EXCEPTION_NAMES
        assertEquals(emptyList<Violation>(), BuildRuleTest.exceptionNames("r", "# Why\n$rule\n"))
        assertEquals(1, BuildRuleTest.exceptionNames("r", "# $rule\n").size)
    }

    /** A preview that would not install beside the release, or a release given its settings. */
    @Test
    fun previewSettingsAreFoundMissing() {
        val good =
            """
            android {
                buildTypes {
                    release {
                        isMinifyEnabled = true
                    }
                    create("preview") {
                        initWith(getByName("release"))
                        applicationIdSuffix = ".preview"
                        signingConfig = signingConfigs.getByName("debug")
                    }
                }
            }
            """
                .trimIndent()
        assertEquals(emptyList<Violation>(), BuildRuleTest.previewBuild("b", good))

        listOf(
                good.replace("initWith(getByName(\"release\"))", "initWith(getByName(\"debug\"))"),
                good.replace("\".preview\"", "\".debug\""),
                good.replace("getByName(\"debug\")", "getByName(\"release\")"),
                codeOf(good.replace("signingConfig =", "// signingConfig =")),
            )
            .forEach { code ->
                assertEquals(code, listOf(6), BuildRuleTest.previewBuild("b", code).map { it.line })
            }
        val suffixedRelease =
            good.replace("isMinifyEnabled", "applicationIdSuffix = \".x\"\nisMinifyEnabled")
        assertEquals(listOf(3), BuildRuleTest.previewBuild("b", suffixedRelease).map { it.line })
        val noPreview = good.replace("create(\"preview\")", "create(\"other\")")
        assertEquals(listOf(2), BuildRuleTest.previewBuild("b", noPreview).map { it.line })
        val noBuildTypes = good.replace("buildTypes {", "other {")
        assertEquals(listOf(1), BuildRuleTest.previewBuild("b", noBuildTypes).map { it.line })
    }

    /** A flavour that would make the versions two apps is found, and no flavours at all. */
    @Test
    fun flavourIdentityIsFound() {
        val good =
            """
            android {
                productFlavors {
                    create("foss") { dimension = "cast" }
                    create("play") { dimension = "cast" }
                }
            }
            """
                .trimIndent()
        assertEquals(emptyList<Violation>(), BuildRuleTest.flavourIdentity("b", good))

        listOf(
                "applicationIdSuffix = \".play\"",
                "versionNameSuffix = \"-play\"",
                "applicationId = \"x\"",
                "versionCode = 2",
                "signingConfig = signingConfigs.getByName(\"debug\")",
            )
            .forEach { setting ->
                val code = good.replace("create(\"play\") { ", "create(\"play\") { $setting; ")
                assertEquals(
                    code,
                    listOf(4),
                    BuildRuleTest.flavourIdentity("b", code).map { it.line },
                )
            }
        val noFlavours = good.replace("productFlavors {", "other {")
        assertEquals(listOf(1), BuildRuleTest.flavourIdentity("b", noFlavours).map { it.line })
    }

    /** A play preview without its own app ID is found, and a preview's wrong name. */
    @Test
    fun playPreviewIdIsFoundMissing() {
        val good =
            """
            androidComponents {
                onVariants(selector().withFlavor("cast" to "play").withBuildType("preview")) { variant ->
                    variant.applicationId.set("${'$'}{android.defaultConfig.applicationId}.play.preview")
                }
            }
            """
                .trimIndent()
        assertEquals(emptyList<Violation>(), BuildRuleTest.playPreviewId("b", good))

        val wrongId = good.replace(".play.preview", ".preview")
        assertEquals(listOf(2), BuildRuleTest.playPreviewId("b", wrongId).map { it.line })
        val otherFlavour = good.replace("\"play\")", "\"foss\")")
        assertEquals(listOf(1), BuildRuleTest.playPreviewId("b", otherFlavour).map { it.line })
        val noComponents = good.replace("androidComponents {", "other {")
        assertEquals(listOf(1), BuildRuleTest.playPreviewId("b", noComponents).map { it.line })

        val names =
            """
            <resources>
                <string name="app_name" translatable="false">RadioHz Preview</string>
            </resources>
            """
                .trimIndent()
        assertEquals(null, BuildRuleTest.appName("n", names, "RadioHz Preview"))
        assertEquals(2, BuildRuleTest.appName("n", names, "RadioHz Play Preview")?.line)
        assertEquals(1, BuildRuleTest.appName("n", "<resources />", "RadioHz Preview")?.line)
    }

    /** The test tasks' time-out is found missing, too long, or out of their block. */
    @Test
    fun theTestTimeoutIsFoundMissing() {
        val good =
            """
            android { }
            tasks.withType<Test>().configureEach {
                maxHeapSize = "2g"
                timeout = Duration.ofMinutes(30)
            }
            """
                .trimIndent()
        val check = { code: String -> BuildRuleTest.testTimeout("b", codeOf(code), 45) }
        assertEquals(emptyList<Violation>(), check(good))
        val set =
            good.replace("timeout = Duration.ofMinutes(30)", "timeout.set(Duration.ofMinutes(30))")
        assertEquals(emptyList<Violation>(), check(set))

        val removed = good.replace("    timeout = Duration.ofMinutes(30)\n", "")
        assertEquals(listOf(2), check(removed).map { it.line })
        assertEquals(listOf(4), check(good.replace("(30)", "(45)")).map { it.line })
        assertEquals(listOf(2), check(good.replace("timeout =", "// timeout =")).map { it.line })
        val elsewhere =
            removed.replace("android { }", "android { timeout = Duration.ofMinutes(30) }")
        assertEquals(listOf(2), check(elsewhere).map { it.line })
        val noBlock = good.replace("withType<Test>()", "withType<JavaCompile>()")
        assertEquals(listOf(1), check(noBlock).map { it.line })

        // The workflow needs time before the tests and after them: 15 minutes of its 45.
        assertEquals(listOf(4), check(good.replace("(30)", "(31)")).map { it.line })
        val hours = good.replace("ofMinutes(30)", "ofHours(1)")
        assertEquals(emptyList<Violation>(), BuildRuleTest.testTimeout("b", codeOf(hours), 100))
        assertEquals(listOf(4), check(hours).map { it.line })
        val qualified = good.replace("Duration.", "java.time.Duration.")
        assertEquals(emptyList<Violation>(), check(qualified))
        // A plain duration made longer, set again, or set in a second block.
        listOf(
                "timeout = Duration.ofMinutes(30).multipliedBy(4)",
                "timeout = Duration.ofMinutes(30)\n        .multipliedBy(4)",
                "timeout = Duration.ofMinutes(30) + Duration.ofMinutes(60)",
                "timeout.set(Duration.ofMinutes(30).multipliedBy(4))",
                "timeout.set(provider { Duration.ofMinutes(30) })",
                "timeout = Duration.ofMinutes(30)\n    timeout = Duration.ofMinutes(500)",
                "timeout = Duration.ofMinutes(30)\n    timeout.set(timeout.get().plusHours(2))",
            )
            .forEach {
                val changed = good.replace("timeout = Duration.ofMinutes(30)", it)
                assertTrue("Not found in: $it", check(changed).isNotEmpty())
            }
        val secondBlock =
            "$good\ntasks.withType<Test>().configureEach { timeout = Duration.ofMinutes(500) }"
        assertEquals(listOf(6), check(secondBlock).map { it.line })

        val workflow =
            "jobs:\n  check:\n    timeout-minutes: 45\n  other:\n    timeout-minutes: 60\n"
        assertEquals(45, BuildRuleTest.workflowMinutes(workflow))
    }

    @Test
    fun partsOfTheTestsLeftOutOfTheWorkflowAreFound() {
        val command = "./gradlew testFossDebugUnitTest -PtestPart=\${{ matrix.part }}/2"
        val good =
            "        run: >-\n          ./gradlew check -x testFossDebugUnitTest\n" +
                "      matrix:\n        part: [1, 2]\n" +
                "        run: >-\n          $command\n          -Dorg.gradle.workers.max=3\n"
        val check = { workflow: String -> BuildRuleTest.testParts("w", workflow).map { it.line } }
        assertEquals(emptyList<Int>(), check(good))
        assertEquals(listOf(6), check(good.replace("}}/2", "}}/3")))
        assertEquals(listOf(6), check(good.replace("[1, 2]", "[1]")))
        assertEquals(listOf(1), check(good.replace("./gradlew test", "# ./gradlew test")))
        assertEquals(listOf(1), check(good.replace("./gradlew check", "./gradlew lint")))
        // Google Play's tests, left out by name, with every test task, and by the option's long
        // form.
        val left = { more: String ->
            check(good.replace("-x testFossDebugUnitTest", "-x testFossDebugUnitTest$more"))
        }
        assertEquals(listOf(2), left(" -x testPlayDebugUnitTest"))
        assertEquals(listOf(3), left("\n          -x test"))
        assertEquals(listOf(2), left(" --exclude-task=testPlayDebugUnitTest"))
    }

    @Test
    fun streamAddressesInLogsAreFound() {
        val found =
            listOf(
                "Log.d(TAG, \"Playing \$url\")",
                "Log.w(\n    TAG,\n    \"Failed: \${station.address}\",\n)",
                "println(item.uri)",
                "player.addAnalyticsListener(EventLogger())",
                // OkHttp's request and response print their address, as Media3's DataSpec does.
                "Log.w(TAG, \"Failed: \$response\")",
                "Log.d(TAG, \"Redirect to \${headers[\"Location\"]}\")",
                "Log.d(TAG, \"Loading \$dataSpec\")",
                "Log.e(TAG, \"Request failed\", request)",
            )
        found.forEach { assertFound(it, SecurityRuleTest::addressLogs) }
        assertAccepted("Log.d(TAG, \"Playing \${station.id}\")", SecurityRuleTest::addressLogs)
    }

    @Test
    fun buttonsWithoutTheirShapesAreFound() {
        val rule = { path: String, code: String ->
            ButtonShapesRuleTest.buttonsWithoutShapes(path, codeOf(code, blankStrings = true))
        }
        val found =
            listOf(
                "TextButton(onClick = close) { Text(label) }",
                "Button(onClick = save, modifier = Modifier.fillMaxWidth()) { Text(label) }",
                "ElevatedButton(onClick = go) { }",
                "FilledTonalButton(\n    onClick = retry,\n    contentPadding = padding,\n) { }",
                // Given its shapes, a text button takes another padding unless one is named.
                "OutlinedButton(onClick = stop, shapes = ButtonDefaults.shapes()) { }",
                "IconButton(onClick = back) { Icon(icon, label) }",
                // One shape does not change when pressed.
                "FilledIconButton(onClick = play, shape = CircleShape) { }",
                "FilledTonalIconButton(onClick = record, enabled = on) { }",
                "OutlinedIconButton (onClick = share) { }",
                "IconToggleButton(checked = on, onCheckedChange = set) { }",
                "OutlinedIconToggleButton(checked = on, onCheckedChange = set) { }",
                "androidx.compose.material3.TextButton(onClick = close) { }",
                // Shapes named inside another argument are not the button's.
                "TextButton(onClick = { pick(shapes = s) }, contentPadding = p) { }",
                "Box { IconButton(onClick = { open = true }, Modifier.opensMenu(open)) { } }",
                "import androidx.compose.material3.TextButton as PlainButton",
                // A template's code is code.
                "val s = \"${'$'}{TextButton(onClick = close) { }}\"",
            )
        found.forEach { assertFound(it, rule) }

        val accepted =
            listOf(
                "TextButton(\n    onClick = close,\n    shapes = ButtonDefaults.shapes(),\n" +
                    "    contentPadding = ButtonDefaults.TextButtonContentPadding,\n) { }",
                "Button(onClick = go, shapes = ButtonDefaults.shapesFor(h), contentPadding = p)",
                "IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) { }",
                "FilledIconButton(onClick = stop, shapes = buttons.sideShapes, colors = c) { }",
                "IconToggleButton(on, set, shapes = IconButtonDefaults.toggleableShapes()) { }",
                // The app's own buttons, which give Material's their shapes.
                "FilledPlayPauseButton(pause, onClick, buttons)",
                "SkipButton(forward = true, enabled = true, onClick = skip, buttons)",
                // Material's toggle buttons change shape by default.
                "ToggleButton(checked = on, onCheckedChange = set) { }",
                "RadioButton(selected = on, onClick = null)",
                "val shapes = ButtonDefaults.shapes()",
                "import androidx.compose.material3.TextButton",
                "fun IconButtonRow(onClick: () -> Unit) { }",
                "// TextButton(onClick = close) { }",
                "val tag = \"TextButton(onClick)\"",
            )
        accepted.forEach { assertAccepted(it, rule) }
    }

    private fun otherRoutes(path: String, code: String) =
        NetworkRouteRuleTest.forbiddenRoutes(path, code)

    private fun assertFound(source: String, rule: (String, String) -> List<Violation>) {
        assertTrue("Not found in: $source", rule("Example.kt", codeOf(source)).isNotEmpty())
    }

    private fun assertAccepted(source: String, rule: (String, String) -> List<Violation>) {
        assertEquals("Wrongly found in: $source", 0, rule("Example.kt", codeOf(source)).size)
    }

    private fun words(code: String) = code.lines().map { it.trim() }.filter { it.isNotEmpty() }
}
