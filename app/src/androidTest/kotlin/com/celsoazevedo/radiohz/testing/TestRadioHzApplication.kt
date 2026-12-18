package com.celsoazevedo.radiohz.testing

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.celsoazevedo.radiohz.RadioHzApplication
import com.celsoazevedo.radiohz.RadioHzGraph
import com.celsoazevedo.radiohz.data.DataGraph
import com.celsoazevedo.radiohz.data.db.RadioHzDatabase

/**
 * The app's application for emulator tests: the real graph, service, player and database, with the
 * data graph pointed at [network] instead of the internet. The database is the app's own file,
 * which the test holds too, to arrange rows and read what the app wrote.
 */
class TestRadioHzApplication : RadioHzApplication() {
    lateinit var network: LocalNetwork
        private set

    lateinit var database: RadioHzDatabase
        private set

    override fun createGraph(): RadioHzGraph {
        network = LocalNetwork(InstrumentationRegistry.getInstrumentation().context.assets)
        database =
            Room.databaseBuilder(this, RadioHzDatabase::class.java, RadioHzDatabase.FILE_NAME)
                .build()
        val data =
            DataGraph(
                context = this,
                database = database,
                httpClients = network.httpClients,
                apiClient = network::apiClient,
                serverDns = network.serverDns,
                apiPort = network.radioBrowser.port,
            )
        return RadioHzGraph(this, data)
    }
}
