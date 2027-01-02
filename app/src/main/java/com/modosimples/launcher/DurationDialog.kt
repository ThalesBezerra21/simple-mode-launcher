package com.modosimples.launcher

import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import java.util.Calendar
import java.util.Locale

/** Asks for how long a mode stays on (focus mode and normal mode). */
object DurationDialog {

    private val MINUTES = listOf(15, 30, 60, 120, 240)

    /** [name]: what is going to be turned on. [onChosen] gets the end time, or null = until it's turned off. */
    fun show(ctx: Context, name: String, onChosen: (until: Long?) -> Unit): AlertDialog {
        val format = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.WIDE)
        val labels = MINUTES.map {
            format.format(if (it < 60) Measure(it, MeasureUnit.MINUTE) else Measure(it / 60, MeasureUnit.HOUR))
        } + ctx.getString(R.string.focus_choose_time) + ctx.getString(R.string.focus_until_off)
        return AlertDialog.Builder(ctx)
            .setTitle(ctx.getString(R.string.focus_how_long, name))
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    in MINUTES.indices -> onChosen(Clock.now() + MINUTES[which] * 60_000L)
                    MINUTES.size -> chooseEndTime(ctx, onChosen)
                    else -> onChosen(null)
                }
            }
            .setNegativeButton(ctx.getString(R.string.cancel), null)
            .show()
    }

    private fun chooseEndTime(ctx: Context, onChosen: (until: Long?) -> Unit) {
        val suggestion = Clock.calendar().apply { add(Calendar.HOUR_OF_DAY, 1) }
        TimePickerDialog(ctx, { _, hour, minute ->
            val end = Clock.calendar().apply {
                set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                // A time that has already passed today means tomorrow.
                if (timeInMillis <= Clock.now()) add(Calendar.DAY_OF_YEAR, 1)
            }
            onChosen(end.timeInMillis)
        }, suggestion.get(Calendar.HOUR_OF_DAY), suggestion.get(Calendar.MINUTE), DateFormat.is24HourFormat(ctx)).show()
    }
}
