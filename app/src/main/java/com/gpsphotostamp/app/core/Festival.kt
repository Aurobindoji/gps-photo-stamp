package com.gpsphotostamp.app.core

import java.util.Calendar
import java.util.Locale

/**
 * Festivals that get their own launcher icon, on the day before and on the day itself.
 * [alias] is the launcher entry in the manifest; version 1 used the same names.
 */
enum class Festival(val alias: String) {
    HOLI("LauncherHoli"),
    DIWALI("LauncherDiwali"),
    EID("LauncherEid"),
    CHRISTMAS("LauncherChristmas"),
    NEW_YEAR("LauncherNewYear");

    companion object {
        const val DEFAULT_ALIAS = "LauncherDefault"

        // Moving festivals. Eid can shift by a day with the moon. Extend the lists before 2031 ends.
        private val HOLI_DAYS = setOf("2027-03-22", "2028-03-11", "2029-03-01", "2030-03-20", "2031-03-09")
        private val DIWALI_DAYS = setOf("2027-10-29", "2028-10-17", "2029-11-05", "2030-10-26", "2031-11-14")
        private val EID_DAYS = setOf("2027-03-10", "2028-02-27", "2029-02-15", "2030-02-05", "2031-01-25")

        fun on(day: Calendar): Festival? = exactlyOn(day) ?: exactlyOn(day.plusDays(1))

        /** Just after the next midnight at which the icon has to change. */
        fun nextChange(now: Calendar): Calendar {
            val current = on(now)
            var day = now
            do { day = day.plusDays(1) } while (on(day) == current)   // New Year comes every year, so this ends
            return day.apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 30)
                set(Calendar.MILLISECOND, 0)
            }
        }

        private fun exactlyOn(day: Calendar): Festival? {
            val date = String.format(
                Locale.US, "%04d-%02d-%02d",
                day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH),
            )
            return when {
                date.endsWith("-12-25") -> CHRISTMAS
                date.endsWith("-01-01") -> NEW_YEAR
                date in HOLI_DAYS -> HOLI
                date in DIWALI_DAYS -> DIWALI
                date in EID_DAYS -> EID
                else -> null
            }
        }

        private fun Calendar.plusDays(days: Int): Calendar =
            (clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, days) }
    }
}
