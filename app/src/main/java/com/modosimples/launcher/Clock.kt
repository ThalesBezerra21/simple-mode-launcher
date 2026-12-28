package com.modosimples.launcher

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar

/** The current time, for the whole app: the tests put [source] at the time they need. */
object Clock {
    @Volatile var source: () -> Long = System::currentTimeMillis

    fun now(): Long = source()
    fun today(): LocalDate = local().toLocalDate()
    fun time(): LocalTime = local().toLocalTime()
    fun calendar(): Calendar = Calendar.getInstance().apply { timeInMillis = now() }

    private fun local(): ZonedDateTime = Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault())
}
