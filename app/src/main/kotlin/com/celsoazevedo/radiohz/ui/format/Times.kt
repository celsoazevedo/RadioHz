package com.celsoazevedo.radiohz.ui.format

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.PhoneClock
import com.celsoazevedo.radiohz.data.model.RecordingLimit
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.util.Locale

/**
 * The clock screens read the time from: the phone's, in the time zone it is set to when read. Tests
 * provide a fixed one (docs/testing.md: a clock at `SampleData.NOW` in UTC).
 */
val LocalClock = staticCompositionLocalOf<Clock> { PhoneClock }

/**
 * Times of day and days, as the phone shows them: in [locale], in [zone], following its 12 or
 * 24-hour setting ([is24Hour]), with "Today" and "Yesterday" relative to [today]. Screens get one
 * from [rememberTimeFormats].
 */
class TimeFormats(
    private val resources: Resources,
    locale: Locale,
    private val zone: ZoneId,
    is24Hour: Boolean,
    private val today: LocalDate,
) {
    private val digits = DecimalStyle.of(locale)
    private val time = formatter(locale, if (is24Hour) "Hm" else "hm")
    private val dayThisYear = formatter(locale, "EEEdMMM")
    private val dayOtherYear = formatter(locale, "EEEdMMMy")

    private fun formatter(locale: Locale, skeleton: String) =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
            .withDecimalStyle(digits)

    /** The time of day: "18:20", or "6:20 pm" with the 12-hour setting. */
    fun time(instant: Instant): String = time.format(instant.atZone(zone))

    /** A time of day on no day in particular, as an alarm's: "06:30", or "6:30 am". */
    fun time(time: LocalTime): String = this.time.format(time)

    /** A day heading: "Today", "Yesterday", "Thu 3 Dec", or "Mon, 29 Dec 2025" in another year. */
    fun day(instant: Instant): String {
        val date = instant.atZone(zone).toLocalDate()
        return when (date) {
            today -> resources.getString(R.string.day_today)
            today.minusDays(1) -> resources.getString(R.string.day_yesterday)
            else -> (if (date.year == today.year) dayThisYear else dayOtherYear).format(date)
        }
    }

    /** The day by its date, today too: "Thu 3 Dec". */
    fun date(instant: Instant): String = dayThisYear.format(instant.atZone(zone))

    /** A day and a time: "Today, 18:32". */
    fun dayAndTime(instant: Instant): String =
        resources.getString(R.string.day_and_time, day(instant), time(instant))

    /** A span of time with a plain hyphen: "18:20 - 19:05", or "21:00 - now" when [end] is null. */
    fun range(start: Instant, end: Instant?): String =
        if (end == null) resources.getString(R.string.time_range_now, time(start))
        else resources.getString(R.string.time_range, time(start), time(end))

    /** A day and a span: "Today, 18:20 - 19:05". */
    fun dayAndRange(start: Instant, end: Instant?): String =
        resources.getString(R.string.day_and_time, day(start), range(start, end))
}

/**
 * The [TimeFormats] for the phone's locale, the clock's time zone and the phone's 12 or 24-hour
 * setting, with today taken from [LocalClock]. The setting, the time zone and today are read again
 * each time the activity starts, as on returning from Android's settings, after travelling or on
 * opening the app after midnight: none of these changes redraws anything by itself. They are read
 * again too each time the caller is drawn again, and a change of any makes new formats, so that
 * what is drawn after a change, as in split screen beside the settings, follows it. A list makes
 * one and passes it to its rows.
 */
@Composable
fun rememberTimeFormats(): TimeFormats {
    // Read so that the caller is drawn again, and reads the rest again, when the activity starts.
    val started =
        LocalLifecycleOwner.current.lifecycle
            .currentStateAsState()
            .value
            .isAtLeast(Lifecycle.State.STARTED)
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val clock = LocalClock.current
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val zone = clock.zone
    val today = clock.instant().atZone(zone).toLocalDate()
    return remember(resources, locale, zone, is24Hour, today, started) {
        TimeFormats(resources, locale, zone, is24Hour, today)
    }
}

/**
 * Each length Recording limit allows, as Settings › Recording options names it in its row and its
 * window, and as the question before a recording starts names the limit set: "6 hours".
 */
@get:StringRes
val RecordingLimit.label: Int
    get() =
        when (this) {
            RecordingLimit.SixHours -> R.string.recording_limit_6_hours
            RecordingLimit.TwelveHours -> R.string.recording_limit_12_hours
            RecordingLimit.TwentyFourHours -> R.string.recording_limit_24_hours
            RecordingLimit.FortyEightHours -> R.string.recording_limit_48_hours
            RecordingLimit.NoLimit -> R.string.recording_limit_none
        }
