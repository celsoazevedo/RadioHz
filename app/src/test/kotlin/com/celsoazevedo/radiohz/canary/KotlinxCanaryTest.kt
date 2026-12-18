package com.celsoazevedo.radiohz.canary

import app.cash.turbine.test
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** Canary: the serialization plugin, coroutines-test's virtual time and Turbine work together. */
class KotlinxCanaryTest {
    @Serializable data class Station(val name: String, val bitrate: Int = 0)

    @Test
    fun serializationPluginGeneratesSerializers() {
        val json = Json { ignoreUnknownKeys = true }

        val station = json.decodeFromString<Station>("""{"name":"Test FM","bitrate":128,"x":1}""")

        assertEquals(Station("Test FM", 128), station)
        assertEquals("""{"name":"Test FM"}""", json.encodeToString(Station("Test FM")))
    }

    @OptIn(ExperimentalCoroutinesApi::class) // For currentTime.
    @Test
    fun turbineReadsAFlowInVirtualTime() = runTest {
        val ticks = flow {
            repeat(3) {
                delay(10.seconds)
                emit(it)
            }
        }

        ticks.test {
            assertEquals(0, awaitItem())
            assertEquals(1, awaitItem())
            assertEquals(2, awaitItem())
            awaitComplete()
        }
        assertEquals(30_000L, currentTime)
    }
}
