package com.celsoazevedo.radiohz.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** The factory the app builds: its User-Agent, and its address rule, which refuses loopback. */
@RunWith(AndroidJUnit4::class)
class HttpClientFactoryAppTest {
    private val factory = HttpClientFactory(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun theUserAgentCarriesTheVersionFromThePackageManager() {
        for (client in listOf(factory.apiClient(), factory.logoClient(), factory.streamClient())) {
            var sent: String? = null
            // An interceptor added after the factory's sees the request as it would be sent, and
            // answers itself, so nothing is looked up or connected.
            val capturing =
                client
                    .newBuilder()
                    .addInterceptor { chain ->
                        sent = chain.request().header("User-Agent")
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(204)
                            .message("No Content")
                            .build()
                    }
                    .build()

            capturing
                .newCall(Request(HttpUrl.Builder().scheme("https").host("station.invalid").build()))
                .execute()
                .close()

            assertEquals("RadioHz/0.1.0", sent)
        }
    }

    @Test
    fun theAppsRuleRefusesALocalServer() {
        MockWebServer().use { server ->
            server.start()
            val url = HttpUrl.Builder().scheme("http").host("127.0.0.1").port(server.port).build()

            for (client in listOf(factory.logoClient(), factory.streamClient())) {
                assertThrows(AddressRefusedException::class.java) {
                    client.newCall(Request(url)).execute().close()
                }
            }
            assertEquals(0, server.requestCount)
        }
    }
}
