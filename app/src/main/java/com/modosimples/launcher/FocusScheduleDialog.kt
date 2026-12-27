package com.modosimples.launcher

import android.app.DatePickerDialog
import android.app.Dialog
import android.app.TimePickerDialog
import android.content.Context
import android.graphics.Color
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.Toast
import com.modosimples.launcher.Ui.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * Popup to add or change one time of a focus list: start, end and either one date or the days of
 * the week in which it repeats. [onDelete] null = a new one, which can't be deleted.
 */
class FocusScheduleDialog(
    ctx: Context, private val old: FocusSchedule?,
    private val onSave: (FocusSchedule) -> Unit, private val onDelete: (() -> Unit)?,
) : Dialog(ctx) {

    private var start: Int
    private var end: Int
    private var date: LocalDate
    private var days: Set<Int>
    private var weekly: Boolean
    private val box = Ui.popupBox(ctx)

    init {
        // Suggestion: one hour, from the next full hour.
        val hour = LocalTime.now().hour + 1
        start = old?.start ?: (hour % 24 * 60)
        end = old?.end ?: ((hour + 1) % 24 * 60)
        date = old?.date ?: LocalDate.now().plusDays(if (old == null && hour == 24) 1 else 0)
        weekly = old?.weekly ?: false
        days = old?.days?.ifEmpty { null } ?: setOf(date.dayOfWeek.value)
        build()
        Ui.preparePopup(this, box)
    }

    private fun draft() = FocusSchedule(
        old?.id ?: Focus.newId(), if (weekly) days else emptySet(), if (weekly) null else date, start, end,
        old?.createdAt ?: System.currentTimeMillis(),
    )

    private fun build() {
        val ctx = context
        box.removeAllViews()
        box.addView(Ui.text(ctx, ctx.getString(R.string.focus_schedule), 23f, bold = true).apply { setPadding(ctx.dp(4), 0, 0, ctx.dp(12)) })

        box.addView(LinearLayout(ctx).apply {
            addView(value(R.string.focus_schedule_start, FocusSchedule.clock(ctx, start)) { pickTime(start) { start = it } },
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = ctx.dp(8) })
            addView(value(R.string.focus_schedule_end, FocusSchedule.clock(ctx, end)) { pickTime(end) { end = it } },
                LinearLayout.LayoutParams(0, WRAP, 1f))
        })
        if (end < start) box.addView(Ui.text(ctx, ctx.getString(R.string.focus_schedule_next_day), 14f, Ui.MUTED).apply {
            setPadding(ctx.dp(4), ctx.dp(6), 0, 0)
        })

        box.addView(Switch(ctx).apply {
            text = ctx.getString(R.string.focus_schedule_weekly)
            setTextColor(Ui.TEXT)
            textSize = 17f
            setPadding(ctx.dp(4), ctx.dp(16), ctx.dp(4), ctx.dp(12))
            Theme.tintSwitch(this)
            isChecked = weekly
            setOnCheckedChangeListener { _, on ->
                weekly = on
                if (on && days.size <= 1) days = setOf(date.dayOfWeek.value)
                build()
            }
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(if (weekly) dayButtons() else value(R.string.focus_schedule_day,
            DateUtils.formatDateTime(ctx, Stats.startOf(date) + 12 * 3600_000L,
                DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)) { pickDate() })

        box.addView(Ui.button(ctx, ctx.getString(R.string.done), Ui.ACCENT) { save() }.apply {
            gravity = Gravity.CENTER
            (layoutParams as LinearLayout.LayoutParams).topMargin = ctx.dp(20)
        })
        box.addView(LinearLayout(ctx).apply {
            addView(quiet(R.string.cancel, Ui.TEXT) { dismiss() }, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (onDelete != null) addView(quiet(R.string.delete, Ui.DANGER) { dismiss(); onDelete.invoke() }, LinearLayout.LayoutParams(0, WRAP, 1f))
        })
    }

    private fun quiet(label: Int, color: Int, onClick: () -> Unit) =
        Ui.button(context, context.getString(label), Color.TRANSPARENT, onClick).apply {
            gravity = Gravity.CENTER
            setTextColor(color)
        }

    /** A label and its value, which opens a picker. */
    private fun value(label: Int, text: String, onClick: () -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(context, Palette.blend(Theme.current.surface, Theme.current.text, 0.08f), 16)
        setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(12))
        addView(Ui.text(context, context.getString(label), 13f, Ui.MUTED))
        addView(Ui.text(context, text, 20f, bold = true))
        setOnClickListener { onClick() }
    }

    private fun dayButtons(): View = LinearLayout(context).apply {
        for (day in FocusSchedule.week()) {
            val on = day.value in days
            addView(Ui.text(context, FocusSchedule.shortName(day).trimEnd('.'), 13f,
                if (on) Ui.onColor(Ui.ACCENT) else Ui.TEXT, bold = on).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                background = Ui.rounded(context, if (on) Ui.ACCENT else Palette.blend(Theme.current.surface, Theme.current.text, 0.08f), 14)
                contentDescription = day.getDisplayName(TextStyle.FULL, Locale.getDefault()) +
                    if (on) ", " + context.getString(R.string.selected) else ""
                setOnClickListener { toggle(day) }
            }, LinearLayout.LayoutParams(0, context.dp(48), 1f).apply { marginStart = context.dp(2); marginEnd = context.dp(2) })
        }
    }

    private fun toggle(day: DayOfWeek) {
        days = if (day.value in days) days - day.value else days + day.value
        build()
    }

    private fun pickTime(current: Int, set: (Int) -> Unit) = TimePickerDialog(context, { _, hour, minute ->
        set(hour * 60 + minute)
        build()
    }, current / 60, current % 60, DateFormat.is24HourFormat(context)).show()

    private fun pickDate() = DatePickerDialog(context, { _, year, month, day ->
        date = LocalDate.of(year, month + 1, day)
        build()
    }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
        datePicker.minDate = Stats.startOf(LocalDate.now())
    }.show()

    private fun save() {
        val s = draft()
        val problem = when {
            start == end -> R.string.focus_schedule_same
            weekly && days.isEmpty() -> R.string.focus_schedule_no_day
            s.isOver(System.currentTimeMillis()) -> R.string.focus_schedule_past
            else -> null
        }
        if (problem != null) {
            Toast.makeText(context, context.getString(problem), Toast.LENGTH_LONG).show()
            return
        }
        dismiss()
        onSave(s)
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
