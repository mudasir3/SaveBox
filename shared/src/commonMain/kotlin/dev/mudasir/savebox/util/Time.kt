package dev.mudasir.savebox.util

import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

const val DAY_MS: Long = 24L * 60 * 60 * 1000

fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

/** "just now", "5m", "3h", "2d", "3w", or a short date for anything older. */
fun relativeTime(epochMillis: Long, now: Long = nowMillis()): String {
    val diff = now - epochMillis
    val minutes = diff / 60_000
    return when {
        diff < 0 -> formatShortDate(epochMillis)
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 60 * 24 -> "${minutes / 60}h ago"
        minutes < 60 * 24 * 7 -> "${minutes / (60 * 24)}d ago"
        minutes < 60 * 24 * 30 -> "${minutes / (60 * 24 * 7)}w ago"
        else -> formatShortDate(epochMillis)
    }
}

private val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

fun formatShortDate(epochMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): String {
    val dt = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    return "${dt.dayOfMonth} ${monthNames[dt.monthNumber - 1]} ${dt.year}"
}

fun formatDateTime(epochMillis: Long, zone: TimeZone = TimeZone.currentSystemDefault()): String {
    val dt = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    val hour12 = if (dt.hour % 12 == 0) 12 else dt.hour % 12
    val amPm = if (dt.hour < 12) "AM" else "PM"
    val minute = dt.minute.toString().padStart(2, '0')
    return "${dt.dayOfMonth} ${monthNames[dt.monthNumber - 1]}, $hour12:$minute $amPm"
}

enum class ReminderPreset(val label: String) {
    TONIGHT("Tonight, 8 PM"),
    TOMORROW("Tomorrow, 9 AM"),
    WEEKEND("Saturday, 10 AM"),
    NEXT_WEEK("Next Monday, 9 AM");

    fun resolve(now: Long = nowMillis(), zone: TimeZone = TimeZone.currentSystemDefault()): Long {
        val current = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone)
        val today = current.date
        val target: LocalDateTime = when (this) {
            TONIGHT -> {
                val tonight = today.atTime(20, 0)
                if (current.time < LocalTime(20, 0)) tonight else today.plus(1, DateTimeUnit.DAY).atTime(20, 0)
            }
            TOMORROW -> today.plus(1, DateTimeUnit.DAY).atTime(9, 0)
            WEEKEND -> {
                var d = today.plus(1, DateTimeUnit.DAY)
                while (d.dayOfWeek != DayOfWeek.SATURDAY) d = d.plus(1, DateTimeUnit.DAY)
                d.atTime(10, 0)
            }
            NEXT_WEEK -> {
                var d = today.plus(1, DateTimeUnit.DAY)
                while (d.dayOfWeek != DayOfWeek.MONDAY) d = d.plus(1, DateTimeUnit.DAY)
                d.atTime(9, 0)
            }
        }
        return target.toInstant(zone).toEpochMilliseconds()
    }
}
