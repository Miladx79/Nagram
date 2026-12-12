package xyz.nextalone.nagram.helper.export

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.NumberPicker
import tw.nekomimi.nekogram.NekoConfig
import tw.nekomimi.nekogram.shamsicalendar.LanguageUtils
import tw.nekomimi.nekogram.shamsicalendar.PersianDate
import java.util.Calendar

/**
 * Day / month / year wheels like Telegram's own date pickers, in the calendar the app shows dates in:
 * Shamsi (Jalali) when Nagram's Persian calendar option is on, Gregorian otherwise. Returns the local
 * midnight of the picked day in unix seconds, kept between [minSeconds] and [maxSeconds].
 */
internal object ExportDatePicker {

    // the day the earliest Telegram chats could start; nothing older needs picking
    private const val TELEGRAM_START_YEAR = 2013

    fun show(context: Context, title: String, initialSeconds: Int, minSeconds: Int, maxSeconds: Int, onPicked: (Int) -> Unit) {
        val persian = LocaleController.usePersianCalendar
        val latinDigits = !persian || NekoConfig.displayPersianCalendarByLatin.Bool()
        val converter = PersianDate()

        fun digits(n: Int): String = if (latinDigits) n.toString() else LanguageUtils.getPersianNumbers(n.toString())

        // (year, month 1..12, day) in the shown calendar
        fun split(seconds: Int): IntArray {
            val c = Calendar.getInstance()
            c.timeInMillis = seconds * 1000L
            val y = c.get(Calendar.YEAR)
            val m = c.get(Calendar.MONTH) + 1
            val d = c.get(Calendar.DAY_OF_MONTH)
            return if (persian) converter.toJalali(y, m, d) else intArrayOf(y, m, d)
        }

        fun join(y: Int, m: Int, d: Int): Int {
            val g = if (persian) converter.toGregorian(y, m, d) else intArrayOf(y, m, d)
            val c = Calendar.getInstance()
            c.clear()
            c.set(g[0], g[1] - 1, g[2], 0, 0, 0)
            return (c.timeInMillis / 1000L).toInt()
        }

        fun daysIn(y: Int, m: Int): Int = if (persian) {
            converter.getMonthDays(y, m)
        } else {
            val c = Calendar.getInstance()
            c.clear()
            c.set(y, m - 1, 1)
            c.getActualMaximum(Calendar.DAY_OF_MONTH)
        }

        val gregorianMonths = intArrayOf(
            R.string.January, R.string.February, R.string.March, R.string.April, R.string.May, R.string.June,
            R.string.July, R.string.August, R.string.September, R.string.October, R.string.November, R.string.December,
        )
        val persianMonths = converter.monthList()

        fun monthName(m: Int): String = when {
            !persian -> LocaleController.getString(gregorianMonths[m - 1])
            NekoConfig.displayPersianCalendarByLatin.Bool() -> converter.monthNamesLatin(m)
            else -> persianMonths[m - 1]
        }

        val builder = BottomSheet.Builder(context, false)
        builder.setApplyBottomPadding(false)

        val dayPicker = NumberPicker(context)
        val monthPicker = NumberPicker(context)
        val yearPicker = NumberPicker(context)
        dayPicker.setTextOffset(AndroidUtilities.dp(10f))
        monthPicker.setTextOffset(-AndroidUtilities.dp(10f))
        yearPicker.setTextOffset(-AndroidUtilities.dp(24f))
        for (picker in arrayOf(dayPicker, monthPicker, yearPicker)) {
            picker.setItemCount(5)
            picker.setWrapSelectorWheel(false)
        }

        val min = split(maxOf(minSeconds, 0))
        val max = split(maxSeconds)
        val minYear = if (minSeconds > 0) min[0] else if (persian) TELEGRAM_START_YEAR - 621 else TELEGRAM_START_YEAR
        val start = split(initialSeconds.coerceIn(maxOf(minSeconds, 0), maxSeconds))

        yearPicker.setMinValue(minYear)
        yearPicker.setMaxValue(max[0])
        yearPicker.setFormatter { digits(it) }
        monthPicker.setMinValue(1)
        monthPicker.setMaxValue(12)
        monthPicker.setFormatter { monthName(it) }
        dayPicker.setMinValue(1)
        dayPicker.setFormatter { digits(it) }

        fun fixDays() {
            val days = daysIn(yearPicker.value, monthPicker.value)
            dayPicker.setMaxValue(days)
            if (dayPicker.value > days) dayPicker.setValue(days)
        }

        yearPicker.setValue(start[0].coerceIn(minYear, max[0]))
        monthPicker.setValue(start[1])
        fixDays()
        dayPicker.setValue(start[2].coerceIn(1, dayPicker.maxValue))
        val onChange = NumberPicker.OnValueChangeListener { _, _, _ -> fixDays() }
        yearPicker.setOnValueChangedListener(onChange)
        monthPicker.setOnValueChangedListener(onChange)

        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        container.addView(TextView(context).apply {
            text = title
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            typeface = AndroidUtilities.bold()
            gravity = Gravity.START
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 12f, 22f, 4f))

        val wheels = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 1f
        }
        val wheelHeight = NumberPicker.DEFAULT_SIZE_PER_COUNT * 5
        // day / month / year reads naturally in both directions; LinearLayout mirrors it for RTL
        wheels.addView(dayPicker, LayoutHelper.createLinear(0, wheelHeight, 0.25f))
        wheels.addView(monthPicker, LayoutHelper.createLinear(0, wheelHeight, 0.5f))
        wheels.addView(yearPicker, LayoutHelper.createLinear(0, wheelHeight, 0.25f))
        container.addView(wheels, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 12f, 0f, 12f))

        container.addView(TextView(context).apply {
            text = LocaleController.getString(R.string.ChatExportDateSet)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            typeface = AndroidUtilities.bold()
            setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText))
            background = Theme.createSimpleSelectorRoundRectDrawable(
                AndroidUtilities.dp(8f),
                Theme.getColor(Theme.key_featuredStickers_addButton),
                Theme.getColor(Theme.key_featuredStickers_addButtonPressed),
            )
            setOnClickListener {
                val picked = join(yearPicker.value, monthPicker.value, dayPicker.value)
                onPicked(picked.coerceIn(maxOf(minSeconds, 0), maxSeconds))
                builder.dismissRunnable.run()
            }
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 15f, 16f, 16f))

        builder.setCustomView(container)
        builder.show()
    }

    // local midnight of the day [seconds] falls on
    fun startOfDay(seconds: Int): Int {
        val c = Calendar.getInstance()
        c.timeInMillis = seconds * 1000L
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return (c.timeInMillis / 1000L).toInt()
    }
}
