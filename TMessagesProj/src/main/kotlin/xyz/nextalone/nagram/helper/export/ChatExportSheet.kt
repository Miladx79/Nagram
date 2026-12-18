package xyz.nextalone.nagram.helper.export

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.CheckBoxCell
import org.telegram.ui.Cells.TextCheckCell2
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.SeekBar

internal class ChatExportSheet(
    context: Context,
    chatTitle: String,
    /** The screen's header bar (back, avatar, title, ⋮); the sheet never rises above its bottom. */
    private val headerAnchor: View?,
    private val onExport: (ExportOptions) -> Unit,
) : BottomSheet(context, false) {

    private val options = ExportOptions()

    private val sheetColor = getThemedColor(Theme.key_dialogBackground)
    private val textColor = getThemedColor(Theme.key_dialogTextBlack)
    private val grayColor = getThemedColor(Theme.key_dialogTextGray2)
    private val accent = getThemedColor(Theme.key_featuredStickers_addButton)
    private val onAccent = getThemedColor(Theme.key_featuredStickers_buttonText)
    private val surface = ColorUtils.blendARGB(sheetColor, textColor, 0.07f)
    private val tonal = ColorUtils.blendARGB(sheetColor, accent, 0.16f)

    private val mediaRows = ArrayList<CheckRow>()
    private lateinit var rangePill: TextView
    private lateinit var rangeInfo: TextView
    private lateinit var countRow: View
    private lateinit var datesCard: View
    private lateinit var fromValue: TextView
    private lateinit var toValue: TextView
    private val countChips = ArrayList<Pair<TextView, Int>>()
    private lateinit var customChip: TextView
    private lateinit var formatPill: TextView
    private lateinit var mediaPill: TextView
    private lateinit var limitPill: TextView
    private lateinit var formatInfo: TextView
    private lateinit var mediaHeader: MediaHeader
    private lateinit var mediaList: LinearLayout
    private lateinit var limitCard: View
    private lateinit var limitValue: TextView
    private lateinit var limitSlider: LimitSlider
    private lateinit var actionsBar: LinearLayout
    private lateinit var dragHandle: View
    private lateinit var scroll: ScrollView
    private var navBarExtra = 0

    init {
        setApplyBottomPadding(false)
        setApplyTopPadding(false)
        fixNavigationBar(sheetColor)

        val root = DragRoot(context)

        dragHandle = FrameLayout(context).apply {
            addView(View(context).apply {
                background = rounded(getThemedColor(Theme.key_sheet_scrollUp), 2f)
            }, LayoutHelper.createFrame(36, 4f, Gravity.CENTER_HORIZONTAL or Gravity.TOP, 0f, 8f, 0f, 0f))
        }
        root.addView(dragHandle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, HANDLE_AREA_DP))

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(4f), dp(16f), dp(8f))
        }
        content.addView(buildHeader(context, chatTitle), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        buildRange(context, content)

        content.addView(sectionTitle(context, R.string.ChatExportSectionFormat, null), sectionParams())
        val formatCard = card(context)
        formatCard.addView(
            Segmented(
                context,
                listOf(LocaleController.getString(R.string.ChatExportHtml), "JSON"),
                if (options.html) 0 else 1,
            ) { applyFormat(it == 0) },
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 8f, 8f, 8f, 8f),
        )
        content.addView(formatCard, cardParams())
        formatInfo = infoText(context)
        content.addView(formatInfo, infoParams())

        val serviceCard = card(context)
        serviceCard.addView(ServiceRow(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        content.addView(serviceCard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 14f, 0f, 0f))

        val mediaCard = card(context)
        mediaHeader = MediaHeader(context) {
            val enable = mediaRows.none { it.checked }
            mediaRows.forEach { it.set(enable) }
            updateSummary()
        }
        mediaCard.addView(mediaHeader, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50))
        mediaList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        mediaCard.addView(mediaList, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        fun media(label: Int, get: () -> Boolean, set: (Boolean) -> Unit) {
            val row = CheckRow(context, LocaleController.getString(label), get()) { value ->
                set(value)
                updateSummary()
            }
            mediaRows.add(row)
            mediaList.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50))
        }
        media(R.string.ChatExportPhotos, { options.photo }) { options.photo = it }
        media(R.string.ChatExportVideos, { options.video }) { options.video = it }
        media(R.string.ChatExportVoice, { options.voice }) { options.voice = it }
        media(R.string.ChatExportVideoMessages, { options.round }) { options.round = it }
        media(R.string.ChatExportStickers, { options.sticker }) { options.sticker = it }
        media(R.string.ChatExportGifs, { options.gif }) { options.gif = it }
        media(R.string.ChatExportFiles, { options.document }) { options.document = it }
        mediaList.visibility = View.GONE
        content.addView(mediaCard, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 14f, 0f, 0f))
        content.addView(
            infoText(context).apply { text = LocaleController.getString(R.string.ChatExportSectionMediaInfo) },
            infoParams(),
        )

        content.addView(sectionTitle(context, R.string.ChatExportSectionLimit, null), sectionParams())
        limitCard = card(context).also { limit ->
            val head = FrameLayout(context)
            head.addView(TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                setTextColor(textColor)
                text = LocaleController.getString(R.string.ChatExportLimitTitle)
            }, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, -2f, Gravity.START or Gravity.CENTER_VERTICAL, 16f, 0f, 16f, 0f))
            limitValue = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                typeface = AndroidUtilities.bold()
                setTextColor(accent)
            }
            head.addView(limitValue, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, -2f, Gravity.END or Gravity.CENTER_VERTICAL, 16f, 0f, 16f, 0f))
            limit.addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52))
            limitSlider = LimitSlider(context, progressForMb(options.sizeLimitMb), surface, accent) { p ->
                options.sizeLimitMb = mbForProgress(p)
                updateSummary()
            }
            limit.addView(
                limitSlider,
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 10f, 0f, 10f, 8f),
            )
        }
        content.addView(limitCard, cardParams())
        content.addView(
            infoText(context).apply { text = LocaleController.getString(R.string.ChatExportSectionLimitInfo) },
            infoParams(),
        )

        scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f))
        root.addView(buildActions(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        applyFormat(options.html)
        applyRange(options.rangeKind)
        setCustomView(root)
    }

    private fun buildRange(context: Context, content: LinearLayout) {
        // dates default to the last 30 days
        val today = ExportDatePicker.startOfDay((System.currentTimeMillis() / 1000L).toInt())
        options.rangeTo = today
        options.rangeFrom = ExportDatePicker.startOfDay(today - 29 * 86400 + 43200)

        content.addView(sectionTitle(context, R.string.ChatExportSectionRange, null), sectionParams())
        val rangeCard = card(context)
        rangeCard.addView(
            Segmented(
                context,
                listOf(
                    LocaleController.getString(R.string.ChatExportRangeAll),
                    LocaleController.getString(R.string.ChatExportRangeLast),
                    LocaleController.getString(R.string.ChatExportRangeFirst),
                    LocaleController.getString(R.string.ChatExportRangeDates),
                ),
                options.rangeKind.ordinal,
            ) { applyRange(ExportRangeKind.entries[it]) },
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 8f, 8f, 8f, 8f),
        )

        // how many messages: presets and a custom number
        val chips = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8f), 0, dp(8f), 0)
        }
        for (preset in COUNT_PRESETS) {
            val chip = chip(context, ExportFormat.num(preset.toLong())) {
                options.rangeCount = preset
                updateRange()
            }
            countChips.add(chip to preset)
            chips.addView(chip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 36, 0f, 0f, 8f, 0f))
        }
        customChip = chip(context, LocaleController.getString(R.string.ChatExportRangeCustom)) { askCustomCount(context) }
        chips.addView(customChip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 36))
        countRow = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(chips)
        }
        rangeCard.addView(countRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 10f))

        // from / to days
        val dates = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fromValue = dateRow(context, dates, R.string.ChatExportRangeFrom) { pickDate(context, true) }
        dates.addView(divider(context))
        toValue = dateRow(context, dates, R.string.ChatExportRangeTo) { pickDate(context, false) }
        datesCard = dates
        rangeCard.addView(dates, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        content.addView(rangeCard, cardParams())
        rangeInfo = infoText(context)
        content.addView(rangeInfo, infoParams())
    }

    private fun applyRange(kind: ExportRangeKind) {
        options.rangeKind = kind
        countRow.visibility = if (kind == ExportRangeKind.LAST || kind == ExportRangeKind.FIRST) View.VISIBLE else View.GONE
        datesCard.visibility = if (kind == ExportRangeKind.DATES) View.VISIBLE else View.GONE
        rangeInfo.text = LocaleController.getString(
            when (kind) {
                ExportRangeKind.ALL -> R.string.ChatExportRangeInfoAll
                ExportRangeKind.LAST -> R.string.ChatExportRangeInfoLast
                ExportRangeKind.FIRST -> R.string.ChatExportRangeInfoFirst
                ExportRangeKind.DATES -> R.string.ChatExportRangeInfoDates
            }
        )
        updateRange()
    }

    private fun updateRange() {
        val custom = COUNT_PRESETS.none { it == options.rangeCount }
        for ((chip, value) in countChips) styleChip(chip, value == options.rangeCount)
        styleChip(customChip, custom)
        customChip.text = if (custom) ExportFormat.num(options.rangeCount.toLong()) else LocaleController.getString(R.string.ChatExportRangeCustom)
        fromValue.text = ExportFormat.date(options.rangeFrom)
        toValue.text = ExportFormat.date(options.rangeTo)
        if (::rangePill.isInitialized) rangePill.text = options.rangeLabel()
    }

    private fun askCustomCount(context: Context) {
        val input = EditTextBoldCursor(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f)
            setTextColor(textColor)
            setHintTextColor(grayColor)
            setCursorColor(accent)
            setCursorSize(dp(20f))
            setCursorWidth(1.5f)
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            filters = arrayOf<android.text.InputFilter>(android.text.InputFilter.LengthFilter(8))
            setHintText(ExportFormat.num(options.rangeCount.toLong()))
            background = null
            setPadding(0, dp(8f), 0, dp(8f))
        }
        val wrap = FrameLayout(context).apply { setPadding(dp(24f), dp(4f), dp(24f), 0) }
        wrap.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat()))
        val dialog = AlertDialog.Builder(context)
            .setTitle(LocaleController.getString(R.string.ChatExportRangeCustomTitle))
            .setView(wrap)
            .setPositiveButton(LocaleController.getString(R.string.OK)) { _, _ ->
                // digits typed with a Persian keyboard come in as Persian/Arabic numerals
                val typed = input.text?.toString()?.filter { it.isDigit() }?.map { Character.getNumericValue(it) }?.joinToString("") ?: ""
                val n = typed.toLongOrNull()
                if (n != null && n > 0) {
                    options.rangeCount = n.coerceAtMost(MAX_COUNT.toLong()).toInt()
                    updateRange()
                }
            }
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .create()
        dialog.setOnShowListener {
            input.requestFocus()
            AndroidUtilities.showKeyboard(input)
        }
        dialog.show()
    }

    private fun pickDate(context: Context, from: Boolean) {
        val now = (System.currentTimeMillis() / 1000L).toInt()
        ExportDatePicker.show(
            context,
            LocaleController.getString(if (from) R.string.ChatExportRangeFrom else R.string.ChatExportRangeTo),
            if (from) options.rangeFrom else options.rangeTo,
            0,
            ExportDatePicker.startOfDay(now),
        ) { day ->
            if (from) {
                options.rangeFrom = day
                if (options.rangeTo < day) options.rangeTo = day
            } else {
                options.rangeTo = day
                if (options.rangeFrom > day) options.rangeFrom = day
            }
            updateRange()
        }
    }

    private fun dateRow(context: Context, parent: LinearLayout, label: Int, click: () -> Unit): TextView {
        val row = FrameLayout(context).apply {
            background = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2)
            setOnClickListener { click() }
        }
        row.addView(TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            setTextColor(textColor)
            text = LocaleController.getString(label)
        }, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, -2f, Gravity.START or Gravity.CENTER_VERTICAL, 16f, 0f, 16f, 0f))
        val value = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            typeface = AndroidUtilities.bold()
            setTextColor(accent)
            isSingleLine = true
        }
        row.addView(value, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, -2f, Gravity.END or Gravity.CENTER_VERTICAL, 16f, 0f, 16f, 0f))
        parent.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50))
        return value
    }

    private fun chip(context: Context, label: String, click: () -> Unit) = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        typeface = AndroidUtilities.bold()
        gravity = Gravity.CENTER
        isSingleLine = true
        setPadding(dp(14f), 0, dp(14f), 0)
        setOnClickListener { click() }
    }

    private fun styleChip(chip: TextView, selected: Boolean) {
        chip.setTextColor(if (selected) onAccent else textColor)
        chip.background = ripple(
            if (selected) accent else ColorUtils.blendARGB(surface, textColor, 0.06f),
            18f,
            ColorUtils.setAlphaComponent(if (selected) onAccent else textColor, 40),
        )
    }

    private fun applyFormat(html: Boolean) {
        options.html = html
        mediaRows.forEach { it.lock(!html) }
        mediaHeader.lock(!html)
        limitCard.alpha = if (html) 1f else 0.4f
        limitSlider.isEnabled = html
        formatInfo.text = LocaleController.getString(
            if (html) R.string.ChatExportFormatHtmlInfo else R.string.ChatExportFormatJsonInfo
        )
        updateSummary()
    }

    private fun updateSummary() {
        val enabled = mediaRows.count { it.checked }
        formatPill.text = if (options.html) "HTML" else "JSON"
        limitValue.text = LocaleController.formatString(R.string.ChatExportMb, options.sizeLimitMb)
        limitPill.text = limitValue.text
        limitPill.visibility = if (options.html) View.VISIBLE else View.GONE
        mediaPill.visibility = if (options.html) View.VISIBLE else View.GONE
        mediaPill.text = when (enabled) {
            0 -> LocaleController.getString(R.string.ChatExportMediaNone)
            mediaRows.size -> LocaleController.getString(R.string.ChatExportMediaAll)
            else -> LocaleController.formatString(R.string.ChatExportMediaSome, enabled, mediaRows.size)
        }
        mediaHeader.bind(enabled, mediaRows.size)
    }

    private fun toggleMediaList() {
        val expand = mediaList.visibility != View.VISIBLE
        mediaHeader.setExpanded(expand)
        if (expand) {
            mediaList.visibility = View.VISIBLE
            mediaList.measure(
                View.MeasureSpec.makeMeasureSpec((mediaList.parent as View).width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val target = mediaList.measuredHeight
            mediaList.layoutParams.height = 0
            ValueAnimator.ofInt(0, target).apply {
                duration = 220
                interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
                addUpdateListener {
                    mediaList.layoutParams.height = it.animatedValue as Int
                    mediaList.requestLayout()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        mediaList.layoutParams.height = LayoutHelper.WRAP_CONTENT
                        mediaList.requestLayout()
                    }
                })
                start()
            }
        } else {
            val from = mediaList.height
            ValueAnimator.ofInt(from, 0).apply {
                duration = 180
                interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
                addUpdateListener {
                    mediaList.layoutParams.height = it.animatedValue as Int
                    mediaList.requestLayout()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        mediaList.visibility = View.GONE
                        mediaList.layoutParams.height = LayoutHelper.WRAP_CONTENT
                    }
                })
                start()
            }
        }
    }

    private fun buildHeader(context: Context, chatTitle: String): View {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
            background = rounded(tonal, 28f)
        }

        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.msg_download)
            colorFilter = PorterDuffColorFilter(onAccent, PorterDuff.Mode.MULTIPLY)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accent)
            }
        }, LayoutHelper.createLinear(52, 52))

        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(context).apply {
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            typeface = AndroidUtilities.bold()
            text = LocaleController.getString(R.string.ChatExportOptions)
        })
        titles.addView(TextView(context).apply {
            setTextColor(grayColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            text = chatTitle
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
        top.addView(titles, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 14, 0, 8, 0))

        top.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.msg_close)
            colorFilter = PorterDuffColorFilter(textColor, PorterDuff.Mode.MULTIPLY)
            background = ripple(ColorUtils.blendARGB(tonal, textColor, 0.1f), 18f, ColorUtils.setAlphaComponent(textColor, 40))
            setOnClickListener { dismiss() }
        }, LayoutHelper.createLinear(36, 36))
        header.addView(top)

        val pills = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        rangePill = pill(context)
        formatPill = pill(context)
        mediaPill = pill(context)
        limitPill = pill(context)
        pills.addView(rangePill, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 8f, 0f))
        pills.addView(formatPill, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 8f, 0f))
        pills.addView(mediaPill, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 8f, 0f))
        pills.addView(limitPill)
        // four pills can be wider than the screen (long date ranges, Persian labels)
        header.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(pills)
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 14f, 0f, 0f))
        return header
    }

    // BottomSheet normally lifts the sheet above the navigation bar; if it did not
    // (insets missing / edge-to-edge), pad the buttons up by the part that is covered.
    private fun keepActionsAboveNavBar(root: View) {
        val sheet = root.parent as? View ?: return
        val window = sheet.parent as? View ?: return
        if (window.height <= 0 || root.height <= 0) return
        val nav = ViewCompat.getRootWindowInsets(root)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val gap = window.height - (sheet.top + root.bottom)
        val extra = (nav - gap).coerceAtLeast(0)
        if (extra == navBarExtra) return
        navBarExtra = extra
        root.post {
            actionsBar.setPadding(dp(16f), dp(12f), dp(16f), dp(ACTIONS_BOTTOM_DP) + navBarExtra)
        }
    }

    private fun buildActions(context: Context): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(ACTIONS_BOTTOM_DP))
            setBackgroundColor(sheetColor)
        }
        actionsBar = bar
        bar.addView(View(context).apply {
            setBackgroundColor(Theme.getColor(Theme.key_divider))
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 0f, -12f, 0f, 12f))

        bar.addView(button(context, R.string.ChatExportGo, onAccent, accent, ColorUtils.setAlphaComponent(onAccent, 60)) {
            dismiss()
            onExport(options)
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52))
        bar.addView(button(context, R.string.ChatExportMakeDefault, accent, tonal, ColorUtils.setAlphaComponent(accent, 50)) {
            options.saveAsDefault()
            dismiss()
            onExport(options)
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52, 0f, 8f, 0f, 0f))
        return bar
    }

    private fun button(context: Context, label: Int, color: Int, fill: Int, rippleColor: Int, click: () -> Unit) =
        TextView(context).apply {
            text = LocaleController.getString(label)
            isAllCaps = false
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            typeface = AndroidUtilities.bold()
            setTextColor(color)
            background = ripple(fill, 26f, rippleColor)
            setOnClickListener { click() }
        }

    private fun pill(context: Context) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        typeface = AndroidUtilities.bold()
        setTextColor(accent)
        gravity = Gravity.CENTER
        isSingleLine = true
        setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
        background = rounded(ColorUtils.blendARGB(tonal, accent, 0.14f), 100f)
    }

    private fun sectionTitle(context: Context, title: Int, action: View?): View {
        val row = FrameLayout(context)
        row.addView(TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            typeface = AndroidUtilities.bold()
            setTextColor(accent)
            text = LocaleController.getString(title)
        }, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, -2f, Gravity.START or Gravity.CENTER_VERTICAL, 8f, 0f, 8f, 0f))
        if (action != null) {
            row.addView(action, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        }
        return row
    }

    private fun sectionParams() = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 0f, 14f, 0f, 2f)

    private fun cardParams() = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)

    private fun infoParams() = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 8f, 6f, 8f, 0f)

    private fun infoText(context: Context) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        setTextColor(grayColor)
    }

    private fun card(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(surface, 22f)
        clipToOutline = true
        outlineProvider = ViewOutlineProvider.BACKGROUND
    }

    private fun divider(context: Context) = View(context).apply {
        setBackgroundColor(ColorUtils.setAlphaComponent(textColor, 22))
    }.also { it.layoutParams = LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, 1).apply { leftMargin = dp(16f) } }

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
    }

    private fun ripple(color: Int, radiusDp: Float, rippleColor: Int) =
        Theme.createSimpleSelectorRoundRectDrawable(dp(radiusDp), color, rippleColor)

    private fun dp(value: Float) = AndroidUtilities.dp(value)

    /**
     * Top limit for the sheet, in the coordinates of the BottomSheet container: the bottom of the
     * screen's header bar (status bar + ActionBar), never less.
     */
    private fun headerLimit(): Int {
        val loc = IntArray(2)
        container.getLocationOnScreen(loc)
        val containerTop = loc[1]
        var bottom = AndroidUtilities.statusBarHeight + ActionBar.getCurrentActionBarHeight()
        val anchor = headerAnchor
        if (anchor != null && anchor.isAttachedToWindow && anchor.visibility == View.VISIBLE && anchor.height > 0) {
            anchor.getLocationOnScreen(loc)
            val anchorBottom = loc[1] + anchor.height
            // a header taller than 40% of the screen is not a plain bar: keep the standard limit
            if (anchorBottom - containerTop < AndroidUtilities.displaySize.y * 0.4f) bottom = maxOf(bottom, anchorBottom)
        }
        return (bottom - containerTop).coerceAtLeast(0)
    }

    /**
     * Root of the sheet: caps its height so the sheet stays below the header bar, and lets the
     * user drag the sheet down to close it (from the handle, or from the content while the list
     * is scrolled to the top). The decision rules live in [SheetDrag].
     */
    private inner class DragRoot(context: Context) : LinearLayout(context) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var tracker: VelocityTracker? = null
        private var candidate = false
        private var dragging = false
        private var downRawX = 0f
        private var downRawY = 0f
        private var baseRawY = 0f
        private var baseTranslation = 0f
        private var springBack: ValueAnimator? = null

        init {
            orientation = VERTICAL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            var heightSpec = heightMeasureSpec
            if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                // root bottom = available height - parent bottom padding, so for root top >= limit:
                // height <= spec + parent top padding + own top margin - limit
                val sheet = parent as? View
                val topMargin = (layoutParams as? MarginLayoutParams)?.topMargin ?: 0
                val max = MeasureSpec.getSize(heightMeasureSpec) + (sheet?.paddingTop ?: 0) + topMargin - headerLimit()
                if (max > 0) heightSpec = MeasureSpec.makeMeasureSpec(
                    minOf(max, MeasureSpec.getSize(heightMeasureSpec)), MeasureSpec.AT_MOST,
                )
            }
            super.onMeasure(widthMeasureSpec, heightSpec)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            keepActionsAboveNavBar(this)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
            track(ev) || super.onInterceptTouchEvent(ev)

        override fun onTouchEvent(ev: MotionEvent): Boolean =
            track(ev) || (ev.actionMasked == MotionEvent.ACTION_DOWN && candidate)

        private fun canStartAt(y: Float): Boolean {
            if (isDismissed) return false
            // still opening: leave the sheet's own animation alone
            if (springBack == null && containerView.translationY != 0f) return false
            if (y < dragHandle.bottom) return true
            return y >= scroll.top && y < scroll.bottom && !scroll.canScrollVertically(-1)
        }

        private fun addMovement(ev: MotionEvent) {
            val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
            // raw coordinates: the view itself moves while it is dragged
            val copy = MotionEvent.obtain(ev)
            copy.setLocation(ev.rawX, ev.rawY)
            t.addMovement(copy)
            copy.recycle()
        }

        /** Returns true while this view owns the gesture. */
        private fun track(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    candidate = canStartAt(ev.y)
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    tracker?.clear()
                    if (candidate) addMovement(ev)
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        addMovement(ev)
                        moveTo(baseTranslation + ev.rawY - baseRawY)
                        return true
                    }
                    if (!candidate) return false
                    addMovement(ev)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (SheetDrag.isDragStart(dx, dy, touchSlop.toFloat())) {
                        dragging = true
                        springBack?.cancel()
                        springBack = null
                        baseTranslation = containerView.translationY
                        baseRawY = ev.rawY
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                    if (SheetDrag.isOtherGesture(dx, dy, touchSlop.toFloat())) candidate = false
                    return false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasDragging = dragging
                    if (wasDragging) {
                        addMovement(ev)
                        val t = tracker
                        t?.computeCurrentVelocity(1000)
                        val velocityY = if (ev.actionMasked == MotionEvent.ACTION_UP) t?.yVelocity ?: 0f else 0f
                        release(velocityY)
                    }
                    dragging = false
                    candidate = false
                    tracker?.recycle()
                    tracker = null
                    return wasDragging
                }
            }
            return dragging
        }

        private fun moveTo(translation: Float) {
            containerView.translationY = translation.coerceAtLeast(0f)
            container.invalidate()
        }

        private fun release(velocityY: Float) {
            val translation = containerView.translationY
            val density = AndroidUtilities.density
            if (SheetDrag.shouldDismiss(translation, containerView.height.toFloat(), velocityY, density)) {
                dismiss()
                return
            }
            if (translation <= 0f) return
            springBack = ValueAnimator.ofFloat(translation, 0f).apply {
                duration = SheetDrag.springBackDuration(translation, density)
                interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
                addUpdateListener { moveTo(it.animatedValue as Float) }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (springBack === animation) springBack = null
                    }
                })
                start()
            }
        }
    }

    private inner class MediaHeader(context: Context, private val onMaster: () -> Unit) :
        TextCheckCell2(context, resourcesProvider) {
        private var locked = false
        private var collapsed = true
        private var enabledCount = 0
        private var total = 0

        init {
            checkBox.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite)
            foreground = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2)
            setOnClickListener { if (!locked) toggleMediaList() }
        }

        fun bind(enabled: Int, count: Int) {
            enabledCount = enabled
            total = count
            setTextAndCheck(LocaleController.getString(R.string.ChatExportSectionMedia), enabled > 0, false, true)
            setCollapseArrow("$enabled/$count", collapsed) { if (!locked) onMaster() }
        }

        fun setExpanded(expanded: Boolean) {
            collapsed = !expanded
            setCollapseArrow("$enabledCount/$total", collapsed) { if (!locked) onMaster() }
        }

        fun lock(value: Boolean) {
            locked = value
            alpha = if (value) 0.5f else 1f
        }
    }

    private inner class CheckRow(
        context: Context,
        label: String,
        initial: Boolean,
        private val onChange: (Boolean) -> Unit,
    ) : CheckBoxCell(context, CheckBoxCell.TYPE_CHECK_BOX_ROUND, 21, true, resourcesProvider) {
        var checked = initial
            private set
        private var locked = false

        init {
            checkBoxRound.setColor(Theme.key_switch2TrackChecked, Theme.key_radioBackground, Theme.key_checkboxCheck)
            setPad(1)
            setText(label, "", initial, false, false)
            foreground = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2)
            setOnClickListener {
                if (locked) return@setOnClickListener
                set(!checked)
            }
        }

        fun set(value: Boolean) {
            checked = value
            setChecked(value, true)
            onChange(value)
        }

        fun lock(value: Boolean) {
            locked = value
            alpha = if (value) 0.5f else 1f
        }
    }

    // include service messages (joins, pins, title changes); applies to both formats
    private inner class ServiceRow(context: Context) : TextCheckCell2(context, resourcesProvider) {
        init {
            checkBox.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite)
            foreground = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2)
            setTextAndValueAndCheck(
                LocaleController.getString(R.string.ChatExportServiceTitle),
                LocaleController.getString(R.string.ChatExportServiceInfo),
                options.serviceMessages,
                true,
                false,
            )
            setOnClickListener {
                options.serviceMessages = !options.serviceMessages
                setChecked(options.serviceMessages)
            }
        }
    }

    private inner class Segmented(
        context: Context,
        private val labels: List<String>,
        selected: Int,
        private val onSelect: (Int) -> Unit,
    ) : View(context) {
        private var index = selected
        private var position = selected.toFloat()
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = AndroidUtilities.dp(15f).toFloat()
            typeface = AndroidUtilities.bold()
            textAlign = Paint.Align.CENTER
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> return true
                MotionEvent.ACTION_UP -> {
                    val target = (event.x / width * labels.size).toInt().coerceIn(0, labels.size - 1)
                    if (target != index) select(target)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun select(target: Int) {
            index = target
            onSelect(target)
            ValueAnimator.ofFloat(position, target.toFloat()).apply {
                duration = 280
                interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
                addUpdateListener {
                    position = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val radius = height / 2f
            paint.color = ColorUtils.blendARGB(surface, textColor, 0.06f)
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawRoundRect(rect, radius, radius, paint)

            val segment = width / labels.size.toFloat()
            val inset = AndroidUtilities.dp(4f).toFloat()
            paint.color = accent
            rect.set(position * segment + inset, inset, (position + 1) * segment - inset, height - inset)
            canvas.drawRoundRect(rect, radius - inset, radius - inset, paint)

            val baseline = height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            labels.forEachIndexed { i, label ->
                val near = (1f - Math.abs(position - i)).coerceIn(0f, 1f)
                textPaint.color = ColorUtils.blendARGB(textColor, onAccent, near)
                canvas.drawText(label, segment * (i + 0.5f), baseline, textPaint)
            }
        }
    }
}

private val COUNT_PRESETS = intArrayOf(1_000, 5_000, 20_000, 50_000, 100_000)
private const val MAX_COUNT = 10_000_000

private const val ACTIONS_BOTTOM_DP = 16f
private const val HANDLE_AREA_DP = 20

// log scale: progress 0..1 -> 1..1024 MB
private fun mbForProgress(p: Float): Int =
    Math.round(Math.pow(2.0, (p.coerceIn(0f, 1f) * 10).toDouble())).toInt().coerceIn(1, 1024)

private fun progressForMb(mb: Int): Float =
    (Math.log((mb.coerceIn(1, 1024)).toDouble()) / Math.log(2.0) / 10.0).toFloat()

private class LimitSlider(
    context: Context,
    initialProgress: Float,
    track: Int,
    accent: Int,
    private val onChanged: (Float) -> Unit,
) : View(context) {
    private val seekBar = SeekBar(this)

    init {
        val trackColor = ColorUtils.blendARGB(track, Theme.getColor(Theme.key_dialogTextBlack), 0.18f)
        seekBar.setColors(trackColor, trackColor, accent, accent, trackColor)
        seekBar.setProgress(initialProgress)
        seekBar.setDelegate(object : SeekBar.SeekBarDelegate {
            override fun onSeekBarDrag(progress: Float) {
                seekBar.setProgress(progress)
                onChanged(progress)
            }

            override fun onSeekBarContinuousDrag(progress: Float) {
                onChanged(progress)
            }
        })
        isClickable = true
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(
            MeasureSpec.getSize(widthSpec),
            AndroidUtilities.dp(32f),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        seekBar.setSize(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        seekBar.draw(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val handled = seekBar.onTouch(event.actionMasked, event.x, event.y)
        if (handled) {
            invalidate()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                    parent?.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return handled || super.onTouchEvent(event)
    }
}
