package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/testing.md, paged lists on screen: a test class that shows a paged list puts
 * `UiDispatcherReset` around its compose rule, since a test that ends at the wrong moment leaves
 * Compose's one main dispatcher stuck and every later paged list in the JVM stays Loading.
 *
 * The heuristic, over the JVM tests, ignoring comments and the text of string literals. A test
 * class, from a declaration at the start of a line to the next, with `@Test` in it, shows a paged
 * list when it names, as a whole word:
 * - paging-compose's presentation, `collectAsLazyPagingItems` (and the app's
 *   `collectAsLazyPagingItemsWhileStarted`) or `LazyPagingItems`;
 * - a screen that presents one: a function declared at the top level of a main source, not private,
 *   that calls one of those itself or through the other functions of its file (today
 *   `StationsScreen`, `StationListScreen`, `HistoryScreen`, `SessionScreen`);
 * - a test helper that shows one: a function declared at the top level of a test source that names
 *   one of the above or another such helper (today `showStations`, `showStationList`,
 *   `showHistory`, `showSession`); a private one counts only in its own file, and a file that
 *   declares a function of a helper's name calls its own;
 * - or the whole app, `RadioHzApp` or `MainActivity`, with a page whose list is paged named beside
 *   it ([PAGED_PAGES]), or a search submitted (`searchFor`).
 *
 * Such a class is right when it names `UiDispatcherReset()`. An abstract class of tests counts as
 * part of each class in its file that extends it, which holds the rules.
 *
 * The whole app holds every paged list, but whether a test reaches one is in its steps, which text
 * cannot tell for certain: a whole-app test that opens History by its tab's label alone, or types a
 * search and lets it become due, is not told by this rule and is found by reading. Requiring the
 * reset of every whole-app test instead would fail classes that never leave the home page.
 */
class PagedListResetRuleTest {
    @Test
    fun testClassesThatShowAPagedListResetTheUiDispatcher() {
        val tests = testSources()
        val screens = pagedScreens(mainSources())
        val helpers = pagedHelpers(tests, screens)
        assertNoViolations(
            rule =
                "A test class that shows a paged list (directly, through a screen or a helper " +
                    "that shows one, or through the whole app on a page with one) must put " +
                    "UiDispatcherReset around its compose rule (docs/testing.md, paged lists on " +
                    "screen).",
            fix =
                "Make the compose rule private and add " +
                    "@get:Rule val rules: RuleChain = " +
                    "RuleChain.outerRule(UiDispatcherReset()).around(compose), or " +
                    "RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose) with " +
                    "the data rig.",
            violations = tests.flatMap { (path, code) -> unreset(path, code, screens, helpers) },
        )
    }

    /**
     * The screens and helpers are found in the app as it is, so that a change in how they are
     * written cannot leave the rule checking nothing; and every page whose content presents a paged
     * list is one the rule counts beside the whole app.
     */
    @Test
    fun theScreensHelpersAndPagesAreThoseOfTheApp() {
        val main = mainSources()
        val screens = pagedScreens(main)
        val known = setOf("StationsScreen", "StationListScreen", "HistoryScreen", "SessionScreen")
        assertTrue("$screens", screens.containsAll(known))

        val helpers = pagedHelpers(testSources(), screens).map { it.name }
        val shown = setOf("showStations", "showStationList", "showHistory", "showSession")
        assertTrue("$helpers", helpers.containsAll(shown))

        // Stations shows its paged list only for a search, which searchFor stands for.
        assertEquals(PAGED_PAGES + "Stations", pagesShowingAPagedList(main, screens))
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsClassesShowingAPagedListWithoutTheReset() {
        val screens = setOf("StationsScreen")
        val helpers =
            setOf(
                Helper(TESTING, "showStations", private = false),
                Helper(EXAMPLE, "show", private = true),
                Helper("OtherTest.kt", "open", private = true),
            )
        val found =
            listOf(
                testClass("compose.setContent { StationsScreen(model, navigator) }"),
                testClass("compose.setContent { PagedStations(rows.collectAsLazyPagingItems()) }"),
                testClass("val items = model.tracks.collectAsLazyPagingItemsWhileStarted()"),
                testClass("lateinit var items: LazyPagingItems<Track>"),
                testClass("compose.showStations(graph)"),
                testClass("compose.setContent { RadioHzApp(graph) }\ntab(Destination.History())"),
                testClass(
                    "ActivityScenario.launch(MainActivity::class.java)\n" +
                        "page(Destination.StationList(ListKey.PopularWorldwide))",
                ),
                testClass("compose.setContent { RadioHzApp(graph) }\nopen(Destination.Session(1))"),
                testClass("compose.setContent { RadioHzApp(graph) }\ncompose.searchFor(\"jazz\")"),
                // The reset only in a comment, or in a string.
                testClass("// UiDispatcherReset()\ncompose.showStations(graph)"),
                testClass("val s = \"UiDispatcherReset()\"\ncompose.showStations(graph)"),
                // A private helper of the same file.
                testClass("show()"),
                // The second class lacks it, though the first has it.
                testClass("rules(UiDispatcherReset())\ncompose.showStations(graph)") +
                    testClass("compose.showStations(graph)"),
                // An abstract class's tests, run by a class that extends it.
                WALKS +
                    "@RunWith(AndroidJUnit4::class)\nclass WalksTest : Walks() {\n" +
                    "    override val compose = createAndroidComposeRule<ComponentActivity>()\n}\n",
            )
        found.forEach {
            assertEquals(
                "Not found in: $it",
                1,
                unreset(EXAMPLE, codeOf(it, blankStrings = true), screens, helpers).size,
            )
        }

        val accepted =
            listOf(
                testClass(
                    "private val compose = createAndroidComposeRule<ComponentActivity>()\n" +
                        "@get:Rule val rules: RuleChain = " +
                        "RuleChain.outerRule(UiDispatcherReset()).around(compose)\n" +
                        "compose.setContent { StationsScreen(model, navigator) }",
                ),
                testClass(
                    "@get:Rule val rules: RuleChain = " +
                        "RuleChain.outerRule(rig).around(UiDispatcherReset()).around(compose)\n" +
                        "compose.showStations(graph)",
                ),
                // The whole app on pages without a paged list.
                testClass("compose.setContent { RadioHzApp(graph) }\npage(Destination.Settings)"),
                testClass("ActivityScenario.launch(MainActivity::class.java)"),
                // Names in comments and strings, and longer names.
                testClass("// compose.showStations(graph)\nval s = \"StationsScreen()\""),
                testClass("compose.showStationsHeader()\nval stationsScreenTitle = 1"),
                testClass("compose.setContent { RadioHzApp(graph) }\nval s = \"History\""),
                // Not a test class: a helper file.
                "fun ComposeContentTestRule.showStations() = setContent { StationsScreen() }\n",
                // A private helper of another file.
                testClass("open()"),
                // A function of the class's own, named as a helper elsewhere.
                testClass("private fun showStations() = compose.setContent { Header() }"),
                // The class that extends the abstract one has the reset.
                WALKS +
                    "class WalksTest : Walks() {\n" +
                    "    private val rule = createAndroidComposeRule<ComponentActivity>()\n" +
                    "    override val compose = rule\n" +
                    "    @get:Rule val rules: RuleChain = " +
                    "RuleChain.outerRule(UiDispatcherReset()).around(rule)\n}\n",
            )
        accepted.forEach {
            assertEquals(
                "Wrongly found in: $it",
                0,
                unreset(EXAMPLE, codeOf(it, blankStrings = true), screens, helpers).size,
            )
        }
    }

    /** Proves that screens, helpers and pages are found as the rule says. */
    @Test
    fun theScreensHelpersAndPagesAreFoundAsDescribed() {
        val main =
            mapOf(
                "Screen.kt" to
                    "@Composable\nfun ListScreen(model: M) {\n    Rows(model)\n}\n\n" +
                        "@Composable\nprivate fun Rows(model: M) {\n" +
                        "    val items = model.rows.collectAsLazyPagingItemsWhileStarted()\n}\n\n" +
                        "@Composable\ninternal fun Detail(items: LazyPagingItems<Row>) {\n" +
                        "    val more = other.collectAsLazyPagingItems()\n}\n\n" +
                        "@Composable\nfun Header(title: String) {\n    Text(title)\n}\n",
                "Lists.kt" to
                    "fun <T : Any> Flow<PagingData<T>>.collectAsLazyPagingItemsWhileStarted() =\n" +
                        "    collectAsLazyPagingItems()\n",
                "App.kt" to "@Composable\nfun App() {\n    ListScreen(model)\n}\n",
                "Entries.kt" to
                    "fun EntryProviderScope<Any>.entries() {\n" +
                        "    entry<Destination.List> { ListScreen(model) }\n" +
                        "    entry<Destination.About> { AboutScreen() }\n}\n",
            )
        val screens = pagedScreens(main.mapValues { codeOf(it.value, blankStrings = true) })
        // Not App: a main function counts only through its own file.
        assertEquals(
            setOf("ListScreen", "Detail", "collectAsLazyPagingItemsWhileStarted"),
            screens,
        )
        assertEquals(
            setOf("List"),
            pagesShowingAPagedList(main.mapValues { codeOf(it.value) }, screens),
        )

        val tests =
            mapOf(
                "A.kt" to
                    "fun ComposeContentTestRule.showList() = setContent { ListScreen(m) }\n" +
                        "fun ComposeContentTestRule.showTwice() { showList(); showList() }\n" +
                        "private fun show() = setContent { ListScreen(m) }\n" +
                        "fun showHeader() = setContent { Header(\"ListScreen\") }\n",
            )
        assertEquals(
            setOf(
                Helper("A.kt", "showList", private = false),
                Helper("A.kt", "showTwice", private = false),
                Helper("A.kt", "show", private = true),
            ),
            pagedHelpers(tests.mapValues { codeOf(it.value, blankStrings = true) }, screens),
        )
    }

    /** A function declared at the top level of a test source that shows a paged list. */
    data class Helper(val path: String, val name: String, val private: Boolean)

    companion object {
        private const val EXAMPLE = "ExampleTest.kt"
        private const val TESTING = "Testing.kt"

        /** An abstract class of tests that show a paged list, for a class to extend. */
        private const val WALKS =
            "abstract class Walks {\n" +
                "    protected abstract val compose: ComposeContentTestRule\n\n" +
                "    @Test\n    fun aWalk() = compose.showStations(graph)\n}\n\n"

        /**
         * The pages whose own list is paged, which a whole-app test reaches when it names them.
         * Stations, the start page, shows its paged list only for a search ([SEARCH]), and the
         * pages of alarms only in their sheet of stations, whose tests have the reset by reading.
         */
        val PAGED_PAGES = setOf("History", "StationList", "Session")

        private val PAGING = Regex("""\b(collectAsLazyPagingItems\w*|LazyPagingItems)\b""")
        private val PAGING_CALL = Regex("""\bcollectAsLazyPagingItems\w*\s*\(""")
        private val WHOLE_APP = Regex("""\b(RadioHzApp|MainActivity)\b""")
        private val PAGED_PAGE = Regex("""\bDestination\.(${PAGED_PAGES.joinToString("|")})\b""")
        private val SEARCH = Regex("""\bsearchFor\b""")
        private val RESET = Regex("""\bUiDispatcherReset\s*\(""")
        private val TEST = Regex("""@Test\b""")
        private val ENTRY = Regex("""\bentry<\s*Destination\.(\w+)\s*>""")

        /** A declaration at the start of a line: where a top-level part of a source begins. */
        private val TOP_LEVEL =
            Regex(
                """^((?:(?:private|internal|public|abstract|open|data|sealed|enum|inline|""" +
                    """value|annotation|suspend|operator|infix|const|lateinit)\s+)*)""" +
                    """(fun|class|object|interface|val|var|typealias)\b""",
                RegexOption.MULTILINE,
            )

        /** A function's name, after its type parameters and receiver. */
        private const val FUNCTION = """fun\s+(?:<[^>\n]*>\s*)?(?:[\w.<>?,* ]+?\.)?(\w+)\s*\("""
        private val DECLARED = Regex("""\b$FUNCTION""")
        private val NAME = Regex("""\G(?:$FUNCTION|(?:class|object|interface)\s+(\w+))""")
        private val PRIVATE = Regex("""\bprivate\b""")
        private val ABSTRACT = Regex("""\babstract\b""")

        private fun mainSources() =
            SourceTree.mainSources
                .filter { it.endsWith(".kt") }
                .associateWith { codeOf(SourceTree.read(it), blankStrings = true) }

        private fun testSources() =
            SourceTree.files
                .filter { it.startsWith("app/src/test/") && it.endsWith(".kt") }
                .associateWith { codeOf(SourceTree.read(it), blankStrings = true) }

        /** A test source holding one test class whose body is [body]. */
        private fun testClass(body: String) =
            "@RunWith(AndroidJUnit4::class)\nclass ExampleTest {\n" +
                body.prependIndent("    ") +
                "\n\n    @Test\n    fun aTest() {}\n}\n"

        /** One top-level part of a source: its kind, its name, its modifiers and its text. */
        private data class Part(
            val start: Int,
            val kind: String,
            val name: String?,
            val modifiers: String,
            val text: String,
        ) {
            val private
                get() = PRIVATE.containsMatchIn(modifiers)
        }

        private fun parts(code: String): List<Part> {
            val starts = TOP_LEVEL.findAll(code).toList()
            return starts.mapIndexed { index, match ->
                val end = starts.getOrNull(index + 1)?.range?.first ?: code.length
                val kind = match.groups[2]!!
                val name =
                    NAME.find(code, kind.range.first)?.groups?.let { (it[1] ?: it[2])?.value }
                val text = code.substring(match.range.first, end)
                Part(match.range.first, kind.value, name, match.groupValues[1], text)
            }
        }

        private fun String.names(name: String) =
            Regex("""\b${Regex.escape(name)}\b""").containsMatchIn(this)

        /**
         * The functions declared, not private, at the top level of [main] (path to code without
         * comments or string text) that present a paged list, themselves or through the other
         * top-level functions of their file.
         */
        fun pagedScreens(main: Map<String, String>): Set<String> =
            main.values
                .flatMap { code ->
                    val functions = parts(code).filter { it.kind == "fun" && it.name != null }
                    val paged =
                        functions.filter { PAGING_CALL.containsMatchIn(it.text) }.toMutableSet()
                    do {
                        val more = functions.filter { part ->
                            part !in paged && paged.any { part.text.names(it.name!!) }
                        }
                        paged += more
                    } while (more.isNotEmpty())
                    paged.filter { !it.private }.map { it.name!! }
                }
                .toSet()

        /**
         * The functions declared at the top level of [tests] (path to code without comments or
         * string text) that name paging-compose's presentation, one of [screens] or another such
         * function; a private one is seen only from its own file.
         */
        fun pagedHelpers(tests: Map<String, String>, screens: Set<String>): Set<Helper> {
            val functions = tests.flatMap { (path, code) ->
                parts(code)
                    .filter { it.kind == "fun" && it.name != null }
                    .map { Helper(path, it.name!!, it.private) to it.text }
            }
            val helpers =
                functions
                    .filter { (_, text) -> showsDirectly(text, screens) }
                    .map { it.first }
                    .toMutableSet()
            do {
                val more =
                    functions
                        .filter { (helper, text) ->
                            helper !in helpers &&
                                seen(helpers, helper.path, tests.getValue(helper.path)).any {
                                    text.names(it)
                                }
                        }
                        .map { it.first }
                helpers += more
            } while (more.isNotEmpty())
            return helpers
        }

        /** The pages of [main] (code without comments) whose entry shows one of [screens]. */
        fun pagesShowingAPagedList(main: Map<String, String>, screens: Set<String>): Set<String> =
            main.values
                .flatMap { code ->
                    val entries = ENTRY.findAll(code).toList()
                    entries.mapIndexedNotNull { index, entry ->
                        val end = entries.getOrNull(index + 1)?.range?.first ?: code.length
                        val content = code.substring(entry.range.last, end)
                        entry.groupValues[1].takeIf { screens.any { content.names(it) } }
                    }
                }
                .toSet()

        private fun showsDirectly(text: String, screens: Set<String>) =
            PAGING.containsMatchIn(text) || screens.any { text.names(it) }

        /**
         * The names of [helpers] that [code], the source at [path], calls by name: its own, and the
         * other files' that are not private, unless it declares a function of that name itself,
         * which is the one it calls.
         */
        private fun seen(helpers: Set<Helper>, path: String, code: String): List<String> {
            val declared = DECLARED.findAll(code).map { it.groupValues[1] }.toSet()
            return helpers
                .filter { it.path == path || (!it.private && it.name !in declared) }
                .map { it.name }
        }

        /**
         * Where [code], the text of the test at [path] without comments or string text, has a test
         * class that shows a paged list and does not name `UiDispatcherReset()`. An abstract class
         * is checked in each class of the file that extends it, as part of that class.
         */
        fun unreset(
            path: String,
            code: String,
            screens: Set<String>,
            helpers: Set<Helper>,
        ): List<Violation> {
            val names = seen(helpers, path, code)
            val classes = parts(code).filter { it.kind == "class" || it.kind == "object" }
            val bases = classes.filter { ABSTRACT.containsMatchIn(it.modifiers) }
            return classes
                .filter { it !in bases }
                .map { part ->
                    val header = part.text.substringBefore('{')
                    val extended = bases.filter { base ->
                        base.name?.let { header.names(it) } == true
                    }
                    part to (listOf(part) + extended).joinToString("\n") { it.text }
                }
                .filter { (_, text) -> TEST.containsMatchIn(text) && !RESET.containsMatchIn(text) }
                .filter { (_, text) ->
                    showsDirectly(text, screens) ||
                        names.any { text.names(it) } ||
                        (WHOLE_APP.containsMatchIn(text) &&
                            (PAGED_PAGE.containsMatchIn(text) || SEARCH.containsMatchIn(text)))
                }
                .map { (part, _) -> violationAt(path, code, part.start) }
        }
    }
}
