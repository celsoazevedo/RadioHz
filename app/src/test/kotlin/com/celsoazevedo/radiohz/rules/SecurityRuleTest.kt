package com.celsoazevedo.radiohz.rules

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Static checks of the security checklist in docs/quality.md (Components and storage): what the
 * release build exports, no FileProvider, and no stream address in a log. No WebView is checked by
 * NetworkRouteRuleTest.
 */
class SecurityRuleTest {
    /**
     * The release build's merged manifest, libraries included, exports only the components that
     * must be: the launcher activity, the playback service, two library components that only a
     * system-held permission can reach, and in the play version a receiver that does nothing.
     */
    @Test
    fun releaseManifestExportsOnlyWhatItMust() {
        val problems =
            components()
                .filter { it.exported }
                .mapNotNull { component ->
                    if (component.name !in ALLOWED_EXPORTS) {
                        "${component.tag} ${component.name} is exported"
                    } else if (component.permission != ALLOWED_EXPORTS[component.name]) {
                        "${component.tag} ${component.name} is exported with permission " +
                            "${component.permission}, not ${ALLOWED_EXPORTS[component.name]}"
                    } else {
                        null
                    }
                }
        assertTrue(
            "Only the components docs/quality.md names may be exported from the release build. " +
                "Set android:exported=\"false\" (with tools:node=\"merge\" for a library's " +
                "component), or remove it with tools:node=\"remove\".\n" +
                problems.joinToString("\n") { "  $it" },
            problems.isEmpty(),
        )
    }

    /** Recordings are shared by their media store address and backups through the file picker. */
    @Test
    fun noFileProvider() {
        val providers =
            components()
                .filter { it.tag == "provider" }
                .filter { it.name.endsWith("FileProvider") || FILE_PROVIDER_PATHS in it.metaData }
                .map { it.name }
        assertTrue("The release manifest declares a FileProvider: $providers", providers.isEmpty())

        assertNoViolations(
            rule = "Main code must not use a FileProvider.",
            fix =
                "Share recordings by their media store address and backups through the file " +
                    "picker (docs/quality.md).",
            violations =
                SourceTree.mainSources.flatMap { path ->
                    val code = SourceTree.code(path)
                    Regex("""\bFileProvider\b""").findAll(code).map {
                        violationAt(path, code, it.range.first)
                    }
                },
        )
    }

    /**
     * Stream addresses can carry listener IDs, so main code logs none. The heuristic: a call to
     * Log, println, print, System.out, System.err or printStackTrace whose arguments mention a URL,
     * a URI, an address or a location, a request or a response (OkHttp's print their address), or a
     * DataSpec, and Media3's EventLogger, which logs every media item's address.
     */
    @Test
    fun noStreamAddressInLogs() {
        assertNoViolations(
            rule = "Main code must not log stream addresses.",
            fix = "Log the station ID instead, or nothing.",
            violations = SourceTree.mainSources.flatMap { addressLogs(it, SourceTree.code(it)) },
        )
    }

    private class Component(
        val tag: String,
        val name: String,
        val exported: Boolean,
        val permission: String?,
        val metaData: List<String>,
    )

    /** Every component in the release build's merged manifest. */
    private fun components(): List<Component> {
        val path =
            checkNotNull(System.getProperty("radiohz.releaseManifest")) {
                "No radiohz.releaseManifest property: app/build.gradle.kts passes it to the tests."
            }
        val document =
            DocumentBuilderFactory.newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(File(path))
        val packageName = document.documentElement.getAttribute("package")
        return COMPONENT_TAGS.flatMap { tag ->
            val elements = document.getElementsByTagName(tag)
            (0 until elements.length).map { index ->
                val element = elements.item(index) as Element
                val name = element.androidAttribute("name").orEmpty()
                val exported = element.androidAttribute("exported")
                Component(
                    tag = tag,
                    name = if (name.startsWith(".")) packageName + name else name,
                    // Without the attribute, a component with an intent filter is exported
                    // (before Android 12, which the merger enforces from target 31 on).
                    exported =
                        exported?.toBoolean()
                            ?: (element.getElementsByTagName("intent-filter").length > 0),
                    permission = element.androidAttribute("permission"),
                    metaData =
                        element.getElementsByTagName("meta-data").let { list ->
                            (0 until list.length).mapNotNull {
                                (list.item(it) as Element).androidAttribute("name")
                            }
                        },
                )
            }
        }
    }

    private fun Element.androidAttribute(name: String): String? =
        getAttributeNodeNS(ANDROID_NAMESPACE, name)?.value

    companion object {
        /** Each component the release build may export, with the permission that guards it. */
        val ALLOWED_EXPORTS: Map<String, String?> =
            mapOf(
                "com.celsoazevedo.radiohz.ui.MainActivity" to null,
                // Other apps' media controllers connect; the session gives them read-only access.
                "com.celsoazevedo.radiohz.playback.PlaybackService" to null,
                "androidx.media3.session.BluetoothValidationActivity" to
                    "android.permission.BLUETOOTH_PRIVILEGED",
                "androidx.profileinstaller.ProfileInstallReceiver" to "android.permission.DUMP",
                // The play version only, as Google's Output Switcher guide asks: it tells Android
                // that the app moves playback, and its onReceive does nothing (mediarouter 1.9.1).
                "androidx.mediarouter.media.MediaTransferReceiver" to null,
            )

        private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
        private const val FILE_PROVIDER_PATHS = "android.support.FILE_PROVIDER_PATHS"
        private val COMPONENT_TAGS =
            listOf("activity", "activity-alias", "service", "receiver", "provider")

        private val LOG_CALL =
            Regex(
                """(\bLog\s*\.\s*(v|d|i|w|e|wtf)|\bprintln|\bprint|\bSystem\s*\.\s*(out|err)""" +
                    """\s*\.\s*\w+|\.\s*printStackTrace)\s*\(""",
            )
        /** Names of what holds an address: OkHttp's requests and responses, Media3's DataSpec. */
        private val ADDRESS = Regex("""(?i)url|uri|address|location|request|response|dataspec""")

        /** Where [code], the comment-free text of [path], may log a stream address. */
        fun addressLogs(path: String, code: String): List<Violation> {
            val logs =
                LOG_CALL.findAll(code)
                    .filter { call ->
                        callArguments(code, call.range.last).any {
                            ADDRESS.containsMatchIn(it.text)
                        }
                    }
                    .map { it.range.first }
                    .toList()
            val eventLoggers = Regex("""\bEventLogger\b""").findAll(code).map { it.range.first }
            return (logs + eventLoggers).sorted().map { violationAt(path, code, it) }.distinct()
        }
    }
}
