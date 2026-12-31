package com.celsoazevedo.radiohz.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.model.Alarm
import com.celsoazevedo.radiohz.data.model.Song
import com.celsoazevedo.radiohz.data.model.StationEdit
import com.celsoazevedo.radiohz.playback.CastSent
import com.celsoazevedo.radiohz.playback.FakeAlarmControls
import com.celsoazevedo.radiohz.playback.PlayerItem
import com.celsoazevedo.radiohz.playback.RingingAlarm
import com.celsoazevedo.radiohz.playback.SongState
import com.celsoazevedo.radiohz.playback.cast.CastDevice
import com.celsoazevedo.radiohz.testing.RecordingNavigator
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.testing.TestAppGraph
import com.celsoazevedo.radiohz.testing.UiDispatcherReset
import com.celsoazevedo.radiohz.testing.assertLinesAtTheStart
import com.celsoazevedo.radiohz.ui.alarms.AlarmStationViewModel
import com.celsoazevedo.radiohz.ui.alarms.AlarmsScreen
import com.celsoazevedo.radiohz.ui.alarms.AlarmsViewModel
import com.celsoazevedo.radiohz.ui.alarms.RingingBar
import com.celsoazevedo.radiohz.ui.alarms.RingingScreen
import com.celsoazevedo.radiohz.ui.components.GroupHeader
import com.celsoazevedo.radiohz.ui.components.ListRow
import com.celsoazevedo.radiohz.ui.components.SheetHeader
import com.celsoazevedo.radiohz.ui.components.StationRow
import com.celsoazevedo.radiohz.ui.components.SubPageHeader
import com.celsoazevedo.radiohz.ui.components.TotalCard
import com.celsoazevedo.radiohz.ui.components.showComponents
import com.celsoazevedo.radiohz.ui.history.showSession
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.player.showNowPlaying
import com.celsoazevedo.radiohz.ui.player.showStationDetails
import com.celsoazevedo.radiohz.ui.recordings.showRecordings
import com.celsoazevedo.radiohz.ui.settings.FormTextField
import com.celsoazevedo.radiohz.ui.settings.LogoGroup
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A name, a song or other text from outside the app that takes two lines or more keeps its own
 * direction and lines up with the page's start edge, wherever it shows at that edge
 * (docs/design-system.md, type): each place with a Latin text in an Arabic page, and the shared
 * rows with an Arabic text in an English page too.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ar-rEG-ldrtl-w360dp-h800dp-xhdpi")
class TextAtTheStartTest {
    private val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(UiDispatcherReset()).around(compose)

    private val station = SampleData.harbourJazz.copy(name = LATIN)
    private val graph = TestAppGraph()

    private fun string(id: Int, vararg values: Any): String =
        ApplicationProvider.getApplicationContext<Application>().getString(id, *values)

    private fun assertLatinAtTheStart(text: String = LATIN) =
        compose.assertLinesAtTheStart(text, ResolvedTextDirection.Ltr, LayoutDirection.Rtl)

    private fun assertArabicAtTheStart() =
        compose.assertLinesAtTheStart(ARABIC, ResolvedTextDirection.Rtl, LayoutDirection.Ltr)

    @Test fun aRowsLines() = rows { assertLatinAtTheStart() }

    @Test
    @Config(qualifiers = "en-rGB-ldltr-w360dp-h800dp-xhdpi")
    fun aRowsLinesInArabicOnAnEnglishPage() = rows(ARABIC) { assertArabicAtTheStart() }

    private fun rows(text: String = LATIN, check: () -> Unit) {
        compose.showComponents {
            StationRow(station.copy(name = text), false, {}, {})
            ListRow(text, supporting = text)
            ListRow("A", supporting = text, supportingChanges = true)
        }
        check()
    }

    @Test
    fun theHeaders() {
        compose.showComponents {
            SubPageHeader(LATIN, onBack = {})
            GroupHeader(LATIN)
            SheetHeader("A", R.drawable.ic_close, "B", {}, supporting = LATIN)
        }
        assertLatinAtTheStart()
    }

    @Test
    fun theRecordingsFolder() {
        compose.showComponents {
            TotalCard(1_000_000, 1, 12.minutes, null, LATIN, {}, Modifier.width(300.dp))
        }
        assertLatinAtTheStart()
    }

    @Test
    fun nowPlayingsStationAndSong() {
        graph.player.state.value =
            SampleData.playing.copy(
                item = PlayerItem.LiveStation(station),
                song = SongState.Known(Song("$LATIN - $LATIN", artist = LATIN, title = LATIN)),
            )
        compose.showNowPlaying(graph)
        assertLatinAtTheStart()
    }

    @Test
    fun theCastSheetsStation() {
        graph.player.state.value =
            SampleData.playing.copy(
                item = PlayerItem.LiveStation(station),
                castSent = CastSent.FromStation,
            )
        graph.player.cast.choose(CastDevice("tv", "TV", null))
        compose.showNowPlaying(graph)
        val casting = string(R.string.cast_button_on, "\u2068TV\u2069")
        compose.onAllNodesWithContentDescription(casting).onFirst().performClick()
        assertLatinAtTheStart()
    }

    @Test
    fun anEditedFieldsSource() {
        graph.stations.put(station)
        graph.stationEdits.put(StationEdit(station.id, name = "A"))
        compose.showStationDetails(graph, station.id)
        assertLatinAtTheStart(string(R.string.edited_radio_browser_value, "\u2068$LATIN\u2069"))
    }

    @Test
    fun theStationFormsLines() {
        compose.showComponents {
            Column {
                FormTextField(
                    rememberTextFieldState(),
                    label = "A",
                    icon = R.drawable.ic_close,
                    error = null,
                    keyboard = KeyboardOptions.Default,
                    supporting = LATIN,
                )
                LogoGroup(SampleData.nowherePop, LATIN, "", {}, {}, {})
            }
        }
        assertLatinAtTheStart()
    }

    @Test
    fun theRecordingUnderWay() {
        graph.recordingIndex.put(SampleData.recordingInProgress.copy(station = station))
        graph.player.state.value = SampleData.recording
        compose.showRecordings(graph)
        assertLatinAtTheStart()
    }

    @Test
    fun aSessionsStation() {
        graph.history.put(SampleData.sessionNoSongInfo.copy(station = station))
        compose.showSession(graph, SampleData.sessionNoSongInfo.id)
        assertLatinAtTheStart()
    }

    @Test
    fun anAlarmsStation() {
        graph.stations.put(station)
        runBlocking { graph.alarms.save(alarm) }
        compose.showComponents { Alarms() }
        assertLatinAtTheStart()
    }

    @Composable
    private fun Alarms() {
        val model = viewModel {
            AlarmsViewModel(graph.alarms, graph.alarmControls, graph.settings)
        }
        val stations = viewModel {
            AlarmStationViewModel(graph.stations, graph.ownStations, graph.favourites)
        }
        AlarmsScreen(model, stations, Destination.Alarms, RecordingNavigator())
    }

    private val alarm = Alarm(stationId = station.id, hour = 7, minute = 0)
    private val ringing = RingingAlarm(alarm, station, phoneSound = false)

    @Test
    fun theRingingAlarmsStationOverTheApp() {
        val controls = FakeAlarmControls().apply { ringing.value = this@TextAtTheStartTest.ringing }
        compose.showComponents { RingingBar(controls, {}) }
        assertLatinAtTheStart()
    }

    @Test
    fun theRingingAlarmsStationAndSong() {
        compose.showComponents {
            RingingScreen(ringing, Song(LATIN, artist = null, title = null), {}, {}, {})
        }
        assertLatinAtTheStart()
    }

    private companion object {
        /** Text as long as names from outside can be: two lines or more everywhere. */
        const val LATIN = "The Northern Valleys Community Broadcasting Association Evening Service"
        const val ARABIC =
            "إذاعة الوادي الشمالي المجتمعية للمستمعين في ساعات الليل المتأخرة والعاملين ليلا"
    }
}
