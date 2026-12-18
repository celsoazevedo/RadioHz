package com.celsoazevedo.radiohz.data.image

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * LogoGraph builds a working store and starts the disk-only start-up work, in the scope its graph
 * gives it, which the test stops before it ends.
 */
@RunWith(AndroidJUnit4::class)
class LogoGraphTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val scope = backgroundWorkScope()

    @After
    fun tearDown() {
        scope.stopAndJoin()
        database.close()
    }

    @Test
    fun everyMemberWorks() = runBlocking {
        val logos =
            LogoGraph(
                    context,
                    database,
                    testHttpClientFactory(),
                    scope,
                    OwnLogos({ File(context.filesDir, OWN_LOGOS_FOLDER) }),
                )
                .logos

        assertNotNull(logos.imageLoader)
        assertEquals(0L, logos.usedBytes.first())
        logos.clear()
    }

    @Test
    fun creatingItRemovesRecordsWhoseFileIsMissingInTheBackground() = runBlocking {
        val missing = LogoEntity("https://logos.example/a.png", 1000, Instant.now(), null)
        database.logoDao().upsert(missing)

        LogoGraph(
            context,
            database,
            testHttpClientFactory(),
            scope,
            OwnLogos({ File(context.filesDir, OWN_LOGOS_FOLDER) }),
        )

        withTimeout(5.seconds) {
            while (database.logoDao().get(missing.url) != null) delay(10)
        }
    }
}
