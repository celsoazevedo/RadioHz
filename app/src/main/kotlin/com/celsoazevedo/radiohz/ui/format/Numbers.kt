package com.celsoazevedo.radiohz.ui.format

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.text.MeasureFormat.FormatWidth.NARROW
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.annotation.PluralsRes
import java.text.NumberFormat
import java.util.Locale
import kotlin.time.Duration

/** The phone's locale for these resources, which numbers are formatted in. */
internal val Resources.locale: Locale
    get() = configuration.locales[0]

/** A count with its noun, from a plural resource: "1 file", "1,250 files". */
fun formatCount(resources: Resources, @PluralsRes noun: Int, count: Int): String =
    resources.getQuantityString(
        noun,
        count,
        NumberFormat.getIntegerInstance(resources.locale).format(count),
    )

/**
 * A size in bytes, in decimal units as Android shows them, in the locale's narrow units as ICU
 * gives them: "80kB", "12MB", "1.2GB"; "80kB" in German, "٥٩ك.ب" in Arabic. Below 10 of a unit it
 * keeps one decimal, dropped when it is zero. No space comes between the number and its unit in
 * any language, where the locale would put one, so that the size is short and never breaks across
 * lines; a space that groups digits, as in "1 250GB" in French, stays.
 */
fun formatSize(resources: Resources, bytes: Long): String {
    var value = bytes.toDouble().coerceAtLeast(0.0)
    var unit = 0
    // Moves up while the rounded number would read 1,000 or more.
    while (unit < SIZE_UNITS.lastIndex && value >= 999.5) {
        value /= 1000
        unit++
    }
    val number =
        android.icu.text.NumberFormat.getNumberInstance(resources.locale).apply {
            maximumFractionDigits = if (unit > 0 && value < 9.95) 1 else 0
        }
    val format = MeasureFormat.getInstance(resources.locale, NARROW, number)
    val size = format.format(Measure(value, SIZE_UNITS[unit]))
    return size.filterIndexed { index, char ->
        !char.isWhitespace() || betweenDigits(size, index)
    }
}

/** Whether the character at [index] of [text] has a digit on each side, as a grouping space has. */
private fun betweenDigits(text: String, index: Int): Boolean =
    text.getOrNull(index - 1)?.isDigit() == true && text.getOrNull(index + 1)?.isDigit() == true

/** The units of [formatSize], from bytes to gigabytes. */
private val SIZE_UNITS =
    listOf(MeasureUnit.BYTE, MeasureUnit.KILOBYTE, MeasureUnit.MEGABYTE, MeasureUnit.GIGABYTE)

/**
 * A length of time in the locale's own units, as ICU writes them at [width]: in English short, the
 * default, "2 hrs, 45 mins"; wide, as screen readers read it, "2 hours, 45 minutes"; narrow, "2h
 * 45m". Parts are rounded down: hours and minutes, a zero one left out, or seconds under a minute;
 * a length below zero, as a clock set back can give, reads as 0 seconds. Each number is joined to
 * its unit by no-break spaces, so that a line breaks only between the parts. In Japanese, which
 * writes it without spaces, the spaces are left out, "1時間30分", each number joined to its unit by a
 * word joiner.
 */
fun formatDuration(
    resources: Resources,
    duration: Duration,
    width: MeasureFormat.FormatWidth = MeasureFormat.FormatWidth.SHORT,
): String {
    val seconds = duration.inWholeSeconds.coerceAtLeast(0)
    val parts =
        listOf(
                Measure(seconds / 3600, MeasureUnit.HOUR),
                Measure(seconds / 60 % 60, MeasureUnit.MINUTE),
            )
            .filter { it.number.toLong() > 0 }
            .ifEmpty { listOf(Measure(seconds, MeasureUnit.SECOND)) }
            .toTypedArray()
    val format = MeasureFormat.getInstance(resources.locale, width)
    // ICU lists the parts as it formats each alone, so each is found in the whole as it is.
    val joined =
        parts.fold(format.formatMeasures(*parts)) { text, part ->
            val alone = format.format(part)
            text.replace(
                alone,
                alone.map { if (Character.isWhitespace(it)) '\u00A0' else it }.joinToString(""),
            )
        }
    // Japanese writes a length without spaces, "1時間30分", where ICU puts them, "1 時間 30 分":
    // a word joiner, which shows nothing, keeps each number with its unit instead.
    return if (resources.locale.language == JAPANESE) {
        joined.replace("\u00A0", "\u2060").filterNot { it.isWhitespace() }
    } else {
        joined
    }
}

private const val JAPANESE = "ja"

/**
 * A length of time as a clock reads it in [locale], for recordings and their timers: "0:42",
 * "12:48", "1:00:00"; with the locale's separator and digits, "12.48" in Finnish, "١٢:٤٨" in
 * Egyptian Arabic. Parts are rounded down; a length below zero reads "0:00".
 */
fun formatClock(duration: Duration, locale: Locale): String {
    val seconds = duration.inWholeSeconds.coerceAtLeast(0)
    val hours = seconds / 3600
    val minute = Measure(seconds / 60 % 60, MeasureUnit.MINUTE)
    val second = Measure(seconds % 60, MeasureUnit.SECOND)
    val clock = MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.NUMERIC)
    return if (hours > 0) clock.formatMeasures(Measure(hours, MeasureUnit.HOUR), minute, second)
    else clock.formatMeasures(Measure(seconds / 60, MeasureUnit.MINUTE), second)
}

/** A share in whole [percent], as the phone's locale writes it: "45%", "45 %" in French. */
fun formatPercent(resources: Resources, percent: Int): String =
    NumberFormat.getPercentInstance(resources.locale).format(percent / 100.0)
