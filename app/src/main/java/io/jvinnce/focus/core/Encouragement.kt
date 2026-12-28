package io.jvinnce.focus.core

import java.util.concurrent.TimeUnit

/**
 * What Focus says when someone thinks about loosening it or leaving. It only repeats their own words and
 * plain facts: no guilt, no guesses about them, and nothing leaves the phone.
 */
object Encouragement {

    /** The first day counts as day 1. 0 means Focus is off. */
    fun day(since: Long, now: Long): Int =
        if (since == 0L) 0 else TimeUnit.MILLISECONDS.toDays((now - since).coerceAtLeast(0)).toInt() + 1

    /** For moments when Focus itself would be switched off. */
    fun beforeLeaving(reason: String, day: Int): String = listOfNotNull(
        "Are you sure you don't want to keep focusing on what matters most to you?",
        reminder(reason),
        "You're on day $day with Focus.".takeIf { day > 1 },
    ).joinToString("\n\n")

    /** Their own words, or null if they wrote none. */
    fun reminder(reason: String): String? = reason.trim().takeIf { it.isNotEmpty() }?.let { "You wrote: “$it”" }

    fun progress(day: Int, letGo: Int): String = listOfNotNull(
        "Day $day with Focus",
        when (letGo) {
            0 -> null
            1 -> "Once, you decided you didn't need something after all"
            else -> "$letGo times, you decided you didn't need something after all"
        },
    ).joinToString("\n")

    fun afterTurningOff(days: Int): String = when {
        days > 1 -> "Focus is off. You had $days days with it, and that time was yours. It's here whenever you want it again."
        else -> "Focus is off. It's here whenever you want it again."
    }
}
