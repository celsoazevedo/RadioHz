package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The emulator tests run the whole app against local servers through a test seam in the app graph
 * (docs/testing.md, whole-app emulator tests): the application's open createGraph, the graphs'
 * internal constructors, which take the database, client factory, API client, DNS and port, and
 * stopBackgroundWork, which ends a graph; awaitStartUpWork, which waits for the work that building
 * a graph starts; and the playback graph's foregroundTimeoutMs, which an emulator test shortens.
 * Each is reachable from main code, so this rule keeps main code off them: a release build has no
 * way to point the app at another server, to stop it, to hold up its start until that work ends, or
 * to change how long the paused service stays in the foreground. And emulator tests must not build
 * the app's own graph or client factory, which reach the internet.
 *
 * The heuristic, ignoring comments: in main code, DataGraph( and RadioHzGraph( take one argument
 * (the context); no class extends RadioHzApplication, first or after an interface, or overrides
 * createGraph; stopBackgroundWork is only declared, and called only by RadioHzGraph's own
 * stopBackgroundWork in AppGraph.kt; awaitStartUpWork is only declared, and called only inside
 * another awaitStartUpWork; foregroundTimeoutMs is given a value only where it is declared (an
 * increment or decrement counts as giving one), and is not taken as a reference. In emulator tests,
 * DataGraph(context), RadioHzGraph(context) and HttpClientFactory(context) are not built, and the
 * system's resolver (Dns.SYSTEM, ServerDns.SYSTEM) is not named.
 */
class GraphSeamRuleTest {
    @Test
    fun mainCodeNeverUsesTheTestSeam() {
        assertNoViolations(
            rule =
                "Main code must not use the emulator tests' seam: DataGraph and RadioHzGraph are " +
                    "built only from the context, nothing extends RadioHzApplication or overrides " +
                    "createGraph, stopBackgroundWork is called only by RadioHzGraph's own, " +
                    "awaitStartUpWork only by another awaitStartUpWork, and " +
                    "foregroundTimeoutMs is set only where it is declared.",
            fix =
                "Build DataGraph(context) and RadioHzGraph(context). The seam is for " +
                    "app/src/androidTest (testing/TestRadioHzApplication.kt) and JVM tests only.",
            violations = SourceTree.mainSources.flatMap { seamUses(it, SourceTree.code(it)) },
        )
    }

    @Test
    fun emulatorTestsNeverBuildTheAppsOwnNetwork() {
        assertNoViolations(
            rule =
                "Emulator tests must not build DataGraph(context), RadioHzGraph(context) or " +
                    "HttpClientFactory(context), nor name Dns.SYSTEM or ServerDns.SYSTEM: they " +
                    "resolve names with the real DNS and reach the internet.",
            fix =
                "Use the graph TestRadioHzApplication builds (WholeApp in tests), or " +
                    "LocalNetwork.httpClients, which reach only loopback.",
            violations =
                SourceTree.files
                    .filter { it.startsWith("app/src/androidTest/") && it.endsWith(".kt") }
                    .flatMap {
                        productionGraphs(it, codeOf(SourceTree.read(it), blankStrings = true))
                    },
        )
    }

    /** Proves that the checks find what they should and accept what they should. */
    @Test
    fun theChecksFindMisuseAndAcceptTheApp() {
        val misuse =
            listOf(
                "val d = DataGraph(context, db, clients, { it.apiClient() }, dns, 8443)",
                "val g = RadioHzGraph(this, DataGraph(this))",
                "val g = com.celsoazevedo.radiohz.RadioHzGraph(context, data)",
                "class Other : RadioHzApplication() {}",
                "class Other : com.celsoazevedo.radiohz.RadioHzApplication()",
                "override fun createGraph(): RadioHzGraph = RadioHzGraph(this)",
                "fun onAppOpened() { scope.launch { stopBackgroundWork() } }",
                "fun exit() { runBlocking { graph.stopBackgroundWork() } }",
                "val stop = graph::stopBackgroundWork",
                // The service's foreground time-out, which only an emulator test shortens.
                "graph.playback.foregroundTimeoutMs = 0",
                "playback.foregroundTimeoutMs += 60_000",
                "with(graph.playback) { foregroundTimeoutMs = 1_000 }",
                "val seam = graph.playback::foregroundTimeoutMs",
                "graph.playback.foregroundTimeoutMs++",
                "playback.foregroundTimeoutMs --",
                "++graph.playback.foregroundTimeoutMs",
                "with(graph.playback) { --foregroundTimeoutMs }",
                // The wait for the start-up work, which would hold up the app's start.
                "override fun onCreate() { runBlocking { graph.awaitStartUpWork() } }",
                "fun opened() { scope.launch { data.awaitStartUpWork() } }",
                "val wait = graph::awaitStartUpWork",
                // An interface first, a modifier between, and a stop of the same name elsewhere.
                "class DebugApp : ComponentCallbacks2, RadioHzApplication() {}",
                "override protected fun createGraph(): RadioHzGraph = RadioHzGraph(this)",
                "private suspend fun stopBackgroundWork() = graph.stopBackgroundWork()",
            )
        misuse.forEach {
            assertEquals("Not found in: $it", 1, seamUses("Example.kt", codeOf(it)).size)
        }

        val accepted =
            listOf(
                "val data = DataGraph(context)",
                "constructor(context: Context) : this(context, DataGraph(context))",
                "graph = RadioHzGraph(this)",
                "class RadioHzApplication : Application()",
                "protected open fun createGraph(): RadioHzGraph = RadioHzGraph(this)",
                "internal suspend fun stopBackgroundWork() = scope.coroutineContext.job.cancel()",
                "// DataGraph(context, database) is the seam",
                "internal var foregroundTimeoutMs = MediaSessionService.DEFAULT_FOREGROUND_SERVICE_TIMEOUT_MS",
                "setForegroundServiceTimeoutMs(playback.foregroundTimeoutMs)",
                "if (playback.foregroundTimeoutMs == 0L) return",
                "val count = retries++ + playback.foregroundTimeoutMs",
                "internal suspend fun awaitStartUpWork() = recovery.join()",
                // The graphs' own waits join those of the parts they hold.
                "internal suspend fun awaitStartUpWork() {\n    data.awaitStartUpWork()\n" +
                    "    playback.awaitStartUpWork()\n}",
                "// awaitStartUpWork() is for tests only",
            )
        accepted.forEach {
            assertEquals("Wrongly found in: $it", 0, seamUses("Example.kt", codeOf(it)).size)
        }
        // RadioHzGraph's own stops the graphs it holds.
        val stopAll =
            "internal suspend fun stopBackgroundWork() {\n    data.stopBackgroundWork()\n}"
        assertEquals(0, seamUses("$MAIN/AppGraph.kt", codeOf(stopAll)).size)
        assertEquals(1, seamUses("$MAIN/ui/MainActivity.kt", codeOf(stopAll)).size)

        val inTests = { code: String -> productionGraphs("Test.kt", code) }
        assertEquals(1, inTests("val g = DataGraph(context)").size)
        assertEquals(1, inTests("val g = RadioHzGraph(application)").size)
        assertEquals(1, inTests("val f = HttpClientFactory(context)").size)
        assertEquals(0, inTests("val g = RadioHzGraph(this, data)").size)
        assertEquals(0, inTests("val f = HttpClientFactory({ agent }, dns, ::isLoopback)").size)
        assertEquals(1, inTests("val f = HttpClientFactory({ agent }, Dns.SYSTEM) { true }").size)
        assertEquals(
            1,
            inTests("val d = DataGraph(context, db, f, api, ServerDns.SYSTEM, 443)").size,
        )
        assertEquals(0, inTests("val image = ImageSource(buffer, FileSystem.SYSTEM)").size)
    }

    companion object {
        /** Where [code], the comment-free text of [path], uses the seam. */
        fun seamUses(path: String, code: String): List<Violation> {
            val constructors =
                GRAPH_CALL.findAll(code)
                    .filter { callArguments(code, it.range.last).size > 1 }
                    .map { it.range.first }
            val subclasses =
                (SUBCLASS.findAll(code) + OVERRIDE.findAll(code)).map { it.range.first }
            val stops =
                STOP.findAll(code)
                    .filterNot { isDeclaration(code, it.range.first) }
                    .filterNot {
                        path == APP_GRAPH &&
                            enclosingFunction(code, it.range.first) == "stopBackgroundWork"
                    }
                    .map { it.range.first }
            val timeouts = TIMEOUT_WRITE.findAll(code).map { it.range.first }
            val waits =
                AWAIT.findAll(code)
                    .filterNot { isDeclaration(code, it.range.first) }
                    .filterNot { enclosingFunction(code, it.range.first) == "awaitStartUpWork" }
                    .map { it.range.first }
            return (constructors + subclasses + stops + timeouts + waits)
                .sorted()
                .map { violationAt(path, code, it) }
                .toList()
        }

        /**
         * Where [code] builds the app's own graph or client factory, from the context alone, or
         * names the system's resolver.
         */
        fun productionGraphs(path: String, code: String): List<Violation> {
            val graphs =
                PRODUCTION_CALL.findAll(code).filter {
                    callArguments(code, it.range.last).size == 1
                }
            return (graphs + HttpClientRuleTest.SYSTEM_DNS.findAll(code))
                .map { it.range.first }
                .sorted()
                .map { violationAt(path, code, it) }
                .toList()
        }

        private const val MAIN = "app/src/main/kotlin/com/celsoazevedo/radiohz"

        /** The graph whose stopBackgroundWork alone may stop the others'. */
        private const val APP_GRAPH = "$MAIN/AppGraph.kt"

        private val GRAPH_CALL = Regex("""(?<![\w])(DataGraph|RadioHzGraph)\s*\(""")
        private val PRODUCTION_CALL =
            Regex("""(?<![\w])(DataGraph|RadioHzGraph|HttpClientFactory)\s*\(""")
        private val SUBCLASS = Regex("""[:,]\s*([\w.]+\.)?RadioHzApplication\s*\(""")
        private val OVERRIDE = Regex("""\boverride\s+(\w+\s+)*fun\s+createGraph\b""")
        private val STOP = Regex("""\bstopBackgroundWork\b""")
        private val AWAIT = Regex("""\bawaitStartUpWork\b""")
        private val FUNCTION = Regex("""\bfun\s+(\w+)""")

        /**
         * A value given to foregroundTimeoutMs anywhere but its declaration (`var name =`), by an
         * assignment or an increment or decrement before or after it, or a reference to it, through
         * which it could be set.
         */
        private val TIMEOUT_WRITE =
            Regex(
                """(?<!\bvar\s)\bforegroundTimeoutMs\s*([-+*/%]?=(?!=)|\+\+|--)|""" +
                    """(\+\+|--)[ \t]*(\w+[ \t]*\.[ \t]*)*foregroundTimeoutMs\b|""" +
                    """::\s*foregroundTimeoutMs\b""",
            )

        private fun isDeclaration(code: String, at: Int): Boolean =
            Regex("""\bfun\s+$""").containsMatchIn(code.substring(maxOf(0, at - 8), at))

        /** The name of the last function declared before [at]. */
        private fun enclosingFunction(code: String, at: Int): String? =
            FUNCTION.findAll(code.substring(0, at)).lastOrNull()?.groupValues?.get(1)
    }
}
