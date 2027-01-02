package com.celsoazevedo.radiohz.rules

import org.junit.Test

/**
 * The release build leaves out of the APK what would make it differ between two builds of one
 * commit, what F-Droid rejects, and files that nothing in it reads (docs/release.md, Building).
 * Both flavours' releases are one app, and the previews install beside them and each other (Build
 * types). And the JVM tests stop before the CI workflow does, which runs every part of them
 * (docs/testing.md, Running the checks). Each check reads the comment-free text of
 * app/build.gradle.kts and finds the setting in its block; a failure names the line of the block
 * that should hold it.
 */
class BuildRuleTest {
    @Test
    fun theReleaseLeavesOutTheVersionControlInfo() {
        assertNoViolations(
            rule =
                "The release build type must set vcsInfo { include = false }. Otherwise AGP writes " +
                    "META-INF/version-control-info.textproto, which holds the Git revision in a " +
                    "plain clone and an error in a worktree, so one commit gives two APKs.",
            fix = "In android { buildTypes { release { ... } } }, add vcsInfo { include = false }.",
            violations = versionControlInfo(BUILD_FILE, SourceTree.code(BUILD_FILE)),
        )
    }

    @Test
    fun theDependencyBlockIsLeftOut() {
        assertNoViolations(
            rule =
                "android { dependenciesInfo { ... } } must set includeInApk = false and " +
                    "includeInBundle = false: F-Droid rejects the dependency block that Google " +
                    "encrypts into APKs and bundles.",
            fix =
                "In android { ... }, write dependenciesInfo { includeInApk = false; " +
                    "includeInBundle = false }.",
            violations = dependencyBlock(BUILD_FILE, SourceTree.code(BUILD_FILE)),
        )
    }

    @Test
    fun theReleaseLeavesOutFilesNothingReads() {
        assertNoViolations(
            rule =
                "The release variant must exclude from its APK the files nothing in it reads: " +
                    UNREAD.joinToString { "${it.kind}.excludes \"${it.pattern}\"" } +
                    ".",
            fix =
                "In androidComponents { onVariants(selector().withBuildType(\"release\")) { ... } " +
                    "}, add variant.packaging.<kind>.excludes.add(\"<pattern>\") for each.",
            violations = unreadFiles(BUILD_FILE, SourceTree.code(BUILD_FILE)),
        )
    }

    @Test
    fun theReleaseKeepsTheNamesOfExceptions() {
        assertNoViolations(
            rule =
                "The release build type must take $R8_RULES, which must hold " +
                    "\"$KEEP_EXCEPTION_NAMES\": the debug log says what failed by its " +
                    "exception's class, which R8 would rename.",
            fix =
                "In android { buildTypes { release { ... } } }, add \"proguard-rules.pro\" to " +
                    "proguardFiles(...), and the rule to $R8_RULES.",
            violations =
                rulesFile(BUILD_FILE, SourceTree.code(BUILD_FILE)) +
                    exceptionNames(R8_RULES, SourceTree.read(R8_RULES)),
        )
    }

    @Test
    fun thePreviewInstallsBesideTheRelease() {
        assertNoViolations(
            rule =
                "The preview build type must be built as the release is, under the app ID suffix " +
                    "\".preview\" and with the debug key, so that it installs beside the release " +
                    "and each preview updates the last; the release takes neither a suffix nor a " +
                    "signing configuration, so that its APK stays the one F-Droid reproduces.",
            fix =
                "In android { buildTypes { create(\"preview\") { ... } } }, write " +
                    "initWith(getByName(\"release\")), applicationIdSuffix = \".preview\" and " +
                    "signingConfig = signingConfigs.getByName(\"debug\"); in release { ... }, set " +
                    "no applicationIdSuffix, versionNameSuffix or signingConfig.",
            violations = previewBuild(BUILD_FILE, SourceTree.code(BUILD_FILE)),
        )
    }

    @Test
    fun theFlavoursAreOneApp() {
        assertNoViolations(
            rule =
                "The product flavours must not change the app ID, the version or the signing " +
                    "configuration: both versions' releases are one app, under one app ID and " +
                    "key, so that one installs over the other.",
            fix =
                "In android { productFlavors { ... } }, set no applicationId, " +
                    "applicationIdSuffix, versionCode, versionName, versionNameSuffix or " +
                    "signingConfig. Give the play preview its app ID in androidComponents instead.",
            violations = flavourIdentity(BUILD_FILE, SourceTree.code(BUILD_FILE)),
        )
    }

    @Test
    fun thePlayPreviewInstallsBesideTheFossPreview() {
        val names =
            mapOf(PREVIEW_NAME to "RadioHz Preview", PLAY_PREVIEW_NAME to "RadioHz Play Preview")
        assertNoViolations(
            rule =
                "The play flavour's preview must have the app ID " +
                    "<app ID>.play.preview, set in androidComponents, and each preview its own " +
                    "name ($names), so that both previews install side by side and can be told " +
                    "apart.",
            fix =
                "In androidComponents { ... }, write onVariants(selector().withFlavor(\"cast\" " +
                    "to \"play\").withBuildType(\"preview\")) { variant -> variant.applicationId" +
                    ".set(\"\${android.defaultConfig.applicationId}.play.preview\") }, and give " +
                    "app_name in each file its name.",
            violations =
                playPreviewId(BUILD_FILE, SourceTree.code(BUILD_FILE)) +
                    names.mapNotNull { (path, name) -> appName(path, SourceTree.read(path), name) },
        )
    }

    @Test
    fun theTestsStopBeforeTheWorkflowDoes() {
        val limit = workflowMinutes(SourceTree.read(WORKFLOW))
        assertNoViolations(
            rule =
                "The JVM tests' task must stop at least $MINUTES_AROUND_TESTS minutes before " +
                    "the CI workflow's $limit ($WORKFLOW), so that a test that never ends fails " +
                    "by name instead of holding the build until the workflow is stopped.",
            fix =
                "In tasks.withType<Test>().configureEach { ... }, set timeout = " +
                    "Duration.ofMinutes(n) with n at most ${limit - MINUTES_AROUND_TESTS}, and " +
                    "set it nowhere else, as docs/testing.md says.",
            violations = testTimeout(BUILD_FILE, SourceTree.code(BUILD_FILE), limit),
        )
    }

    @Test
    fun theWorkflowRunsEveryPartOfTheTests() {
        assertNoViolations(
            rule =
                "The CI workflow's check job must run check, leaving out the FOSS version's JVM " +
                    "tests alone, and its tests job every part of those: tests left out would " +
                    "never fail.",
            fix =
                "In $WORKFLOW, give the check job the command ./gradlew check -x " +
                    "testFossDebugUnitTest, and the tests job the matrix part: [1, ..., n] and " +
                    "the command ./gradlew testFossDebugUnitTest -PtestPart=\${{ matrix.part }}/n.",
            violations = testParts(WORKFLOW, SourceTree.read(WORKFLOW)),
        )
    }

    @Test
    fun dataStoreStaysSingleProcess() {
        assertNoViolations(
            rule =
                "Main code must not use DataStore's multi-process store: the release APK leaves " +
                    "out its native library, libdatastore_shared_counter.so, so the store would " +
                    "fail to load it.",
            fix =
                "Use PreferenceDataStoreFactory.create, as data/DataGraph.kt does, or remove the " +
                    "jniLibs exclusion from app/build.gradle.kts and docs/release.md.",
            violations =
                SourceTree.mainSources.flatMap { multiProcessStores(it, SourceTree.code(it)) },
        )
    }

    /** A file the release APK leaves out: the packaging [kind] and its exclusion [pattern]. */
    data class Exclusion(val kind: String, val pattern: String)

    companion object {
        const val BUILD_FILE = "app/build.gradle.kts"
        const val R8_RULES = "app/proguard-rules.pro"
        const val KEEP_EXCEPTION_NAMES = "-keepnames class * extends java.lang.Throwable"
        const val WORKFLOW = ".github/workflows/ci.yml"
        const val PREVIEW_NAME = "app/src/preview/res/values/strings.xml"
        const val PLAY_PREVIEW_NAME = "app/src/playPreview/res/values/strings.xml"

        val UNREAD =
            listOf(
                Exclusion("resources", "/DebugProbesKt.bin"),
                Exclusion("resources", "/kotlin/**.kotlin_builtins"),
                Exclusion("jniLibs", "**/libdatastore_shared_counter.so"),
            )

        /** Where [code], a comment-free build file at [path], fails to leave out the VCS info. */
        fun versionControlInfo(path: String, code: String): List<Violation> {
            val buildTypes =
                block(code, "android", 0 until code.length)?.let { block(code, "buildTypes", it) }
                    ?: return listOf(Violation(path, 1, code.lineSequence().first()))
            val release =
                block(code, "release", buildTypes)
                    ?: return listOf(at(path, code, buildTypes.first))
            val ok = VCS_INFO_OFF.containsMatchIn(code.substring(release.first, release.last + 1))
            return if (ok) emptyList() else listOf(at(path, code, release.first))
        }

        /** Where [code], a comment-free build file at [path], builds a release without R8_RULES. */
        fun rulesFile(path: String, code: String): List<Violation> {
            val release =
                block(code, "android", 0 until code.length)
                    ?.let { block(code, "buildTypes", it) }
                    ?.let { block(code, "release", it) }
                    ?: return listOf(Violation(path, 1, code.lineSequence().first()))
            val ok = R8_RULES_TAKEN.containsMatchIn(code.substring(release.first, release.last + 1))
            return if (ok) emptyList() else listOf(at(path, code, release.first))
        }

        /** Where [rules], R8's rules at [path], let it rename exception classes. */
        fun exceptionNames(path: String, rules: String): List<Violation> =
            if (rules.lines().any { it.trim() == KEEP_EXCEPTION_NAMES }) emptyList()
            else listOf(Violation(path, 1, rules.lineSequence().first()))

        /** Where [code], a comment-free build file at [path], keeps the dependency block. */
        fun dependencyBlock(path: String, code: String): List<Violation> {
            val info =
                block(code, "android", 0 until code.length)?.let {
                    block(code, "dependenciesInfo", it)
                } ?: return listOf(Violation(path, 1, code.lineSequence().first()))
            val body = code.substring(info.first, info.last + 1)
            val ok =
                listOf("includeInApk", "includeInBundle").all {
                    Regex("""\b$it\s*=\s*false\b""").containsMatchIn(body)
                }
            return if (ok) emptyList() else listOf(at(path, code, info.first))
        }

        /** Where [code], a comment-free build file at [path], ships a file nothing reads. */
        fun unreadFiles(path: String, code: String): List<Violation> {
            val components =
                block(code, "androidComponents", 0 until code.length)
                    ?: return listOf(Violation(path, 1, code.lineSequence().first()))
            val release =
                RELEASE_VARIANTS.find(code.substring(components.first, components.last + 1))?.let {
                    body(code, components.first + it.range.last)
                } ?: return listOf(at(path, code, components.first))
            val text = code.substring(release.first, release.last + 1)
            val ok = UNREAD.all {
                Regex(
                        """\bpackaging\s*\.\s*${it.kind}\s*\.\s*excludes\s*\.\s*add\s*\(\s*"""" +
                            Regex.escape(it.pattern) +
                            """"\s*\)""",
                    )
                    .containsMatchIn(text)
            }
            return if (ok) emptyList() else listOf(at(path, code, release.first))
        }

        /**
         * Where [code], a comment-free build file at [path], builds a preview that would not
         * install beside the release, or gives the release a preview's settings.
         */
        fun previewBuild(path: String, code: String): List<Violation> {
            val buildTypes =
                block(code, "android", 0 until code.length)?.let { block(code, "buildTypes", it) }
                    ?: return listOf(Violation(path, 1, code.lineSequence().first()))
            val preview =
                PREVIEW_TYPE.find(code.substring(buildTypes.first, buildTypes.last + 1))?.let {
                    body(code, buildTypes.first + it.range.last)
                } ?: return listOf(at(path, code, buildTypes.first))
            val previewText = code.substring(preview.first, preview.last + 1)
            val previewOk = PREVIEW_SETTINGS.all { it.containsMatchIn(previewText) }
            val release = block(code, "release", buildTypes)
            val releaseOk =
                release == null ||
                    !PREVIEW_ONLY.containsMatchIn(code.substring(release.first, release.last + 1))
            return listOfNotNull(
                if (previewOk) null else at(path, code, preview.first),
                if (releaseOk) null else at(path, code, release.first),
            )
        }

        /**
         * Where [code], a comment-free build file at [path], has no product flavours, or a flavour
         * that changes the app ID, the version or the signing configuration.
         */
        fun flavourIdentity(path: String, code: String): List<Violation> {
            val flavours =
                block(code, "android", 0 until code.length)?.let {
                    block(code, "productFlavors", it)
                } ?: return listOf(Violation(path, 1, code.lineSequence().first()))
            return FLAVOUR_IDENTITY.findAll(code.substring(flavours.first, flavours.last + 1))
                .map { violationAt(path, code, flavours.first + it.range.first) }
                .toList()
        }

        /**
         * Where [code], a comment-free build file at [path], does not give the play flavour's
         * preview the app ID <app ID>.play.preview in androidComponents.
         */
        fun playPreviewId(path: String, code: String): List<Violation> {
            val components =
                block(code, "androidComponents", 0 until code.length)
                    ?: return listOf(Violation(path, 1, code.lineSequence().first()))
            val preview =
                PLAY_PREVIEW_VARIANTS.find(code.substring(components.first, components.last + 1))
                    ?.let { body(code, components.first + it.range.last) }
                    ?: return listOf(at(path, code, components.first))
            val ok =
                PLAY_PREVIEW_ID.containsMatchIn(code.substring(preview.first, preview.last + 1))
            return if (ok) emptyList() else listOf(at(path, code, preview.first))
        }

        /** Where [xml], the resources file at [path], does not name the app [name]. */
        fun appName(path: String, xml: String, name: String): Violation? {
            val line =
                xml.lines().indexOfFirst { "name=\"app_name\"" in it }.takeIf { it >= 0 }
                    ?: return Violation(path, 1, xml.lineSequence().first())
            return if (">$name<" in xml.lines()[line]) null
            else Violation(path, line + 1, xml.lines()[line])
        }

        /**
         * Where [code], a comment-free build file at [path], lets the test tasks run too long for a
         * workflow whose jobs stop after [workflowMinutes]: `tasks.withType<Test>().configureEach {
         * ... }` sets no time-out of at most [workflowMinutes] less [MINUTES_AROUND_TESTS], or
         * `timeout` is named anywhere in the file other than to set it, in full, to a plain
         * `Duration.ofMinutes(n)` or `Duration.ofHours(n)` of at most that.
         */
        fun testTimeout(path: String, code: String, workflowMinutes: Int): List<Violation> {
            val tests =
                TEST_TASKS.find(code)?.let { body(code, it.range.last) }
                    ?: return listOf(Violation(path, 1, code.lineSequence().first()))
            val limit = workflowMinutes - MINUTES_AROUND_TESTS
            val (good, bad) =
                TIMEOUT_NAMED.findAll(code)
                    .map { it.range.first }
                    .partition { at ->
                        val set = TEST_TIMEOUT.matchAt(code, at) ?: return@partition false
                        // One of the two forms' unit and count.
                        val (unit, count) = set.groupValues.drop(1).filter { it.isNotEmpty() }
                        count.toLong() * (if (unit == "Hours") 60 else 1) <= limit
                    }
            val missing =
                if ((good + bad).any { it in tests }) emptyList()
                else listOf(at(path, code, tests.first))
            return missing + bad.sorted().map { violationAt(path, code, it) }
        }

        /** The shortest timeout-minutes of a job in [workflow], the text of a GitHub workflow. */
        fun workflowMinutes(workflow: String): Int =
            checkNotNull(
                WORKFLOW_TIMEOUT.findAll(workflow).minOfOrNull { it.groupValues[1].toInt() },
            ) {
                "The workflow sets no timeout-minutes"
            }

        /**
         * Where [workflow], the text of the GitHub workflow at [path], does not run every JVM test.
         * One command runs check, and with it Google Play's tests; the only task any command leaves
         * out is the FOSS version's tests; and the matrix names each part of those, from 1 to the
         * number their command divides them into.
         */
        fun testParts(path: String, workflow: String): List<Violation> {
            val command = TESTS_COMMAND.find(workflow)
            val parts = command?.groupValues?.get(1)?.toInt() ?: 0
            val matrix = "matrix:\n        part: ${(1..parts).toList()}\n"
            val places = buildList {
                if (command == null || matrix !in workflow) add(command?.range?.first ?: 0)
                if (!CHECK_COMMAND.containsMatchIn(workflow)) add(0)
                LEFT_OUT.findAll(workflow)
                    .filter { it.groupValues[1] != "testFossDebugUnitTest" }
                    .forEach { add(it.range.first) }
            }
            return places.distinct().map { violationAt(path, workflow, it) }
        }

        /** Where [code], the comment-free text of [path], uses a multi-process DataStore. */
        fun multiProcessStores(path: String, code: String): List<Violation> =
            MULTI_PROCESS.findAll(code).map { violationAt(path, code, it.range.first) }.toList()

        private val VCS_INFO_OFF =
            Regex("""\bvcsInfo\s*(\{\s*include\s*=\s*false\s*}|\.\s*include\s*=\s*false\b)""")

        private val R8_RULES_TAKEN = Regex("""\bproguardFiles\s*\([^;{}]*"proguard-rules\.pro"""")

        private val RELEASE_VARIANTS =
            Regex(
                """\bonVariants\s*\(\s*selector\s*\(\s*\)\s*\.\s*""" +
                    """withBuildType\s*\(\s*"release"\s*\)\s*\)\s*\{""",
            )

        private val PREVIEW_TYPE = Regex("""\bcreate\s*\(\s*"preview"\s*\)\s*\{""")

        private val PREVIEW_SETTINGS =
            listOf(
                Regex("""\binitWith\s*\(\s*getByName\s*\(\s*"release"\s*\)\s*\)"""),
                Regex("""\bapplicationIdSuffix\s*=\s*"\.preview""""),
                Regex(
                    """\bsigningConfig\s*=\s*signingConfigs\s*\.\s*getByName\s*\(\s*"debug"\s*\)""",
                ),
            )

        private val FLAVOUR_IDENTITY =
            Regex(
                """\b(applicationId|applicationIdSuffix|versionCode|versionName|versionNameSuffix|""" +
                    """signingConfig)\b""",
            )

        private val PLAY_PREVIEW_VARIANTS =
            Regex(
                """\bonVariants\s*\(\s*selector\s*\(\s*\)\s*\.\s*withFlavor\s*\(\s*"cast"\s*""" +
                    """to\s*"play"\s*\)\s*\.\s*withBuildType\s*\(\s*"preview"\s*\)\s*\)\s*\{""",
            )

        private val PLAY_PREVIEW_ID =
            Regex(
                """\bapplicationId\s*\.\s*set\s*\(\s*"\$\{android\.defaultConfig\.applicationId}""" +
                    """\.play\.preview"\s*\)""",
            )

        private val PREVIEW_ONLY =
            Regex("""\b(applicationIdSuffix|versionNameSuffix|signingConfig)\b""")

        private val TEST_TASKS =
            Regex("""\btasks\s*\.\s*withType\s*<\s*Test\s*>\s*\(\s*\)\s*\.\s*configureEach\s*\{""")

        /**
         * The minutes a CI job needs besides the JVM tests' task: up to 10.5 before it (compiling,
         * with nothing cached), then Gradle stopping the task and the job keeping its reports
         * (docs/testing.md, Running the checks).
         */
        const val MINUTES_AROUND_TESTS = 15

        private val TIMEOUT_NAMED = Regex("""\btimeout\b""")

        /** The duration's unit and count. */
        private const val DURATION =
            """(?:java\s*\.\s*time\s*\.\s*)?Duration\s*\.\s*of(Minutes|Hours)\s*\(\s*(\d+)L?\s*\)"""

        /**
         * The end of the value: on its line, nothing follows but a semicolon or a closing brace,
         * and the next line does not go on with a call or a safe call.
         */
        private const val VALUE_END = """(?![ \t]*[^\s;}])(?!\s*[.?])"""

        private val TEST_TIMEOUT =
            Regex("""timeout\s*(?:=\s*$DURATION|\.\s*set\s*\(\s*$DURATION\s*\))$VALUE_END""")

        private val WORKFLOW_TIMEOUT =
            Regex("""^\s*timeout-minutes:\s*(\d+)\s*$""", RegexOption.MULTILINE)

        private val TESTS_COMMAND =
            Regex(
                """^ +\./gradlew testFossDebugUnitTest -PtestPart=\$\{\{ matrix\.part }}/(\d+)$""",
                RegexOption.MULTILINE,
            )

        private val CHECK_COMMAND = Regex("""^ +\./gradlew check(?=\s)""", RegexOption.MULTILINE)

        /** A task a command leaves out, in either form of Gradle's option. */
        private val LEFT_OUT = Regex("""(?<=\s)(?:-x|--exclude-task)[ =]*(\S+)""")

        private val MULTI_PROCESS =
            Regex("""\b(MultiProcessDataStoreFactory|createMultiProcessCoordinator)\b""")

        /**
         * The body of the first block `name { ... }` that starts within [range] of [code], from its
         * first character to the character before its closing brace, or null if none.
         */
        private fun block(code: String, name: String, range: IntRange): IntRange? =
            Regex("""(?<![\w.])$name\s*\{""")
                .find(code.substring(range.first, range.last + 1))
                ?.let { body(code, range.first + it.range.last) }

        /** The body of the block whose opening brace is at [open] in [code]. */
        private fun body(code: String, open: Int): IntRange {
            var depth = 0
            for (i in open until code.length) {
                when (code[i]) {
                    '{' -> depth++
                    '}' -> if (--depth == 0) return open + 1 until i
                }
            }
            return open + 1 until code.length
        }

        /** The violation at the line that holds [offset], the start of a block's body. */
        private fun at(path: String, code: String, offset: Int): Violation =
            violationAt(path, code, maxOf(offset - 1, 0))
    }
}
