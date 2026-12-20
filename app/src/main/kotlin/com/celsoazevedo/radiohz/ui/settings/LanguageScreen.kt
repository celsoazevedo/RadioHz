package com.celsoazevedo.radiohz.ui.settings

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.appLanguageName
import com.celsoazevedo.radiohz.ui.chooseLanguage
import com.celsoazevedo.radiohz.ui.chosenLanguage
import com.celsoazevedo.radiohz.ui.components.ChoiceRow
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.deviceLanguage
import com.celsoazevedo.radiohz.ui.languageChoices
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.shownLanguage
import com.celsoazevedo.radiohz.ui.theme.Dimens
import com.celsoazevedo.radiohz.ui.translations
import java.util.Locale

/**
 * Settings › Language (docs/features/settings-and-menu.md, language): Automatic, with what it does
 * under it, in a group of its own, then the app's languages in one group, the device's first, each
 * named in itself and marked as text in its language, so that screen readers read it in that
 * language's voice. The choice in use is selected. Choosing another applies it at once: Android, or
 * the app before Android 13, creates the activity again in it, on this page, which stays open, as
 * Settings › Country does.
 */
@Composable
fun LanguageScreen(navigator: Navigator) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val locale = LocalConfiguration.current.locales[0]
    // A choice applies by creating the activity again, so they are read once.
    val languages = remember(context) { Languages(context, locale) }
    // Android creates the activity again only when the choice changes its configuration: not for
    // the device's own language, nor for Automatic after it. So the page keeps the choice itself.
    var chosen by remember(languages) { mutableStateOf(languages.chosen) }
    SubPage(
        Destination.Language,
        stringResource(R.string.settings_language),
        navigator::back,
    ) { padding ->
        val choose = { language: Locale? ->
            if (language != chosen && activity != null) {
                chooseLanguage(activity, language)
                chosen = language
            }
        }
        // Under the header, so that no row scrolls up behind it; clear of the system bars at its
        // end.
        LazyColumn(
            contentPadding =
                PaddingValues(bottom = padding.calculateBottomPadding() + Dimens.groupsEnd),
            modifier = Modifier.fillMaxSize().padding(padding.withoutBottom()).selectableGroup(),
        ) {
            item(key = AUTOMATIC_KEY) {
                GroupItem(GroupPlace.Alone, Modifier.padding(bottom = AutomaticGap)) {
                    ChoiceRow(
                        label = stringResource(R.string.language_automatic),
                        detail = stringResource(R.string.language_automatic_detail),
                        selected = chosen == null,
                        onClick = { choose(null) },
                    )
                }
            }
            val choices = languages.choices
            itemsIndexed(choices, key = { _, language -> language.toLanguageTag() }) {
                index,
                language ->
                GroupItem(GroupPlace.of(index, choices.size)) {
                    ChoiceRow(
                        label = appLanguageName(language, languages.translations),
                        labelLocale = language,
                        selected = language == chosen,
                        onClick = { choose(language) },
                    )
                }
            }
        }
    }
}

/**
 * What Settings and Settings › Language show, read from [context] with the app shown in [locale]:
 * the app's [translations], from the locale configuration the build makes of its resource folders;
 * the language [chosen], or null for Automatic; the language the app is [shown] in; and the
 * [choices] in the page's order.
 */
internal class Languages(context: Context, locale: Locale) {
    val translations = translations(context.resources)
    val chosen = chosenLanguage(context, translations)
    val shown = shownLanguage(locale, translations)
    val choices = languageChoices(translations, deviceLanguage(context), shown)
}

/** The key of the Automatic row, which no language tag can be. */
private const val AUTOMATIC_KEY = "automatic"
