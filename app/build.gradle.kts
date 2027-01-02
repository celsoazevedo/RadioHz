import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.HasUnitTest
import java.time.Duration

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.licensee)
    alias(libs.plugins.kover)
    alias(libs.plugins.ktfmt)
}

android {
    namespace = "com.celsoazevedo.radiohz"
    // The Compose 1.13 libraries require compileSdk 37.1 or later; 37.2 is the newest stable
    // platform.
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        // The only place the application ID is set. It can never change (docs/release.md, App ID).
        applicationId = "com.celsoazevedo.radiohz"
        minSdk = 29
        targetSdk = 37
        versionCode = 11
        versionName = "0.8.1"
        // Starts the whole app against local servers (docs/testing.md, whole-app emulator tests).
        testInstrumentationRunner = "com.celsoazevedo.radiohz.testing.RadioHzTestRunner"
        // The orchestrator clears the app's data after each test: database, settings, files.
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
    }

    // The emulator tests use the same tone fixtures and saved radio-browser responses as the JVM
    // tests, from the test APK's assets.
    sourceSets.named("androidTest") {
        assets.directories.add("src/test/resources/recording")
        assets.directories.add("src/test/resources/radio-browser")
    }

    // Two versions of one app, which differ only in how they cast to a Chromecast: foss with the
    // app's own client (GitHub and F-Droid), play with Google's Cast library (Google Play, and
    // GitHub). Their releases share the app ID, version and name, so that one installs over the
    // other; only their previews differ, in androidComponents below (docs/release.md, Build types).
    flavorDimensions += "cast"
    productFlavors {
        create("foss") { dimension = "cast" }
        create("play") { dimension = "cast" }
    }

    buildTypes {
        // The pseudo-locales en-XA (long, accented text) and ar-XB (right to left), for checking
        // that layouts take translations. Both are listed as translations in the generated locale
        // configuration, so ar-XB lays the app out right to left as such a translation does.
        debug { isPseudoLocalesEnabled = true }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // AGP's META-INF/version-control-info.textproto holds the Git revision in a plain
            // clone and an error in a worktree. Left out, the APK's bytes do not depend on how
            // the source was checked out, so a build can be reproduced.
            vcsInfo { include = false }
        }
        // A test build that installs beside the release: built as the release is, under its own
        // app ID and launcher name (src/preview/res; the play flavour's in androidComponents below
        // and src/playPreview/res), and signed with this machine's debug key, so that each preview
        // updates the last (docs/release.md, Build types).
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // BuildConfig gives the debug log its flavour and build type (ui/settings/AboutViewModel.kt).
    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Lists the app's languages for Android's per-app language setting, from the res/values-*
    // folders; res/resources.properties names the language of res/values (en-GB). The app's layout
    // direction is the direction of the language of these it is shown in (ui/MainActivity.kt).
    androidResources { generateLocaleConfig = true }

    // F-Droid rejects the dependency block that Google encrypts into APKs and bundles.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Lint errors fail check, a missing translation among them (docs/text.md, Translation);
    // warnings are reported in app/build/reports/lint-results-<flavour>Debug.html.
    lint {
        abortOnError = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Each emulator test runs in a process of its own, so each starts the app afresh.
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }
}

kotlin { compilerOptions { allWarningsAsErrors = true } }

// check runs both flavours' JVM tests, and AGP's lint task lints only one variant, so check lints
// both flavours' debug builds itself (docs/testing.md, Running the checks). The comparison of the
// two flavours' libraries is SharedLibraryVersions, below.
tasks.named("check") { dependsOn("lintFossDebug", "lintPlayDebug", "checkSharedLibraryVersions") }

// The model types are immutable; telling Compose so lets list rows skip recomposition.
composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    // The compiler's reports on which composables skip and which classes are stable, off by
    // default: ./gradlew compileFossReleaseKotlin --rerun -PcomposeReports writes them to
    // build/compose-reports.
    if (providers.gradleProperty("composeReports").isPresent) {
        reportsDestination = layout.buildDirectory.dir("compose-reports")
        metricsDestination = layout.buildDirectory.dir("compose-reports")
    }
}

room { schemaDirectory("$projectDir/schemas") }

ktfmt { kotlinLangStyle() }

// Coverage report, not part of check: ./gradlew koverHtmlReportFossDebug. Instrumentation slows
// the tests by about 40%, so it is on only when a Kover task is requested.
kover {
    currentProject {
        instrumentation {
            disabledForAll =
                gradle.startParameter.taskNames.none { it.contains("kover", ignoreCase = true) }
        }
    }
    // Kover's verification, which sets no rules, would add a compilation of every build type to
    // check, the preview's among them.
    reports { total { verify { onCheck = false } } }
}

// Baselines are committed, one set for both flavours. check verifies what each flavour's tests draw
// against them; recordRoborazziFossDebug rewrites them.
roborazzi { outputDir = layout.projectDirectory.dir("src/test/screenshots") }

// Checks the licences of what ships in the APK (test dependencies do not ship). Only permissive
// licences, and MPL-2.0, may be allowed, so that the app stays under MIT: a licence whose terms
// reach the whole app would bind it. To be added when a dependency needs them: MIT, BSD-2-Clause,
// ISC, Zlib, MPL-2.0, Unicode-3.0. Not allowed: any GPL, LGPL or AGPL, EPL-1.0, EPL-2.0, CDDL-1.0,
// JSON. The check sees only the licences the libraries' metadata gives. Parts
// of libraries under licences of their own (OkHttp's Public Suffix List under MPL-2.0 and its
// Unicode data under Unicode-3.0, the standard library's ThreeTenBP code under BSD-3-Clause) are
// notices, in ui/settings/LicencesViewModel.kt (docs/release.md, what a release carries).
licensee {
    allow("Apache-2.0")
    // The protobuf runtime bundled in datastore-preferences-external-protobuf.
    allow("BSD-3-Clause")
    // Google's Cast library and the Google Play services libraries it brings, under Google's own
    // terms, which only the play flavour may ship. Licensee has one configuration for every
    // variant, so this allows them in foss too: FossLibrariesTest fails when foss ships any of
    // them, any Firebase library, or anything under these terms. About links to the terms, which
    // the app cannot carry as a text (docs/release.md, what a release carries).
    allowUrl("https://developer.android.com/studio/terms.html") {
        because("Google's Cast library, in the play flavour only")
    }
    // Ships the list of libraries and their licences in the APK, as the asset
    // app/cash/licensee/artifacts.json, for the About page's open-source licences.
    bundleAndroidAsset = true
}

// Robolectric's Android SDK jars, resolved (and so verified) by Gradle rather than downloaded by
// Robolectric while the tests run. robolectric-deps.properties tells Robolectric where they are.
// Tests may use only these API levels: 36 by default (robolectric.properties), 29 with
// @Config(sdk = [29]), and 30 and 31, either side of the wallpaper colours' threshold. The jars are
// versions of one artefact, so each has its own configuration: in a shared one, Gradle would keep
// only the newest.
val robolectricSdkFiles =
    mapOf(
            36 to libs.robolectric.android.all.api36,
            29 to libs.robolectric.android.all.api29,
            30 to libs.robolectric.android.all.api30,
            31 to libs.robolectric.android.all.api31,
        )
        .map { (level, jar) ->
            val scope =
                configurations.dependencyScope("robolectricSdk$level") {
                    dependencies.addLater(jar)
                }
            configurations.resolvable("robolectricSdk${level}Files") {
                extendsFrom(scope.get())
                isTransitive = false
            }
        }
val robolectricDeps =
    tasks.register("writeRobolectricDeps") {
        val artifacts = robolectricSdkFiles.map { files ->
            files.flatMap { it.incoming.artifacts.resolvedArtifacts }
        }
        val output = layout.buildDirectory.file("robolectric/robolectric-deps.properties")
        // The file names each jar by its absolute path, so it is written again when the jars
        // move, as they do with another Gradle user home (RobolectricJarsTest).
        inputs.files(robolectricSdkFiles).withPathSensitivity(PathSensitivity.ABSOLUTE)
        outputs.file(output)
        doLast {
            output
                .get()
                .asFile
                .writeText(
                    artifacts
                        .flatMap { it.get() }
                        .joinToString("\n", postfix = "\n") {
                            // Keys are group:artifact:version; a properties file needs the colons
                            // escaped.
                            val key = it.id.componentIdentifier.displayName.replace(":", "\\:")
                            "$key=${it.file.invariantSeparatorsPath}"
                        },
                )
        }
    }

// Each flavour's release merged manifest, libraries' components included, by flavour, which
// SecurityRuleTest reads in that flavour's tests: what ships is what other apps can reach.
val releaseManifests = mutableMapOf<String, Provider<RegularFile>>()

/**
 * Fails when a library that both flavours ship has another version in each. Google Play's JVM tests
 * run only where the two can differ (play-tests.txt), which is safe only while the libraries under
 * the shared code are the same in both (docs/testing.md, Google Play's JVM tests).
 */
abstract class SharedLibraryVersions : DefaultTask() {
    /** The version of each library the flavour's release ships, by group:name. */
    @get:Input abstract val foss: MapProperty<String, String>

    @get:Input abstract val play: MapProperty<String, String>

    @TaskAction
    fun compare() {
        val inPlay = play.get()
        val shared = foss.get().filterKeys { it in inPlay }
        check(shared.isNotEmpty()) { "The two versions share no library: nothing was compared." }
        val different = shared.filter { (name, version) -> inPlay[name] != version }
        check(different.isEmpty()) {
            "Libraries that have one version in FOSS and another in Google Play, whose JVM tests " +
                "run only where the two can differ. Give both the same version, as by a " +
                "constraint in app/build.gradle.kts:\n" +
                different.entries.joinToString("\n") { (name, version) ->
                    "  $name: $version in FOSS, ${inPlay[name]} in Google Play"
                }
        }
    }
}

val sharedLibraryVersions =
    tasks.register<SharedLibraryVersions>("checkSharedLibraryVersions") {
        description = "Checks that the libraries both flavours ship have one version."
        group = "verification"
    }

/**
 * The key and certificate of the emulator tests' local radio-browser, which the app reaches over
 * HTTPS only. Made with the JDK's keytool, as TestTls makes one for the JVM tests, at build time
 * because a phone has no keytool; never committed. The certificate is self-signed and valid for
 * [names]; only the tests' API client trusts it. The legacy PKCS12 algorithms are ones Android 10
 * can read.
 */
abstract class EmulatorTestCertificate : DefaultTask() {
    @get:Input abstract val names: ListProperty<String>

    @get:OutputDirectory abstract val folder: DirectoryProperty

    @get:Inject abstract val exec: ExecOperations

    @TaskAction
    fun make() {
        val store = folder.file("test-certificate.p12").get().asFile
        store.delete()
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val subjectNames = names.get().joinToString(",") { "dns:$it" }
        exec.exec {
            commandLine(
                keytool,
                "-J-Dkeystore.pkcs12.legacy",
                "-genkeypair",
                "-alias",
                "test",
                "-keyalg",
                "EC",
                "-groupname",
                "secp256r1",
                "-dname",
                "CN=localhost",
                "-ext",
                "SAN=$subjectNames",
                "-validity",
                "3650",
                "-storetype",
                "PKCS12",
                "-keystore",
                store.path,
                "-storepass",
                "password",
            )
        }
    }
}

val emulatorTestCertificate =
    tasks.register<EmulatorTestCertificate>("emulatorTestCertificate") {
        // The radio-browser server name the emulator tests' discovery finds (LocalNetwork.kt).
        names.set(listOf("localhost", "de1.api.radio-browser.info"))
        folder.set(layout.buildDirectory.dir("generated/emulatorTestCertificate"))
    }

/**
 * The app's own licence, the repository's LICENSE file, as the asset licences/MIT.txt, for About
 * (docs/features/settings-and-menu.md, a licence's text): the text the app carries is the
 * repository's, with no second copy to keep in step. The libraries' licence texts are in
 * src/main/assets/licences.
 */
abstract class AppLicenceText : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val licence: RegularFileProperty

    @get:OutputDirectory abstract val folder: DirectoryProperty

    @TaskAction
    fun copy() {
        // Emptied first, so a text the app no longer carries does not stay among its assets.
        folder.get().asFile.deleteRecursively()
        val text = folder.file("licences/MIT.txt").get().asFile
        licence.get().asFile.copyTo(text, overwrite = true)
    }
}

val appLicenceText =
    tasks.register<AppLicenceText>("appLicenceText") {
        licence.set(rootProject.layout.projectDirectory.file("LICENSE"))
        folder.set(layout.buildDirectory.dir("generated/appLicenceText"))
    }

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        releaseManifests[variant.flavorName!!] =
            variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
        val libraries = provider {
            variant.runtimeConfiguration.incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .associate { "${it.group}:${it.module}" to it.version }
        }
        sharedLibraryVersions.configure {
            (if (variant.flavorName == "play") play else foss).set(libraries)
        }
        // Files that nothing in the shrunk release reads. The debug build keeps them, for tools.
        // kotlinx-coroutines' debug agent alone reads this, through JVM instrumentation, which
        // Android does not have.
        variant.packaging.resources.excludes.add("/DebugProbesKt.bin")
        // Kotlin's built-in types, which only kotlin-reflect reads; the app does not ship it.
        variant.packaging.resources.excludes.add("/kotlin/**.kotlin_builtins")
        // DataStore loads this only for a multi-process store; the app's store is single-process
        // (data/DataGraph.kt), and BuildRuleTest keeps it so.
        variant.packaging.jniLibs.excludes.add("**/libdatastore_shared_counter.so")
    }
    // The play flavour's preview has an app ID of its own, so that both versions' previews install
    // side by side, and beside the release (docs/release.md, Build types).
    onVariants(selector().withFlavor("cast" to "play").withBuildType("preview")) { variant ->
        variant.applicationId.set("${android.defaultConfig.applicationId}.play.preview")
    }
    // Each flavour's tests read that flavour's release manifest (SecurityRuleTest).
    onVariants(selector().withBuildType("debug")) { variant ->
        val flavour = variant.flavorName!!
        (variant as HasUnitTest).unitTest?.configureTestTask { test ->
            val manifest = provider { releaseManifests.getValue(flavour) }.flatMap { it }
            test.inputs
                .file(manifest)
                .withPathSensitivity(PathSensitivity.NONE)
                .withPropertyName("releaseManifest")
            val path = manifest.map { it.asFile.absolutePath }
            test.jvmArgumentProviders.add(
                CommandLineArgumentProvider { listOf("-Dradiohz.releaseManifest=${path.get()}") },
            )
            // Google Play's tests run only the classes play-tests.txt names; -PallPlayTests runs
            // every class (docs/testing.md, Google Play's JVM tests).
            if (flavour == "play" && !providers.gradleProperty("allPlayTests").isPresent) {
                val list = layout.projectDirectory.file("play-tests.txt")
                val names =
                    providers
                        .fileContents(list)
                        .asText
                        .get()
                        .lines()
                        .filter { it.isNotBlank() && !it.startsWith("#") }
                        .toSet()
                test.exclude { file ->
                    val topClass = file.path.removeSuffix(".class").substringBefore('$')
                    !file.isDirectory && topClass.replace('/', '.') !in names
                }
                test.doFirst {
                    logger.lifecycle(
                        "Running only the ${names.size} test classes in app/play-tests.txt; " +
                            "-PallPlayTests runs every class.",
                    )
                }
            }
        }
    }
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(appLicenceText, AppLicenceText::folder)
        variant.androidTest
            ?.sources
            ?.assets
            ?.addGeneratedSourceDirectory(emulatorTestCertificate, EmulatorTestCertificate::folder)
    }
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
    // Test JVMs side by side, a quarter of the cores: 4 on a Mac of 16, 1 on CI's runner of 3. Each
    // uses up to about 5 GB, its 2 GB heap included, so more would crowd out other builds.
    // org.gradle.workers.max also caps them. Why: docs/testing.md, Running the checks.
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceAtLeast(1)
    // Neither JUnit nor Gradle limits a test's time, so a test that never ends would hold the
    // build until CI stops it at 100 minutes. Past this, Gradle stops the task and fails it by name
    // ("Timeout has been exceeded"). Why 75 minutes: docs/testing.md, Running the checks.
    timeout = Duration.ofMinutes(75)
    // -PtestPart=1/3 runs the first third of the test classes, and 2/3 and 3/3 the others: CI gives
    // each a runner of its own. A class is in one part alone, by its path, with the classes nested
    // in it.
    providers.gradleProperty("testPart").orNull?.let { testPart ->
        val (part, parts) = testPart.split("/").map(String::toInt)
        require(part in 1..parts) { "No such part of the tests: $testPart" }
        exclude { file ->
            val topClass = file.path.removeSuffix(".class").substringBefore('$')
            !file.isDirectory && Math.floorMod(topClass.hashCode(), parts) != part - 1
        }
    }
    // Robolectric loads its native graphics library; JDK 24 and later warn unless this is allowed.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    inputs.files(robolectricDeps).withPathSensitivity(PathSensitivity.NONE)
    val depsFile = robolectricDeps.map { it.outputs.files.singleFile.absolutePath }
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf("-Drobolectric-deps.properties=${depsFile.get()}")
        },
    )
    // Renders shadows and elevation in screenshots as a device would.
    systemProperty("robolectric.pixelCopyRenderMode", "hardware")
    // The static rule tests in the rules package read the repository's files, so these are inputs.
    inputs
        .files(
            rootProject.fileTree(rootDir) {
                exclude(
                    "**/build/**",
                    "**/.gradle/**",
                    ".git/**",
                    ".kotlin/**",
                    ".idea/**",
                    ".claude/**",
                )
                // Roborazzi tracks its baselines itself, and writes to them when recording.
                exclude("app/src/test/screenshots/**", "**/.DS_Store")
            },
        )
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("repositoryFiles")
}

// The sources of every library the app and its tests compile against, direct and transitive, so
// that the real API of each version can be read: ./gradlew librarySources copies their -sources
// jars to app/build/library-sources/<group>/. A library that publishes no sources is skipped. The
// artifact resolution query asks for the "-sources" classifier, which works whether or not a
// library's Gradle metadata declares a sources variant (Robolectric's does not); it needs the
// project while running, so this task cannot use the configuration cache.
tasks.register("librarySources") {
    description = "Copies the -sources jars of the app's libraries to build/library-sources."
    notCompatibleWithConfigurationCache("The artifact resolution query needs the project.")
    val output = layout.buildDirectory.dir("library-sources")
    doLast {
        val classpaths =
            listOf("foss", "play").flatMap { flavour ->
                listOf(
                    "${flavour}DebugCompileClasspath",
                    "${flavour}DebugUnitTestCompileClasspath",
                    "${flavour}DebugAndroidTestCompileClasspath",
                )
            }
        val components =
            classpaths
                .flatMap { configurations[it].incoming.resolutionResult.allComponents }
                .map { it.id }
                .filterIsInstance<ModuleComponentIdentifier>()
                .toSet()
        val result =
            dependencies
                .createArtifactResolutionQuery()
                .forComponents(components)
                .withArtifacts(JvmLibrary::class.java, SourcesArtifact::class.java)
                .execute()
        val folder = output.get().asFile
        folder.deleteRecursively()
        result.resolvedComponents.forEach { component ->
            val id = component.id as ModuleComponentIdentifier
            component.getArtifacts(SourcesArtifact::class.java).forEach { artifact ->
                if (artifact is ResolvedArtifactResult) {
                    artifact.file.copyTo(File(folder, "${id.group}/${artifact.file.name}"))
                }
            }
        }
        val copied = folder.walk().count { it.isFile }
        logger.lifecycle("$copied sources jars for ${components.size} libraries in $folder")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.compose.material3.adaptive.layout)
    implementation(libs.compose.material3.adaptive.navigation3)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.room.runtime)
    implementation(libs.room.paging)
    ksp(libs.room.compiler)
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.coil.core)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    "playImplementation"(libs.play.services.cast.framework)
    "playImplementation"(libs.androidx.mediarouter)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    constraints {
        // A version, not a library: the reason is in gradle/libs.versions.toml. Its atomic group
        // brings navigationevent-compose to the same version.
        implementation(libs.androidx.navigationevent)
    }

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.accessibility.check)
    testImplementation(libs.media3.test.utils.robolectric)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.room.testing)
    testImplementation(libs.paging.testing)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.accessibility)
    androidTestImplementation(libs.okhttp.mockwebserver)
    androidTestUtil(libs.androidx.test.orchestrator)
}
