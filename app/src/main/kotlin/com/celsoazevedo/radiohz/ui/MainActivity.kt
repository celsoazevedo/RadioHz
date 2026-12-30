package com.celsoazevedo.radiohz.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.util.ULocale
import android.os.Bundle
import android.os.LocaleList
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.RadioHzApplication
import com.celsoazevedo.radiohz.playback.ACTION_SHOW_ALARMS
import com.celsoazevedo.radiohz.playback.ACTION_SHOW_NOW_PLAYING
import com.celsoazevedo.radiohz.ui.components.playOrPause
import com.celsoazevedo.radiohz.ui.navigation.Destination
import java.util.Locale
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.xmlpull.v1.XmlPullParser

/**
 * The app's activity, apart from the ringing alarm's own (ui/alarms/RingingActivity.kt). It draws
 * edge to edge; the frame and the screens handle the insets.
 */
class MainActivity : ComponentActivity() {
    private val graph
        get() = (application as RadioHzApplication).graph

    /**
     * When the window last left touch mode with no text field focused. Android leaves it on a key
     * such as Space and then uses that key-down for it alone (ViewRootImpl,
     * checkForLeavingTouchModeAndConsume), so the first Space after a touch reaches the app only as
     * its key-up, even where the leaving puts the focus in a text field, as on Stations. Android
     * tells the change before it moves the focus. With a text field focused it lets the key-down
     * through, to type.
     */
    private var leftTouchModeAt = Long.MIN_VALUE

    /** The page an intent asked for ([openAsAsked]); the frame opens it once it is there. */
    private val pageAsked = Channel<Destination>(Channel.CONFLATED)

    /** Lays the activity out in the language it is shown in ([shownConfiguration]). */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(shownConfiguration(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        graph.onAppOpened()
        // The Icecast directory's list is kept only while the window is on screen (docs/data.md).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { graph.icecast.keepUpdated() }
        }
        // Not again as Android makes the activity again, for a rotation or after ending the app.
        if (savedInstanceState == null) openAsAsked(intent)
        val pages = pageAsked.receiveAsFlow()
        setContent { RadioHzApp(graph, pages) }
        window.decorView.viewTreeObserver.addOnTouchModeChangeListener { inTouchMode ->
            if (!inTouchMode && !inTextField()) leftTouchModeAt = SystemClock.uptimeMillis()
        }
    }

    override fun onStart() {
        super.onStart()
        graph.onAppShown()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openAsAsked(intent)
    }

    /**
     * The shortcut on the launcher's icon and the device's next alarm open Alarms, and a ringing
     * alarm's Keep listening opens Now playing. Recent apps sends what opened the app the last time
     * again, which asks for nothing.
     */
    private fun openAsAsked(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            ACTION_SHOW_ALARMS -> pageAsked.trySend(Destination.Alarms)
            ACTION_SHOW_NOW_PLAYING -> pageAsked.trySend(Destination.NowPlaying)
        }
    }

    /**
     * Space plays and pauses wherever this window has the keys, whatever control has the focus,
     * except in a text field, where it types (docs/quality.md, keyboard and mouse): it is taken
     * here before the focused control, which Compose would press with it, and a focused control is
     * pressed with Enter or the pad's centre key instead. Menus and dialogs are windows of their
     * own, which this never sees, so they keep Android's ways.
     */
    // Activity.dispatchKeyEvent is Android's public API. Lint reads the override as androidx.core's
    // ComponentActivity's, a class restricted as a whole to androidx, whose own override only gives
    // androidx's key listeners the key first before Android 9, below this app's minimum, and is
    // kept by the call to super.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val space = event.keyCode == KeyEvent.KEYCODE_SPACE
        if (!space || inTextField() && !event.leftTouchMode()) {
            return super.dispatchKeyEvent(event)
        }
        onUserInteraction()
        return event.dispatch(this, window.decorView.keyDispatcherState, this)
    }

    /**
     * Space plays and pauses ([dispatchKeyEvent]), and Escape does as Back
     * (docs/features/frame-and-navigation.md, actions) when nothing on screen used it: a menu or a
     * dialog closes on it, in its own window. Each acts once for each whole press. A key-down
     * starts tracking the press. Android's key character maps give a keyboard's Escape no fallback
     * to Back (Generic.kcm), so the app acts on it itself. Escape with Shift, Alt, Meta or Ctrl is
     * left to Android, whose fallbacks make it Home with Alt or Meta, Menu with Ctrl, and nothing
     * with Shift.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!keyCode.isOurs(event)) return super.onKeyDown(keyCode, event)
        event.startTracking()
        return true
    }

    /**
     * Acts only on the key-up of a press tracked from its key-down, or of the Space whose key-down
     * took the window out of touch mode ([leftTouchModeAt]), and not cancelled. A keyboard app may
     * take the key-down to type a space in a text field and let the key-up through; that alone does
     * nothing.
     */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!keyCode.isOurs(event)) return super.onKeyUp(keyCode, event)
        val space = keyCode == KeyEvent.KEYCODE_SPACE
        val leftTouchMode = space && event.leftTouchMode()
        if (space) leftTouchModeAt = Long.MIN_VALUE
        if ((event.isTracking || leftTouchMode) && !event.isCanceled) {
            if (space) graph.player.playOrPause() else onBackPressedDispatcher.onBackPressed()
        }
        return true
    }

    /** Whether this is the key-up of the press that took the window out of touch mode. */
    private fun KeyEvent.leftTouchMode() =
        action == KeyEvent.ACTION_UP && downTime <= leftTouchModeAt

    /** Whether a text field has the focus: Compose's view is a text editor while one has. */
    private fun inTextField() = window.decorView.findFocus()?.onCheckIsTextEditor() == true

    private fun Int.isOurs(event: KeyEvent): Boolean =
        this == KeyEvent.KEYCODE_SPACE || this == KeyEvent.KEYCODE_ESCAPE && event.hasNoModifiers()
}

/**
 * The configuration that lays an activity over [base] out in the direction of the language it is
 * shown in, not the phone's (docs/text.md, Translation). Its windows take their direction from its
 * configuration: the window, the Compose content, and so the dialogs, menus and sheets Compose
 * opens from it. The activity is created again when the phone's language changes, so this is
 * decided again then. Before Android 13 the language chosen in Settings › Language is applied here
 * too, as Android applies its per-app language from Android 13 ([chosenLocales]).
 *
 * The override holds the languages too, in the order Android has already put them for the app's
 * resources. Building the activity's resources from the process's languages and this override,
 * ResourcesImpl moves first the language its resources serve best, with Configuration.setLocales,
 * which lays the configuration out in that language's direction over the override's, also where
 * only a library has text in it: with the phone in Central Kurdish then Afrikaans, it moves
 * Afrikaans first, as AndroidX has text in Afrikaans. Given the languages in that order already, it
 * has nothing to move. setLocales sets the direction too, so the direction is set after it.
 */
internal fun shownConfiguration(base: Context): Configuration {
    val resources = base.resources
    val languages = chosenLocales(base, resources) ?: resources.configuration.locales
    return Configuration().apply {
        setLocales(languages)
        setLayoutDirection(shownLanguage(languages[0], translations(resources)))
    }
}

/**
 * The language the app's text is shown in with the phone in [phone]: the one of [translations] that
 * Android takes the text from, or UK English, the language of res/values
 * (res/resources.properties), when none serves [phone]. Android lays an app out in the direction of
 * the first language of its configuration (Configuration.setLocales), whether the app has text in
 * it or not, so with the phone in Dhivehi, which the app has no translation into, the English text
 * would be laid out right to left. [phone] is that language, the one Android looks the app's
 * resources up in (ResourcesImpl moves first the phone's language that the app's resources, its
 * libraries' included, serve best).
 */
internal fun shownLanguage(phone: Locale, translations: List<Locale>): Locale =
    servingTranslation(phone, translations) ?: Locale.UK

/**
 * The one of [translations] that Android shows the app's text from for [locale], or null when none
 * serves it ([translates]). Of those that serve it, as Android chooses among them: the one for the
 * same country, as English (United States) for the United States; else, for Spanish of a country
 * whose Spanish is Latin American Spanish, the one for Latin America; else the one with no country,
 * as Português for Portugal; else the first, as English (United Kingdom) for Australia.
 */
internal fun servingTranslation(locale: Locale, translations: List<Locale>): Locale? {
    val serving = translations.filter { translates(it, locale) }
    return serving.firstOrNull { it.country == locale.country }
        ?: serving.firstOrNull {
            it.country == LATIN_AMERICA && locale.country in LATIN_AMERICAN_SPANISH
        }
        ?: serving.firstOrNull { it.country.isEmpty() }
        ?: serving.firstOrNull()
}

/** The region code of Latin America, as in Latin American Spanish (es-419). */
private const val LATIN_AMERICA = "419"

/**
 * The countries whose Spanish falls back to Latin American Spanish (es-419) rather than to Spanish
 * (es): CLDR's parent locales (supplementalData.xml, parentLocales), as ICU4J 79.1 holds them
 * (LocaleFallbackData.buildParentLocaleTable).
 */
private val LATIN_AMERICAN_SPANISH =
    "AR BO BR BZ CL CO CR CU DO EC GT HN JP MX NI PA PE PR PY SV US UY VE".split(' ').toSet()

/**
 * Whether Android shows the app's text from [translation] for [phone]: the same language in the
 * same script, as Android matches resources (LocaleList.matchesLanguageAndScript, public from
 * Android 13). So Portuguese serves Portugal and Brazil, Serbian in the Latin script does not serve
 * Serbian in Cyrillic, and a pseudo-locale serves only itself, as Android gives it a script of its
 * own.
 */
internal fun translates(translation: Locale, phone: Locale): Boolean {
    if (translation == phone) return true
    if (translation.language != phone.language) return false
    if (LocaleList.isPseudoLocale(ULocale.forLocale(translation))) return false
    if (LocaleList.isPseudoLocale(ULocale.forLocale(phone))) return false
    val script = likelyScript(translation)
    return if (script.isEmpty()) {
        translation.country.isEmpty() || translation.country == phone.country
    } else {
        script == likelyScript(phone)
    }
}

/** [locale]'s script, or the one its language and region are most likely written in. */
private fun likelyScript(locale: Locale): String =
    locale.script.ifEmpty { ULocale.addLikelySubtags(ULocale.forLocale(locale)).script }

/**
 * The languages the app has its text in: those the build lists for Android's per-app language
 * setting, from the res/values-* folders (app/build.gradle.kts, generateLocaleConfig), the debug
 * build's pseudo-locales among them. A translation added is listed there, with no change here.
 */
internal fun translations(resources: Resources): List<Locale> = buildList {
    resources.getXml(R.xml._generated_res_locale_config).use { xml ->
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.eventType == XmlPullParser.START_TAG && xml.name == "locale") {
                add(Locale.forLanguageTag(xml.getAttributeValue(ANDROID, "name")))
            }
        }
    }
}

/** The namespace of Android's own attributes, such as a locale's name in the configuration. */
private const val ANDROID = "http://schemas.android.com/apk/res/android"
