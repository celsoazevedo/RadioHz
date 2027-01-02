package com.celsoazevedo.radiohz.ui.settings

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.celsoazevedo.radiohz.BuildConfig
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.DEBUG_LOG_TIME
import com.celsoazevedo.radiohz.data.DebugLog
import com.celsoazevedo.radiohz.data.SettingsRepository
import com.celsoazevedo.radiohz.data.appVersionName
import com.celsoazevedo.radiohz.data.validation.savedFileName
import com.celsoazevedo.radiohz.ui.components.launchWrite
import com.celsoazevedo.radiohz.ui.components.stateForPage
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What About shows that can change (docs/features/settings-and-menu.md, about). */
data class AboutState(
    /** Whether the debug log is on. */
    val debugLog: Boolean = false,
    /** A one-off message for the snackbar; null once it has shown. */
    @StringRes val message: Int? = null,
)

/**
 * The logic of About's debug log: its switch, written to [settings], and Export debug log, which
 * writes the log, after [header], to the document the file picker gives, opened through [documents]
 * on [io].
 */
class AboutViewModel(
    private val settings: SettingsRepository,
    private val documents: Documents,
    private val header: () -> String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val message = MutableStateFlow<Int?>(null)

    val state: StateFlow<AboutState> =
        combine(settings.debugLog, message, ::AboutState).stateForPage(viewModelScope, AboutState())

    /** Switches the debug log on or off; a failure says so in [AboutState.message]. */
    fun setDebugLog(on: Boolean) = launchWrite({ message.value = it }) { settings.setDebugLog(on) }

    /**
     * Writes the debug log to the document at [address], which the file picker gave; null when the
     * picker was closed without one, which does nothing. A save that fails deletes the document it
     * opened, or one the picker made for it, which is empty, so that no part of a log is left; a
     * file the user chose to replace, which it did not open, is kept as it was. It runs to its end
     * even if the page is left meanwhile, so that no document is left empty.
     */
    fun save(address: String?) {
        if (address == null) return
        viewModelScope.launch {
            message.value =
                withContext(io + NonCancellable) {
                    val made = documents.size(address) == 0L
                    var opened = false
                    try {
                        documents.openOutput(address).use {
                            opened = true
                            DebugLog.writeReport(it, header())
                        }
                        R.string.about_debug_log_saved
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (made || opened) documents.delete(address)
                        R.string.about_debug_log_not_saved
                    }
                }
        }
    }

    /** The device has no file picker to save the debug log with. */
    fun noFilePicker() {
        message.value = R.string.settings_no_file_picker
    }

    /** The message has shown. */
    fun messageShown() {
        message.value = null
    }
}

/**
 * The name Export debug log suggests for a file saved at [at], local time:
 * `RadioHz_Log_YYYYMMDD-HHMMSS.txt` (docs/data.md, names of saved files).
 */
internal fun debugLogFileName(at: LocalDateTime) = savedFileName("Log", at, "txt")

/** The type of the debug log's file, plain text. */
internal const val DEBUG_LOG_TYPE = "text/plain"

/**
 * The first lines of the debug log the user saves: the app's version, flavour and build type,
 * Android's version and API level, the device's maker and model, and when it was saved.
 */
internal fun debugLogHeader(context: Context): String =
    """
    RadioHz debug log
    Version: ${appVersionName(context)}, ${BuildConfig.FLAVOR}, ${BuildConfig.BUILD_TYPE}
    Android: ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}
    Device: ${Build.MANUFACTURER} ${Build.MODEL}
    Saved: ${LocalDateTime.now().format(DEBUG_LOG_TIME)}
    """
        .trimIndent()
