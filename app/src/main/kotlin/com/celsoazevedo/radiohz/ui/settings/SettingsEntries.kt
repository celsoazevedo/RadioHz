package com.celsoazevedo.radiohz.ui.settings

import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.celsoazevedo.radiohz.AppGraph
import com.celsoazevedo.radiohz.ui.components.DeleteHistoryViewModel
import com.celsoazevedo.radiohz.ui.navigation.Destination
import com.celsoazevedo.radiohz.ui.navigation.Navigator

/** Registers the pages the app menu opens (docs/features/settings-and-menu.md). */
fun EntryProviderScope<NavKey>.settingsEntries(graph: AppGraph, navigator: Navigator) {
    entry<Destination.Settings> {
        val model = viewModel {
            SettingsViewModel(
                graph.settings,
                graph.favourites,
                graph.cache,
                graph.icecast,
                graph.backup,
                graph.recordings,
                graph.player,
            )
        }
        val deleteHistory = viewModel {
            DeleteHistoryViewModel(
                graph.history,
                graph.recordings,
                graph.player,
                createSavedStateHandle(),
            )
        }
        SettingsScreen(model, deleteHistory, navigator)
    }
    entry<Destination.Appearance> {
        val model = viewModel { AppearanceViewModel(graph.settings) }
        AppearanceScreen(model, navigator)
    }
    entry<Destination.Language> { LanguageScreen(navigator) }
    entry<Destination.Country> {
        val model = viewModel { CountryViewModel(graph.settings, graph.references) }
        CountryScreen(model, navigator)
    }
    entry<Destination.Sources> {
        val model = viewModel {
            SourcesViewModel(
                graph.ownStations,
                graph.settings,
                graph.icecast,
                graph.alarms,
                createSavedStateHandle(),
            )
        }
        SourcesScreen(model, navigator)
    }
    entry<Destination.Playback> {
        val model = viewModel { PlaybackViewModel(graph.settings) }
        PlaybackScreen(model, navigator)
    }
    entry<Destination.RecordingOptions> {
        val model = viewModel {
            RecordingOptionsViewModel(graph.settings, graph.recordings, graph.player)
        }
        RecordingOptionsScreen(model, navigator)
    }
    entry<Destination.AlarmDefaults> {
        val model = viewModel { AlarmDefaultsViewModel(graph.settings) }
        AlarmDefaultsScreen(model, navigator)
    }
    entry<Destination.CastOptions> {
        val model = viewModel { CastOptionsViewModel(graph.settings) }
        CastOptionsScreen(model, navigator)
    }
    entry<Destination.ExportBackup> {
        val resolver = LocalContext.current.applicationContext.contentResolver
        val model = viewModel {
            ExportBackupViewModel(graph.backup, graph.favourites, ContentDocuments(resolver))
        }
        ExportBackupScreen(model, navigator)
    }
    entry<Destination.ImportBackup> {
        val resolver = LocalContext.current.applicationContext.contentResolver
        val model = viewModel { ImportBackupViewModel(graph.backup, ContentDocuments(resolver)) }
        ImportBackupScreen(model, navigator)
    }
    entry<Destination.AddStation> { AddStationScreen(navigator) }
    entry<Destination.StationForm> { key ->
        val model = viewModel {
            StationFormViewModel(
                key.stationId,
                graph.ownStations,
                graph.streamCheck,
                createSavedStateHandle(),
            )
        }
        StationFormScreen(model, key, navigator)
    }
    entry<Destination.EditStation> { key ->
        val model = viewModel {
            StationEditViewModel(
                key.stationId,
                graph.stationEdits,
                graph.ownStations,
                createSavedStateHandle(),
            )
        }
        StationEditScreen(model, key, navigator)
    }
    entry<Destination.Help> { HelpScreen(navigator) }
    entry<Destination.About> {
        val context = LocalContext.current.applicationContext
        val model = viewModel {
            AboutViewModel(
                graph.settings,
                ContentDocuments(context.contentResolver),
                { debugLogHeader(context) },
            )
        }
        AboutScreen(model, navigator)
    }
    entry<Destination.Licences> {
        val assets = LocalContext.current.applicationContext.assets
        val model = viewModel { ReadingViewModel({ readLibraries(assets.open(LICENCES_ASSET)) }) }
        LicencesScreen(model, navigator)
    }
    entry<Destination.LicenceText> { key ->
        val assets = LocalContext.current.applicationContext.assets
        val model = viewModel {
            ReadingViewModel({ readParagraphs(assets.open(licenceTextAsset(key.licence))) })
        }
        LicenceTextScreen(key.licence, model, navigator)
    }
}
