package com.celsoazevedo.radiohz

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import android.os.UserManager
import com.celsoazevedo.radiohz.ui.chosenLocales
import com.celsoazevedo.radiohz.ui.forgetLanguageKeptBeforeAndroid13
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The application object, created once per process before any other component. It is open only for
 * the emulator tests' application, which builds the graph against local servers (docs/testing.md,
 * whole-app emulator tests); no class in the app extends it (GraphSeamRuleTest).
 */
open class RadioHzApplication : Application() {
    /**
     * The one app graph, for the activity and the playback service. It is built in [onCreate],
     * except in a process started before the phone's first unlock since a restart, as an alarm
     * starts it ([AlarmReceiver]): the app's data cannot be read then, so it is built when first
     * used after the unlock.
     */
    val graph: RadioHzGraph by lazy {
        if (startedLocked) followChosenLanguage()
        createGraph()
    }

    /** The user's alarms, which also ring before the first unlock, without the graph. */
    internal val alarms by lazy { alarmsIn(this) }

    private var startedLocked = false

    /** Whether the phone was unlocked since it started, so that the app's data can be read. */
    private val unlocked
        get() = getSystemService(UserManager::class.java).isUserUnlocked

    /**
     * Before Android 13, the application's resources in the language chosen in Settings › Language,
     * which the playback service's text comes from; null while Automatic, and from Android 13,
     * where Android gives the application its per-app language itself.
     */
    @Volatile private var chosenResources: Resources? = null

    private val mutableLanguages = MutableStateFlow(LocaleList.getEmptyLocaleList())

    /**
     * The languages the application's text is in now, as its resources have them. Text made once
     * and shown for longer, as the notifications' is, is made again when they change.
     */
    internal val languages: StateFlow<LocaleList> = mutableLanguages.asStateFlow()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        startedLocked = !unlocked
        if (!startedLocked) followChosenLanguage()
    }

    override fun getResources(): Resources = chosenResources ?: super.getResources()

    override fun onCreate() {
        super.onCreate()
        buildGraphIfUnlocked()
    }

    /**
     * The device's language changed, or from Android 13 the app's own: Android has given the
     * application's resources the new one by now.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        mutableLanguages.value = resources.configuration.locales
    }

    /** Builds the graph, unless it is built or the phone was not unlocked since it started. */
    fun buildGraphIfUnlocked() {
        if (unlocked) graph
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
        mutableLanguages.value = resources.configuration.locales
    }

    /** Builds the app graph, once, for [graph]. Overridden only by the emulator tests. */
    protected open fun createGraph(): RadioHzGraph = RadioHzGraph(this)
}
