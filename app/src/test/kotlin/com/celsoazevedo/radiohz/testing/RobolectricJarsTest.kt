package com.celsoazevedo.radiohz.testing

import java.io.File
import java.util.Properties
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The file that tells Robolectric where its Android jars are (writeRobolectricDeps in
 * app/build.gradle.kts) names jars that exist. It holds their absolute paths in Gradle's user home,
 * so it must be written again when they move, as after a build with another Gradle user home;
 * otherwise every Robolectric test aborts in Robolectric's own code, far from the cause. This test
 * runs without Robolectric, so it names the cause.
 */
class RobolectricJarsTest {
    @Test
    fun everyJarItNamesExists() {
        val file = File(checkNotNull(System.getProperty("robolectric-deps.properties")))
        val jars = Properties().apply { file.inputStream().use { load(it) } }
        val missing = jars.stringPropertyNames().filterNot { File(jars.getProperty(it)).isFile }
        assertEquals(
            "$file names jars that do not exist, so writeRobolectricDeps did not run again when " +
                "they moved: its input must be fingerprinted by absolute path.",
            emptyList<String>(),
            missing.sorted(),
        )
    }
}
