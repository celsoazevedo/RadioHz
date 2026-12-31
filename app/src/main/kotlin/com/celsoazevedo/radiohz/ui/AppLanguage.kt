package com.celsoazevedo.radiohz.ui

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.icu.util.ULocale
import android.os.Build
import android.os.LocaleList
import android.util.AtomicFile
import androidx.core.app.LocaleManagerCompat
import com.celsoazevedo.radiohz.RadioHzApplication
import java.io.File
import java.io.IOException
import java.text.Collator
import java.util.Locale

/**
 * The language chosen in Settings › Language (docs/settings.md, Language), as the one of
 * [translations] that serves it, or null for Automatic, which follows the device. From Android 13
 * the choice is Android's per-app language, which the system keeps and its own per-app setting
 * shows and changes; that setting can give a language the app lists only by another region, as
 * English (Australia), which is read as the translation Android shows for it. Before Android 13 the
 * app keeps the choice itself, in its no-backup folder ([LANGUAGE_FILE]). A language the app no
 * longer has is Automatic.
 */
internal fun chosenLanguage(context: Context, translations: List<Locale>): Locale? {
    val chosen =
        (if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales.firstOrNull()
        } else {
            storedLanguage(context)
        }) ?: return null
    return servingTranslation(chosen, translations)
}

/**
 * Chooses [language], one of the app's translations, or Automatic for null, from [activity], and
 * applies it at once. From Android 13 it sets Android's per-app language, which keeps it, and
 * Android creates the activity again in it. Before, it keeps the choice, applies it to the
 * application's resources ([RadioHzApplication.followChosenLanguage]), for the text the playback
 * service shows, and creates the activity again, which takes it ([chosenLocales]). A choice that
 * cannot be written, as on a full disk, is not kept, and the language stays as it was.
 */
internal fun chooseLanguage(activity: Activity, language: Locale?) {
    if (Build.VERSION.SDK_INT >= 33) {
        activity.getSystemService(LocaleManager::class.java).applicationLocales =
            if (language == null) LocaleList.getEmptyLocaleList() else LocaleList(language)
    } else {
        storeLanguage(activity, language)
        (activity.application as? RadioHzApplication)?.followChosenLanguage()
        activity.recreate()
    }
}

/**
 * Before Android 13, the languages the app's resources take while a language is chosen: that
 * language alone, as Android's per-app language gives them from Android 13. Null for Automatic, and
 * from Android 13, where Android applies the choice itself. [resources] give the app's
 * translations.
 */
internal fun chosenLocales(context: Context, resources: Resources): LocaleList? {
    if (Build.VERSION.SDK_INT >= 33) return null
    return chosenLanguage(context, translations(resources))?.let { LocaleList(it) }
}

/**
 * The device's own first language, whatever language is chosen for the app, or null when it has
 * none: from Android 13 the system's languages, which the per-app language does not change; before,
 * the system's resources, which the app's choice does not touch (LocaleManagerCompat).
 */
internal fun deviceLanguage(context: Context): Locale? =
    LocaleManagerCompat.getSystemLocales(context)[0]

/**
 * The app's [translations] in the order Settings › Language lists them after Automatic: the one
 * that serves [device], the device's language, first, if the app has one, then the others by their
 * names ([appLanguageName]), in the alphabetical order of [shown], the language the app is shown
 * in.
 */
internal fun languageChoices(
    translations: List<Locale>,
    device: Locale?,
    shown: Locale,
): List<Locale> {
    val first = device?.let { servingTranslation(it, translations) }
    val collator = Collator.getInstance(shown)
    val others =
        translations
            .filter { it != first }
            .sortedWith(compareBy(collator) { appLanguageName(it, translations) })
    return listOfNotNull(first) + others
}

/**
 * Whether Settings offers Language: only while the app has more than one of [translations], as a
 * choice of one would be none. The debug build's pseudo-locales count.
 */
internal fun offersLanguages(translations: List<Locale>): Boolean = translations.size > 1

/**
 * [language]'s name in itself, as Settings › Language shows it, with a capital first letter by its
 * own rules: "Deutsch", "Français", "日本語". With its region or script, if it has one, when another
 * of [translations] has the same language, "English (United Kingdom)", "Português (Brasil)",
 * "Srpski (latinica)" beside "Српски", and a pseudo-locale always, as it is a region of a real
 * language. A language whose speakers call it otherwise than Android does takes their name
 * ([OWN_NAMES]).
 */
internal fun appLanguageName(language: Locale, translations: List<Locale>): String {
    OWN_NAMES[language.toLanguageTag()]?.let {
        return it
    }
    val withRegion =
        translations.count { it.language == language.language } > 1 ||
            LocaleList.isPseudoLocale(ULocale.forLocale(language))
    val name =
        if (withRegion) language.getDisplayName(language) else language.getDisplayLanguage(language)
    return name.replaceFirstChar { it.titlecase(language) }
}

/**
 * The names the app's translations, by language tag, take in place of Android's, which their
 * speakers do not call them by: Android calls Indonesian "Indonesia", the country, and names
 * Chinese by the regions "中文 (中国)" and "中文 (台灣)", where the translations are by script and the
 * Traditional one serves Hong Kong too. A language's own name is the same whatever language the app
 * is shown in, as Android's names are, so these are not resources to translate.
 */
private val OWN_NAMES = mapOf("id" to "Bahasa Indonesia", "zh-CN" to "简体中文", "zh-TW" to "繁體中文")

/** The first of these languages, or null when there are none. */
private fun LocaleList.firstOrNull(): Locale? = if (isEmpty) null else get(0)

/** The file the language chosen is kept in before Android 13, as its language tag. */
private fun languageFile(context: Context) =
    AtomicFile(File(context.noBackupFilesDir, LANGUAGE_FILE))

/**
 * From Android 13, deletes the file that kept the language before it, which a phone updated to 13
 * or later leaves: Android's per-app language takes its place, and the file is never read again.
 */
internal fun forgetLanguageKeptBeforeAndroid13(context: Context) {
    if (Build.VERSION.SDK_INT >= 33) languageFile(context).delete()
}

/** The language kept before Android 13, or null while none is, or it cannot be read. */
private fun storedLanguage(context: Context): Locale? =
    try {
        Locale.forLanguageTag(languageFile(context).readFully().decodeToString())
    } catch (_: IOException) {
        null
    }

/**
 * Keeps [language] before Android 13, written whole to a file of its own and then renamed into
 * place, or forgets the choice for null, Automatic.
 */
private fun storeLanguage(context: Context, language: Locale?) {
    val file = languageFile(context)
    if (language == null) {
        file.delete()
        return
    }
    try {
        val out = file.startWrite()
        try {
            out.write(language.toLanguageTag().encodeToByteArray())
            file.finishWrite(out)
        } catch (failure: IOException) {
            file.failWrite(out)
            throw failure
        }
    } catch (_: IOException) {
        // Not kept: the language stays as it was.
    }
}

/** The name of the file in the no-backup folder that keeps the language before Android 13. */
internal const val LANGUAGE_FILE = "language"
