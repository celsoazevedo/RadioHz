package com.celsoazevedo.radiohz.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.appVersionName
import com.celsoazevedo.radiohz.ui.components.Group
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.OpensInBrowser
import com.celsoazevedo.radiohz.ui.components.SnackbarMessage
import com.celsoazevedo.radiohz.ui.components.SubPage
import com.celsoazevedo.radiohz.ui.components.SwitchRow
import com.celsoazevedo.radiohz.ui.components.TonalIcon
import com.celsoazevedo.radiohz.ui.components.rememberWebPageOpener
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator
import com.celsoazevedo.radiohz.ui.theme.Dimens
import java.time.LocalDateTime

/**
 * About (docs/features/settings-and-menu.md, about): the app's icon, name and version at the top,
 * then four groups, each item with its icon: the source code, Report a problem, the project's issue
 * tracker, the privacy policy and the licence, which opens its text; under "Debug", the debug log's
 * switch and, while it is on, Export debug log, which opens the system file picker to save it;
 * under "Sources", the directories the stations come from, Radio Browser and the Icecast directory,
 * each by its address; and under "More", the open-source licences of the libraries. The source
 * code, the issue tracker, the privacy policy and the directories open in the browser; nothing is
 * downloaded.
 */
@Composable
fun AboutScreen(model: AboutViewModel, navigator: Navigator) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clock = LocalClock.current
    val version = remember(context) { appVersionName(context) }
    val openPage = rememberWebPageOpener()
    val open = stringResource(R.string.settings_open)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DEBUG_LOG_TYPE)) {
            model.save(it?.toString())
        }

    SnackbarMessage(state.message?.let { stringResource(it) }, model::messageShown)

    SubPage(Destination.About, stringResource(R.string.menu_about), navigator::back) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimens.groupsEnd),
        ) {
            AboutHeader(version)
            Group {
                item {
                    ListRow(
                        headline = stringResource(R.string.about_source_code),
                        supporting = SOURCE_CODE_ADDRESS.removePrefix("https://"),
                        leading = { TonalIcon(R.drawable.ic_code) },
                        trailing = { OpensInBrowser() },
                        onClick = { openPage(SOURCE_CODE_ADDRESS) },
                        onClickLabel = open,
                    )
                }
                item {
                    ListRow(
                        headline = stringResource(R.string.about_report_problem),
                        supporting = stringResource(R.string.about_report_problem_detail),
                        leading = { TonalIcon(R.drawable.ic_bug_report) },
                        trailing = { OpensInBrowser() },
                        onClick = { openPage(ISSUES_ADDRESS) },
                        onClickLabel = open,
                    )
                }
                item {
                    ListRow(
                        headline = stringResource(R.string.about_privacy_policy),
                        supporting = stringResource(R.string.about_privacy_policy_detail),
                        leading = { TonalIcon(R.drawable.ic_shield) },
                        trailing = { OpensInBrowser() },
                        onClick = { openPage(PRIVACY_POLICY_ADDRESS) },
                        onClickLabel = open,
                    )
                }
                item {
                    ListRow(
                        headline = stringResource(R.string.about_licence),
                        supporting = APP_LICENCE,
                        leading = { TonalIcon(R.drawable.ic_description) },
                        onClick = { navigator.navigate(Destination.LicenceText(APP_LICENCE)) },
                        onClickLabel = stringResource(R.string.settings_read),
                    )
                }
            }
            Group(heading = stringResource(R.string.about_debug)) {
                item {
                    SwitchRow(
                        label = stringResource(R.string.about_debug_log),
                        checked = state.debugLog,
                        onCheckedChange = model::setDebugLog,
                        description = stringResource(R.string.about_debug_log_detail),
                        icon = R.drawable.ic_notes,
                    )
                }
                item(visible = state.debugLog) {
                    ListRow(
                        headline = stringResource(R.string.about_export_debug_log),
                        leading = { TonalIcon(R.drawable.ic_file_export) },
                        onClick = {
                            openPicker(model::noFilePicker) {
                                picker.launch(debugLogFileName(LocalDateTime.now(clock)))
                            }
                        },
                        onClickLabel = stringResource(R.string.about_save_action),
                    )
                }
            }
            Group(heading = stringResource(R.string.settings_sources)) {
                item {
                    ListRow(
                        headline = stringResource(R.string.sources_radio_browser),
                        supporting = RADIO_BROWSER_SHOWN_ADDRESS,
                        leading = { TonalIcon(R.drawable.ic_public) },
                        trailing = { OpensInBrowser() },
                        onClick = { openPage(RADIO_BROWSER_ADDRESS) },
                        onClickLabel = open,
                    )
                }
                item {
                    ListRow(
                        headline = stringResource(R.string.sources_icecast),
                        supporting = ICECAST_DIRECTORY_ADDRESS.removePrefix("https://"),
                        leading = { TonalIcon(R.drawable.ic_radio) },
                        trailing = { OpensInBrowser() },
                        onClick = { openPage(ICECAST_DIRECTORY_ADDRESS) },
                        onClickLabel = open,
                    )
                }
            }
            Group(heading = stringResource(R.string.about_more)) {
                item {
                    ListRow(
                        headline = stringResource(R.string.licences_title),
                        supporting = stringResource(R.string.about_licences_detail),
                        leading = { TonalIcon(R.drawable.ic_info_i) },
                        onClick = { navigator.navigate(Destination.Licences) },
                        onClickLabel = open,
                    )
                }
            }
        }
    }
}

/**
 * About's header, centred: the app's icon over its name and [version]. TalkBack reads it once, as
 * the name and the version, its focus around them alone, not the page's width; the icon is a
 * picture only.
 */
@Composable
private fun AboutHeader(version: String) {
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = Dimens.pageMargin)
            .padding(top = 12.dp, bottom = 14.dp)
            .wrapContentWidth()
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon()
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            stringResource(R.string.about_version, version),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * The app's icon as a launcher shows it, drawn from the two layers of its adaptive icon
 * (res/mipmap-anydpi/ic_launcher.xml): the middle 72 dp of their 108 dp canvas, in a rounded
 * square. A picture only, so it has no semantics.
 */
@Composable
private fun AppIcon() {
    val background = painterResource(R.drawable.ic_launcher_background)
    val foreground = painterResource(R.drawable.ic_launcher_foreground)
    Canvas(Modifier.size(88.dp).clip(RoundedCornerShape(percent = 30))) {
        // The layers' canvas at the scale that makes its middle the whole icon.
        val canvas = size * (LAYER_CANVAS_DP / LAYER_SHOWN_DP)
        translate((size.width - canvas.width) / 2, (size.height - canvas.height) / 2) {
            with(background) { draw(canvas) }
            with(foreground) { draw(canvas) }
        }
    }
}

/** The side of an adaptive icon's layers. */
private const val LAYER_CANVAS_DP = 108f

/** What a launcher shows of an adaptive icon's layers, inside its mask: the middle 72 dp. */
private const val LAYER_SHOWN_DP = 72f
