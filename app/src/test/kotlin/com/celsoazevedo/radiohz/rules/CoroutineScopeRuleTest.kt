package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Background work always has an owner that can stop it (docs/testing.md, the seam and its guard).
 * Main code creates a coroutine scope only where stopBackgroundWork reaches it: in the data graph
 * and the playback graph, which give their scopes to the parts they build. The one other place is
 * the playback service, whose scope lives from its onCreate to its onDestroy, which cancels it. A
 * part that made a scope of its own could start work that nothing stops, which in tests outlives
 * the test that started it and fails a later one.
 *
 * And a JVM test that builds a graph, or asks for the app's own Application, which builds one,
 * stops its background work; a test that makes a scope with backgroundWorkScope stops it.
 *
 * The heuristic, ignoring comments and the text of string literals: a scope is created by
 * `CoroutineScope(...)`, `MainScope()`, any use of `GlobalScope`, a class that implements
 * CoroutineScope (`override val coroutineContext`), or an import of one of them under another name.
 * A `Job()` or `SupervisorJob()` with no parent (or a null one), and a `launch` or `async` given
 * `NonCancellable`, count too: work under a job of its own has no parent that stopBackgroundWork
 * cancels. A job given a parent (`SupervisorJob(parent)`, `Job(parent = ...)`) is allowed: it ends
 * when that parent is cancelled.
 */
class CoroutineScopeRuleTest {
    @Test
    fun mainCodeCreatesScopesOnlyWhereTheyAreStopped() {
        assertNoViolations(
            rule =
                "Main code creates a coroutine scope only in ${ALLOWED.joinToString { it.name() }}: " +
                    "every other part runs its work in a scope its graph gives it.",
            fix =
                "Take a CoroutineScope as a constructor parameter, passed by the graph that " +
                    "builds the part, and launch in it.",
            violations =
                SourceTree.mainSources
                    .filter { it !in ALLOWED }
                    .flatMap {
                        scopesCreated(it, codeOf(SourceTree.read(it), blankStrings = true))
                    },
        )
    }

    @Test
    fun jvmTestsStopTheGraphsTheyBuild() {
        assertNoViolations(
            rule =
                "A JVM test that builds DataGraph, PlaybackGraph or RadioHzGraph, or runs with " +
                    "RadioHzApplication, must call stopBackgroundWork; one that calls " +
                    "backgroundWorkScope must call stopAndJoin.",
            fix =
                "Stop the graph in an @After function (runBlocking { graph.stopBackgroundWork() }), " +
                    "or the scope (scope.stopAndJoin()).",
            violations =
                SourceTree.files
                    .filter { it.startsWith("app/src/test/") && it.endsWith(".kt") }
                    .flatMap { unstopped(it, codeOf(SourceTree.read(it), blankStrings = true)) },
        )
    }

    /** Proves that the checks find what they should and accept what they should. */
    @Test
    fun theChecksFindScopesAndAcceptTheApp() {
        val created =
            listOf(
                "private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)",
                "CoroutineScope(Dispatchers.IO).launch { store.removeMissing() }",
                "val s = kotlinx.coroutines.CoroutineScope (Job())",
                "private val scope = MainScope()",
                "GlobalScope.launch { work() }",
                "class Worker : CoroutineScope {\n    override val coroutineContext = Job()\n}",
                "import kotlinx.coroutines.CoroutineScope as Scope",
                "import kotlinx.coroutines.MainScope as Main",
                // Work under a job of its own, which stopping its graph does not reach.
                "private val work = scope + SupervisorJob()",
                "scope.launch(Job()) { refresh() }",
                "private val work = scope + SupervisorJob(null)",
                "scope.launch(Job(parent = null)) { refresh() }",
                "scope.launch(NonCancellable) { report(station) }",
                "val result = scope.async(io + NonCancellable) { read() }",
            )
        created.forEach {
            assertEquals("Not found in: $it", 1, scopesCreated("Example.kt", codeOf(it)).size)
        }

        val accepted =
            listOf(
                "class Store(private val scope: CoroutineScope)",
                "scope.launch(io) { record(started) }",
                "val scope = rememberCoroutineScope()",
                "fun run(block: suspend CoroutineScope.() -> Unit) = Unit",
                "suspend fun all() = coroutineScope { launch { a() } }",
                "import kotlinx.coroutines.CoroutineScope",
                "// CoroutineScope(Dispatchers.IO) would leak",
                "val text = \"MainScope() in a string\"",
                "withContext(NonCancellable) { keep(address, webp) }",
                "scope.launch { withContext(io + NonCancellable) { block() } }",
                // A job under a parent the graph's scope holds, which stopping the graph reaches.
                "private val work = scope + SupervisorJob(scope.coroutineContext.job)",
                "scope.launch(Job(parent = scope.coroutineContext.job)) { refresh() }",
            )
        accepted.forEach {
            assertEquals(
                "Wrongly found in: $it",
                0,
                scopesCreated("Example.kt", codeOf(it, blankStrings = true)).size,
            )
        }

        val tests = { code: String -> unstopped("Test.kt", codeOf(code, blankStrings = true)) }
        assertEquals(1, tests("val graph = DataGraph(context)").size)
        assertEquals(1, tests("val graph = RadioHzGraph(context)").size)
        assertEquals(1, tests("val graph = PlaybackGraph(context, data)").size)
        assertEquals(1, tests("@Config(application = RadioHzApplication::class)").size)
        assertEquals(1, tests("private val scope = backgroundWorkScope()").size)
        assertEquals(1, tests("class App : RadioHzApplication() {}").size)
        assertEquals(
            0,
            tests("val graph = DataGraph(context)\nrunBlocking { graph.stopBackgroundWork() }")
                .size,
        )
        assertEquals(
            0,
            tests("private val scope = backgroundWorkScope()\nscope.stopAndJoin()").size,
        )
        assertEquals(0, tests("val graph = TestAppGraph()").size)
        assertEquals(0, tests("val text = \"DataGraph(context)\"").size)
    }

    companion object {
        private const val MAIN = "app/src/main/kotlin/com/celsoazevedo/radiohz/"

        /** The only main sources that may create a scope; each stops what runs in it. */
        val ALLOWED =
            listOf(
                "${MAIN}data/DataGraph.kt",
                "${MAIN}playback/PlaybackGraph.kt",
                "${MAIN}playback/PlaybackService.kt",
            )

        /** Where [code], the text of [path] without comments or string text, creates a scope. */
        fun scopesCreated(path: String, code: String): List<Violation> {
            val detached =
                START.findAll(code).filter { call ->
                    callArguments(code, call.range.last).any {
                        NON_CANCELLABLE.containsMatchIn(it.text)
                    }
                }
            // A job given a parent ends when its parent is cancelled, so stopping the graph whose
            // scope holds that parent reaches it.
            val orphans =
                JOB.findAll(code).filter { call ->
                    callArguments(code, call.range.last).none { !NO_PARENT.matches(it.text) }
                }
            return (SCOPE.findAll(code) + orphans + detached)
                .map { it.range.first }
                .sorted()
                .map { violationAt(path, code, it) }
                .distinct()
                .toList()
        }

        /**
         * Where [code], the text of the JVM test at [path] without comments or string text, builds
         * a graph or makes a background scope and never stops it.
         */
        fun unstopped(path: String, code: String): List<Violation> {
            val graphs =
                if (STOP_GRAPH.containsMatchIn(code)) emptySequence() else GRAPH.findAll(code)
            val scopes =
                if (STOP_SCOPE.containsMatchIn(code)) emptySequence() else BACKGROUND.findAll(code)
            return (graphs + scopes)
                .map { it.range.first }
                .sorted()
                .map { violationAt(path, code, it) }
                .toList()
        }

        private fun String.name() = substringAfterLast('/')

        private val SCOPE =
            Regex(
                """\bCoroutineScope\s*\(|\bMainScope\s*\(|\bGlobalScope\b|""" +
                    """\boverride\s+val\s+coroutineContext\b|""" +
                    """\bimport\s+kotlinx\.coroutines\.(CoroutineScope|MainScope|GlobalScope)\s+as\b""",
            )
        private val JOB = Regex("""\b(Supervisor)?Job\s*\(""")
        private val NO_PARENT = Regex("""^\s*(parent\s*=\s*)?null\s*$""")
        private val START = Regex("""(?<![\w$])(launch|async)\s*\(""")
        private val NON_CANCELLABLE = Regex("""\bNonCancellable\b""")
        private val GRAPH =
            Regex(
                """(?<![\w])(DataGraph|PlaybackGraph|RadioHzGraph)\s*\(|\bRadioHzApplication::class|""" +
                    """[:,]\s*([\w.]+\.)?RadioHzApplication\s*\(""",
            )
        private val STOP_GRAPH = Regex("""\bstopBackgroundWork\s*\(""")
        private val BACKGROUND = Regex("""\bbackgroundWorkScope\s*\(""")
        private val STOP_SCOPE = Regex("""\bstopAndJoin\s*\(""")
    }
}
