package com.celsoazevedo.radiohz

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import com.celsoazevedo.radiohz.ui.chosenLocales
import com.celsoazevedo.radiohz.ui.forgetLanguageKeptBeforeAndroid13

/**
 * The application object, created once per process before any other component. It is open only for
 * the emulator tests' application, which builds the graph against local servers (docs/testing.md,
 * whole-app emulator tests); no class in the app extends it (GraphSeamRuleTest).
 */
open class RadioHzApplication : Application() {
    /** The one app graph, for the activity and the playback service. */
    lateinit var graph: RadioHzGraph
        private set

    /**
     * Before Android 13, the application's resources in the language chosen in Settings › Language,
     * which the playback service's text comes from; null while Automatic, and from Android 13,
     * where Android gives the application its per-app language itself.
     */
    @Volatile private var chosenResources: Resources? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        followChosenLanguage()
    }

    override fun getResources(): Resources = chosenResources ?: super.getResources()

    override fun onCreate() {
        super.onCreate()
        graph = createGraph()
    }

    /**
     * Takes the language chosen in Settings › Language before Android 13 (ui/AppLanguage.kt), at
     * start and each time it is chosen. Resources made with a configuration of their own keep its
     * languages through the device's own changes, such as of the text size or dark theme. From
     * Android 13 it deletes the file that kept the choice before it.
     */
    fun followChosenLanguage() {
        val base = baseContext
        forgetLanguageKeptBeforeAndroid13(base)
        chosenResources =
            chosenLocales(base, base.resources)?.let {
                base.createConfigurationContext(Configuration().apply { setLocales(it) }).resources
            }
    }

    /** Builds the app graph, once, in [onCreate]. Overridden only by the emulator tests. */
    protected open fun createGraph(): RadioHzGraph = RadioHzGraph(this)
}
