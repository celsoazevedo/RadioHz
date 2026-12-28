package com.celsoazevedo.radiohz.data.image

import android.content.Context
import com.celsoazevedo.radiohz.data.HttpClientFactory
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase
import com.celsoazevedo.radiohz.data.isOnline
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Builds the logo store. DataGraph creates it, gives screens [logos] as a [LogoRepository] and
 * gives Clear cache the whole [LogoStore]. Creating it reads neither the disk nor the network on
 * the calling thread; it starts the disk-only start-up work in the background: removing logo
 * records whose file is missing (docs/architecture.md, start-up work).
 *
 * The start-up work and the store's downloads run in [scope], the data graph's, so that stopping
 * the data graph's background work stops them too.
 */
class LogoGraph(
    private val context: Context,
    private val database: RadioHzDatabase,
    private val httpClients: HttpClientFactory,
    private val scope: CoroutineScope,
    private val ownLogos: OwnLogos,
) {
    private val store by lazy {
        FileLogoStore(
            context,
            database.logoDao(),
            httpClients.logoClient(),
            // The no-backup folder: neither cloud backup nor device transfer copies it.
            folder = { File(context.noBackupFilesDir, "logos") },
            // Android's own answer, not the process's watch's, which can be behind it.
            isOnline = { isOnline(context) },
            scope = scope,
            ownLogos = ownLogos,
        )
    }

    val logos: LogoStore
        get() = store

    private val startUpWork = scope.launch { store.removeMissing() }

    /** Returns once the start-up work has ended. For tests only ([DataGraph.awaitStartUpWork]). */
    internal suspend fun awaitStartUpWork() = startUpWork.join()
}
