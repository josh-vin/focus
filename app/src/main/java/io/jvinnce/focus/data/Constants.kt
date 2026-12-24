package io.jvinnce.focus.data

object Constants {
    const val LONG_PRESS_DELAY_MS = 500L
    const val MIN_ANIM_REFRESH_RATE = 30f

    object DateTime {
        const val OFF = 0
        const val ON = 1
        const val DATE_ONLY = 2

        fun isTimeVisible(dateTimeVisibility: Int) = dateTimeVisibility == ON
        fun isDateVisible(dateTimeVisibility: Int) = dateTimeVisibility == ON || dateTimeVisibility == DATE_ONLY
    }
}
