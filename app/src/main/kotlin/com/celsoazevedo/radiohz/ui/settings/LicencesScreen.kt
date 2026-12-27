package com.celsoazevedo.radiohz.ui.settings

import android.icu.text.ListFormatter
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.ListState
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.GroupItem
import com.celsoazevedo.radiohz.ui.components.GroupPlace
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.ListStateContent
import com.celsoazevedo.radiohz.ui.components.OpensInBrowser
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.rememberWebPageOpener
import com.celsoazevedo.radiohz.ui.components.withoutBottom
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens

/**
 * About › Open-source licences (docs/features/settings-and-menu.md, about): the licences the
 * libraries use, each opening its text, or its terms in the browser for one the app has no text of
 * ([linkedLicences]), then every library the app ships with, by name, with its coordinates, version
 * and licences, from the list the build bundles, and its notices ([Notice]), each list a group.
 */
@Composable
fun LicencesScreen(model: ReadingViewModel<Library>, navigator: Navigator) {
    val libraries by model.list.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val names = remember(locale) { ListFormatter.getInstance(locale) }
    val read = stringResource(R.string.settings_read)
    val open = stringResource(R.string.settings_open)
    val openPage = rememberWebPageOpener()
    SubPage(
        Destination.Licences,
        stringResource(R.string.licences_title),
        navigator::back,
    ) { padding ->
        SettingsListContent(
            state = libraries,
            emptyText = stringResource(R.string.licences_empty),
            errorText = stringResource(R.string.licences_error),
            onRetry = model::retry,
            padding = padding,
        ) { items ->
            val licences = items.spdxLicences()
            val linked = items.linkedLicences()
            val texts = licences.size + linked.size
            item(key = INTRO_KEY) {
                Text(
                    stringResource(R.string.licences_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier =
                        Modifier.padding(
                            start = Dimens.pageMargin,
                            end = Dimens.pageMargin,
                            bottom = 8.dp,
                        ),
                )
            }
            item(key = TEXTS_KEY) {
                GroupHeader(stringResource(R.string.licences_texts), overGroup = true)
            }
            itemsIndexed(licences, key = { _, it -> "$LICENCE_KEY ${it.identifier}" }) {
                index,
                licence ->
                GroupItem(GroupPlace.of(index, texts)) {
                    ListRow(
                        headline = licence.name,
                        supporting = licence.identifier,
                        onClick = {
                            navigator.navigate(Destination.LicenceText(licence.identifier))
                        },
                        onClickLabel = read,
                    )
                }
            }
            itemsIndexed(linked, key = { _, it -> "$LICENCE_KEY ${it.url}" }) { index, licence ->
                val address = licence.url.orEmpty()
                GroupItem(GroupPlace.of(licences.size + index, texts)) {
                    ListRow(
                        headline = licence.name.orEmpty(),
                        supporting = address.removePrefix("https://"),
                        trailing = { OpensInBrowser() },
                        onClick = { openPage(address) },
                        onClickLabel = open,
                    )
                }
            }
            item(key = LIBRARIES_KEY) {
                GroupHeader(stringResource(R.string.licences_libraries), overGroup = true)
            }
            itemsIndexed(
                items,
                key = { _, it -> "${it.groupId}:${it.artifactId}:${it.version}" },
            ) { index, library ->
                val line =
                    stringResource(
                        R.string.licences_library,
                        "${library.groupId}:${library.artifactId}:${library.version}",
                        names.format(library.licenceNames),
                    )
                GroupItem(GroupPlace.of(index, items.size)) {
                    ListRow(
                        headline = library.shownName,
                        // Each notice is a paragraph of its own under the line.
                        supporting =
                            (listOf(line) + library.notices.map { stringResource(it) })
                                .joinToString("\n"),
                    )
                }
            }
        }
    }
}

/**
 * A list page under [SubPage], in any of its [state]s ([ListStateContent]): the states fill the
 * area the page's [padding] leaves, and the list's [content] scrolls under the system bars at the
 * bottom, clear of them at its end.
 */
@Composable
internal fun <T> SettingsListContent(
    state: ListState<T>,
    emptyText: String,
    errorText: String,
    onRetry: () -> Unit,
    padding: PaddingValues,
    content: LazyListScope.(items: T) -> Unit,
) {
    ListStateContent(
        state = state,
        emptyText = emptyText,
        errorText = errorText,
        onRetry = onRetry,
        modifier = Modifier.fillMaxSize().padding(padding.withoutBottom()),
    ) { items ->
        LazyColumn(
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
            modifier = Modifier.fillMaxSize(),
        ) {
            content(items)
        }
    }
}

/**
 * The keys of the line over the list, the two group headers and the licences: no library's
 * coordinates, which hold a colon and no space, can be one of them.
 */
private const val INTRO_KEY = "intro"
private const val TEXTS_KEY = "texts"
private const val LIBRARIES_KEY = "libraries"
private const val LICENCE_KEY = "licence"
