package com.azura.tvlauncher

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate

/**
 * The week at a glance: seven columns, one per day from today, each event a chip in its
 * calendar's colour. Opened on demand over the home screen; Back closes it.
 */
class WeekDialog(
    private val activity: Activity,
    private val colors: Colors,
    private val labels: Labels,
    private val onEvent: (CalendarService.Event) -> Unit,
    private val onMore: (LocalDate, List<CalendarService.Event>) -> Unit,
) {
    class Colors(val panel: Int, val chip: Int, val primary: Int, val secondary: Int, val accent: Int)

    class Labels(
        val title: String,
        val more: (Int) -> String,
        val day: (LocalDate) -> String,
        val time: (CalendarService.Event, LocalDate) -> String,
    )

    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    fun show(days: List<List<CalendarService.Event>>, today: LocalDate, cals: Map<String, Cal>): Dialog {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        root.addView(legend(cals.values.filter { it.name.isNotBlank() }))
        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        var first: View? = null
        days.forEachIndexed { i, events ->
            val day = today.plusDays(i.toLong())
            val column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(3), 0, dp(3), 0)
            }
            column.addView(text(labels.day(day), 13, if (i == 0) colors.accent else colors.secondary).apply {
                setPadding(dp(4), 0, 0, dp(6))
                isAllCaps = true
            })
            if (events.isEmpty()) column.addView(text("\u2013", 14, colors.secondary).apply { setPadding(dp(4), dp(4), 0, 0) })
            val shownCount = if (events.size > MAX_PER_DAY) MAX_PER_DAY - 1 else events.size
            for (e in events.take(shownCount)) {
                val chip = chip("${labels.time(e, day)}\n${e.title}", labels.time(e, day).length, cals[e.source]) { onEvent(e) }
                if (first == null) first = chip
                column.addView(chip)
            }
            if (events.size > shownCount) {
                val chip = chip(labels.more(events.size - shownCount), 0, null) { onMore(day, events) }
                if (first == null) first = chip
                column.addView(chip)
            }
            row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(row)

        val dialog = Dialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar)
        dialog.setContentView(root)
        NavSounds.attach(dialog)
        dialog.window?.apply {
            val panel = GradientDrawable()
            panel.setColor(this@WeekDialog.colors.panel)
            panel.cornerRadius = dp(12).toFloat()
            setBackgroundDrawable(panel)
            setLayout((activity.resources.displayMetrics.widthPixels * 0.95f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
        first?.requestFocus()
        return dialog
    }

    /** "This week" and, when calendars have names, whose colour is whose. */
    private fun legend(named: List<Cal>): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(7), 0, 0, dp(12))
        addView(text(labels.title, 18, colors.primary).apply { setPadding(0, 0, dp(18), 0) })
        for (cal in named) {
            addView(View(activity).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Calendars.colorOf(cal)) }
            }, LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(5) })
            addView(text(cal.name, 14, colors.secondary).apply { setPadding(0, 0, dp(14), 0) })
        }
    }

    private fun text(s: CharSequence, sp: Int, color: Int) = TextView(activity).apply {
        text = s
        textSize = sp.toFloat()
        setTextColor(color)
    }

    private fun chip(label: String, boldLength: Int, cal: Cal?, onClick: () -> Unit): TextView {
        val fill = cal?.let { tint(Calendars.colorOf(it)) } ?: colors.chip
        val shape = GradientDrawable().apply { setColor(fill); cornerRadius = dp(6).toFloat() }
        return text(SpannableString(label).apply {
            if (boldLength > 0) setSpan(StyleSpan(Typeface.BOLD), 0, boldLength, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }, 12, colors.primary).apply {
            background = shape
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(7), dp(5), dp(7), dp(6))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, focused ->
                shape.setStroke(if (focused) dp(2) else 0, colors.primary)
                val scale = if (focused) 1.05f else 1f
                v.animate().scaleX(scale).scaleY(scale).setDuration(100).start()
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) }
        }
    }

    /** The calendar's colour, darkened enough for white text to read on it. */
    private fun tint(color: Int): Int {
        val r = (color shr 16 and 0xFF) * 55 / 100
        val g = (color shr 8 and 0xFF) * 55 / 100
        val b = (color and 0xFF) * 55 / 100
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    private companion object {
        const val MAX_PER_DAY = 6
    }
}
