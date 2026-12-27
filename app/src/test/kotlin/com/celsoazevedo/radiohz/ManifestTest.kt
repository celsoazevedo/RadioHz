package com.celsoazevedo.radiohz

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.image.OWN_LOGOS_FOLDER
import com.celsoazevedo.radiohz.playback.PlaybackService
import com.celsoazevedo.radiohz.rules.SourceTree
import com.celsoazevedo.radiohz.rules.TranslationRuleTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

/**
 * The manifest is a frozen contract (docs/architecture.md): the permissions, the playback service,
 * the backup and transfer rules, the network security configuration, the locale configuration and
 * the app icon.
 */
@RunWith(AndroidJUnit4::class)
class ManifestTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val packageManager = context.packageManager

    /**
     * Exactly the permissions docs/architecture.md lists, after libraries' manifests are merged.
     */
    @Test
    fun requestsOnlyThePermissionsTheAppNeeds() {
        val requested =
            packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
                .orEmpty()
                .toSet()

        assertEquals(
            setOf(
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                // Casting: finding devices on the local network and connecting to them.
                "android.permission.ACCESS_LOCAL_NETWORK",
                "android.permission.WAKE_LOCK",
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
                "android.permission.SCHEDULE_EXACT_ALARM",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.USE_FULL_SCREEN_INTENT",
                "android.permission.VIBRATE",
                // androidx.core's own permission for receivers that are not exported.
                "${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            ),
            requested,
        )
    }

    /** The one for Android's broadcasts is off until an alarm is on, and starts nothing before. */
    @Test
    fun theAlarmsReceiversAreItsOwnAndWorkBeforeTheFirstUnlock() {
        for ((receiver, enabled) in
            mapOf(AlarmReceiver::class.java to true, AlarmResetReceiver::class.java to false)) {
            val info =
                packageManager.getReceiverInfo(
                    ComponentName(context, receiver),
                    PackageManager.MATCH_DISABLED_COMPONENTS or
                        PackageManager.MATCH_DIRECT_BOOT_AWARE or
                        PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
                )
            assertEquals(enabled, info.enabled)
            assertFalse(info.exported)
            assertTrue(info.directBootAware)
        }
    }

    @Test
    fun declaresThePlaybackServiceAsAMediaSessionService() {
        val component = ComponentName(context, PlaybackService::class.java)
        val service = packageManager.getServiceInfo(component, 0)

        assertTrue(service.exported)
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            service.foregroundServiceType,
        )
        val bound =
            packageManager.queryIntentServices(
                Intent("androidx.media3.session.MediaSessionService")
                    .setPackage(context.packageName),
                0,
            )
        assertEquals(listOf(component.className), bound.map { it.serviceInfo.name })
    }

    /**
     * EmojiCompat's start-up initializer is removed from the merged manifest, so no emoji font is
     * ever fetched (PRIVACY.md); the other libraries' initializers still run.
     */
    @Test
    fun startsNoEmojiFontDownload() {
        val provider =
            packageManager.getProviderInfo(
                ComponentName(context, "androidx.startup.InitializationProvider"),
                PackageManager.GET_META_DATA,
            )
        val initializers = provider.metaData.keySet()

        assertFalse(initializers.contains("androidx.emoji2.text.EmojiCompatInitializer"))
        assertTrue(initializers.contains("androidx.lifecycle.ProcessLifecycleInitializer"))
    }

    /**
     * Predictive back (docs/features/frame-and-navigation.md): Android 16 turns it on for an app
     * that targets it, but Android 13 to 15 only for one whose manifest asks. Without it, back
     * there arrives as a finished press, with no preview and Now playing not following the gesture.
     * Robolectric does not read the attribute into the app's flags, so the manifest is read.
     */
    @Test
    fun turnsOnPredictiveBack() {
        val manifest = SourceTree.read("app/src/main/AndroidManifest.xml")

        val attribute = """android:enableOnBackInvokedCallback="true""""
        assertTrue("The manifest lacks $attribute", manifest.contains(attribute))
    }

    /** The app's icon is the adaptive one (AppIconTest checks its layers). */
    @Test
    fun theAppsIconIsTheAdaptiveIcon() {
        assertEquals(R.mipmap.ic_launcher, context.applicationInfo.icon)
    }

    /** Backup must stay allowed: on Android 10 and 11, device transfer depends on it. */
    @Test
    fun pointsAtItsRulesAndAllowsBackup() {
        assertTrue(context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
        val manifest = SourceTree.read("app/src/main/AndroidManifest.xml")
        listOf(
                """android:dataExtractionRules="@xml/data_extraction_rules"""",
                """android:fullBackupContent="@xml/backup_rules"""",
                """android:networkSecurityConfig="@xml/network_security_config"""",
            )
            .forEach { assertTrue("The manifest lacks $it", manifest.contains(it)) }
    }

    /**
     * Android 10 and 11: transfers only, of settings, the database and the logos of the stations
     * the user added that are images from the phone (docs/data.md, device backup and transfer).
     */
    @Test
    fun androidTenAndElevenTransferSettingsTheDatabaseAndOwnLogosOnly() {
        val transfer = "deviceToDeviceTransfer"
        assertEquals(
            listOf(
                Tag("include", "domain" to "database", "path" to ".", "requireFlags" to transfer),
                Tag(
                    "include",
                    "domain" to "file",
                    "path" to SETTINGS_FILE,
                    "requireFlags" to transfer,
                ),
                Tag(
                    "include",
                    "domain" to "file",
                    "path" to OWN_LOGOS_FOLDER,
                    "requireFlags" to transfer,
                ),
            ),
            rules(R.xml.backup_rules),
        )
    }

    /**
     * Android 12 and later: no cloud backup; transfers copy settings, the database and the logos of
     * the stations the user added that are images from the phone only.
     */
    @Test
    fun androidTwelveAndLaterTransferSettingsTheDatabaseAndOwnLogosOnly() {
        val domains =
            listOf(
                "root",
                "file",
                "database",
                "sharedpref",
                "external",
                "device_root",
                "device_file",
                "device_database",
                "device_sharedpref",
            )
        assertEquals(
            listOf(Tag("cloud-backup")) +
                domains.map { Tag("exclude", "domain" to it, "path" to ".") } +
                listOf(
                    Tag("device-transfer"),
                    Tag("include", "domain" to "database", "path" to "."),
                    Tag("include", "domain" to "file", "path" to SETTINGS_FILE),
                    Tag("include", "domain" to "file", "path" to OWN_LOGOS_FOLDER),
                ),
            rules(R.xml.data_extraction_rules),
        )
    }

    @Test
    fun cleartextIsDeniedForRadioBrowserOnly() {
        assertEquals(
            listOf(
                Tag("base-config", "cleartextTrafficPermitted" to "true"),
                Tag("domain-config", "cleartextTrafficPermitted" to "false"),
                Tag("domain", "includeSubdomains" to "true", text = "radio-browser.info"),
            ),
            rules(R.xml.network_security_config),
        )
    }

    /**
     * Per-app languages: the generated configuration lists UK English, the language of res/values,
     * first, then the language of every res/values-<code> folder, once each, as aapt2 reads the
     * folder's name, so that a translation added is listed with no other change. The tests run on
     * the debug build, which adds the two pseudo-locales (app/build.gradle.kts).
     */
    @Test
    fun localeConfigurationListsEveryLanguage() {
        val id =
            context.resources.getIdentifier(
                "_generated_res_locale_config",
                "xml",
                context.packageName,
            )

        val locales =
            readTags(id).filter { it.name == "locale" }.map { it.attributes.getValue("name") }

        val folders =
            SourceTree.files
                .filter { it.startsWith(TranslationRuleTest.RES) }
                .map { it.removePrefix(TranslationRuleTest.RES).substringBefore('/') }
                .distinct()
                .mapNotNull { TranslationRuleTest.localeOf(it) }
                .map { listOfNotNull(it.language, it.script, it.region).joinToString("-") }
        assertEquals("en-GB", locales.first())
        assertEquals(locales.distinct(), locales)
        assertEquals((listOf("en-GB", "en-XA", "ar-XB") + folders).toSet(), locales.toSet())
    }

    private data class Tag(
        val name: String,
        val attributes: Map<String, String> = emptyMap(),
        val text: String? = null,
    ) {
        constructor(
            name: String,
            vararg attributes: Pair<String, String>,
            text: String? = null,
        ) : this(name, attributes.toMap(), text)
    }

    /** The tags of an XML resource below its root element. */
    private fun rules(id: Int): List<Tag> = readTags(id).drop(1)

    /** Every element in document order, with its attributes and any text inside it. */
    private fun readTags(id: Int): List<Tag> = buildList {
        val parser = context.resources.getXml(id)
        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val attributes =
                    (0 until parser.attributeCount).associate {
                        parser.getAttributeName(it) to parser.getAttributeValue(it)
                    }
                add(Tag(parser.name, attributes))
            } else if (event == XmlPullParser.TEXT && parser.text.isNotBlank()) {
                set(lastIndex, last().copy(text = parser.text.trim()))
            }
            event = parser.next()
        }
    }

    private companion object {
        val SETTINGS_FILE = "datastore/${DataGraph.SETTINGS_STORE}.preferences_pb"
    }
}
