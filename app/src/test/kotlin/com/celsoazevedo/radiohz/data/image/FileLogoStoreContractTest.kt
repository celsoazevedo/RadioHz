package com.celsoazevedo.radiohz.data.image

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.asImage
import coil3.memory.MemoryCache
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.model.Station
import com.celsoazevedo.radiohz.testing.backgroundWorkScope
import com.celsoazevedo.radiohz.testing.stopAndJoin
import com.celsoazevedo.radiohz.testing.testHttpClientFactory
import java.io.File
import java.time.Instant
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The real logo store against the contract the fake also passes (docs/testing.md). */
@RunWith(AndroidJUnit4::class)
class FileLogoStoreContractTest : LogoStoreContract() {
    @get:Rule val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database =
        Room.inMemoryDatabaseBuilder(context, RadioHzDatabase::class.java).build()
    private val scope = backgroundWorkScope()
    private val real =
        FileLogoStore(
            context,
            database.logoDao(),
            testHttpClientFactory().logoClient(),
            folder = { File(temporary.root, "logos") },
            isOnline = { true },
            scope = scope,
        )

    override val store: LogoStore = real

    /**
     * Stores the logo directly: the sample stations' addresses cannot point at a local server, and
     * fetching has its own tests.
     */
    override suspend fun givenLogo(station: Station) {
        val webp = shrinkLogo(TestImages.png(16, 16))
        real.fileFor(station.favicon).writeBytes(webp)
        database
            .logoDao()
            .upsert(LogoEntity(station.favicon, webp.size.toLong(), Instant.now(), null))
    }

    /** Puts the picture where the store keeps it, in the image loader's memory. */
    override suspend fun givenSongArtwork(address: String) {
        val picture = shrinkPicture(TestImages.png(16, 16)).asImage(shareable = true)
        checkNotNull(real.imageLoader.memoryCache)[MemoryCache.Key("picture:$address")] =
            MemoryCache.Value(picture)
    }

    @After
    fun tearDown() {
        scope.stopAndJoin()
        database.close()
    }
}
