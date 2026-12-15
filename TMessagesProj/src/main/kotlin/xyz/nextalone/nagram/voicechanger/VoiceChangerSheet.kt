/*
 * The voice changer's picker. The effects themselves are ported from Novagram (github.com/Novagramorg/android,
 * org/fenixuz/voice, GPL-2.0); this sheet is Nagram's own design: a bottom sheet of rounded chips, as in Graph Messenger's
 * report mockup, with the settings in a collapsible "Advanced" part and, while recording, the recording row under it.
 */
package xyz.nextalone.nagram.voicechanger

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.SeekBarView
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The voice changer's effects as chips in a bottom sheet, opened from the button above the pause button while a voice or
 * round video message is recorded, or from the chat settings. A tap picks an effect at once (the chip fills with the
 * accent color); the settings of Modulation, Echo and Noise sit under "Advanced", collapsed at first. Opened while
 * recording, the recording goes on and its row (mic, waveform, timer) stays at the bottom of the sheet; see [Recording].
 */
object VoiceChangerSheet {

    /** What the sheet needs from the recording it was opened from. */
    interface Recording {
        /** The account the recording runs in, for its progress notifications. */
        fun account(): Int

        /** The time the recording timer shows now. */
        fun elapsedMs(): Long

        /** A round video (tape speeds are not applied to one) rather than a voice message. */
        fun isVideo(): Boolean

        /** False once the recording is gone from the screen (sent, cancelled, stopped by the time limit). */
        fun isActive(): Boolean

        /** The effect or one of its settings changed: the recording should switch to it now. */
        fun onEffectChanged()
    }

    /** From the chat settings: no recording row. */
    @JvmStatic
    fun show(context: Context, resourcesProvider: Theme.ResourcesProvider?, onClosed: Runnable?) =
        show(context, resourcesProvider, null, onClosed)

    /**
     * [recording] is the recording the sheet was opened from, or null (chat settings). [onClosed] runs once as the sheet
     * starts to close, however it is closed (Back, a tap outside, a swipe, the mic, the recording ending).
     */
    @JvmStatic
    fun show(context: Context, resourcesProvider: Theme.ResourcesProvider?, recording: Recording?, onClosed: Runnable?) {
        SheetContent(context, resourcesProvider, recording, onClosed).show()
    }

    /** The chips in the order the mockup shows them first, then the rest; the four tape speeds have a row of their own. */
    private val CHIP_ORDER = intArrayOf(
        VoicePreset.OFF, 3, 2, 4, 8, VoicePreset.ECHO, 6, 12, 1, 7, 9, 13, 5, VoicePreset.NOISE, VoicePreset.MODULATION,
    )

    private class SheetContent(
        val context: Context,
        val resourcesProvider: Theme.ResourcesProvider?,
        val recording: Recording?,
        val onClosed: Runnable?,
    ) {
        private val chips = ArrayList<Chip>()
        private val sliders = ArrayList<Slider>()
        private lateinit var sheet: BottomSheet

        private fun color(key: Int) = Theme.getColor(key, resourcesProvider)

        fun show() {
            val root = LinearLayout(context)
            root.orientation = LinearLayout.VERTICAL

            val handle = View(context)
            handle.background = Theme.createRoundRectDrawable(AndroidUtilities.dp(2f), color(Theme.key_sheet_scrollUp))
            root.addView(handle, LayoutHelper.createLinear(36, 4, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 14))

            val title = TextView(context)
            title.text = LocaleController.getString(R.string.VoiceChanger)
            title.setTextColor(color(Theme.key_dialogTextBlack))
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            title.typeface = AndroidUtilities.bold()
            title.gravity = Gravity.CENTER_VERTICAL or if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT
            root.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 10f))

            // Chips and Advanced scroll inside a part of the screen, so the chat stays visible above the sheet and the
            // recording row below never leaves it.
            val body = LinearLayout(context)
            body.orientation = LinearLayout.VERTICAL
            val scroll = object : ScrollView(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val maxHeight = (AndroidUtilities.displaySize.y * if (recording != null) 0.5f else 0.62f).toInt()
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
                }
            }
            scroll.isVerticalScrollBarEnabled = false
            scroll.overScrollMode = View.OVER_SCROLL_NEVER
            scroll.addView(body)
            root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

            val effects = ChipFlow(context)
            for (id in CHIP_ORDER) {
                val preset = VoicePreset.byId(id)
                val text = LocaleController.getString(if (id == VoicePreset.OFF) R.string.VoiceChangerNormal else preset.titleRes)
                effects.addView(newChip(id, text))
            }
            body.addView(effects, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 14f, 0f, 14f, 0f))

            body.addView(caption(LocaleController.getString(R.string.VoiceChangerSpeedTitle)), captionParams())
            val speeds = ChipFlow(context)
            for (speed in VoicePreset.SPEEDS) {
                val chip = newChip(speed.id, LocaleController.getString(speed.titleRes))
                // A round video records its voice at normal speed (lip sync), so there the speeds look unavailable.
                if (recording?.isVideo() == true) chip.alpha = 0.5f
                speeds.addView(chip)
            }
            body.addView(speeds, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 14f, 0f, 14f, 0f))

            addAdvanced(root, body)
            refreshChips(false)

            if (recording != null) {
                val divider = View(context)
                divider.setBackgroundColor(color(Theme.key_divider))
                root.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 0f, 8f, 0f, 0f))
                val row = RecordingRow(context, recording, resourcesProvider)
                row.setOnClickListener { sheet.dismiss() }
                root.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 64))
            } else {
                root.addView(View(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 12))
            }

            val builder = BottomSheet.Builder(context, false, resourcesProvider)
            builder.setCustomView(root)
            sheet = builder.create()
            if (recording != null) {
                // The recording row is the bottom of the sheet: no extra padding under it.
                sheet.setApplyBottomPadding(false)
            }

            // The sheet goes when the recording does.
            val center = recording?.let { NotificationCenter.getInstance(it.account()) }
            val recordObserver = NotificationCenter.NotificationCenterDelegate { id, _, _ ->
                if (id == NotificationCenter.recordStopped || id == NotificationCenter.recordStartError) {
                    sheet.dismiss()
                }
            }
            center?.addObserver(recordObserver, NotificationCenter.recordStopped)
            center?.addObserver(recordObserver, NotificationCenter.recordStartError)
            var closed = false
            sheet.setOnDismissListener(Runnable {
                if (closed) return@Runnable
                closed = true
                center?.removeObserver(recordObserver, NotificationCenter.recordStopped)
                center?.removeObserver(recordObserver, NotificationCenter.recordStartError)
                onClosed?.run()
            })
            sheet.show()
        }

        private fun newChip(id: Int, text: String): Chip {
            val chip = Chip(context, resourcesProvider, id, text)
            chip.setOnClickListener {
                if (VoiceChanger.presetId == id) return@setOnClickListener
                chip.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
                VoiceChanger.presetId = id
                refreshChips(true)
                recording?.onEffectChanged()
            }
            chips.add(chip)
            return chip
        }

        private fun refreshChips(animated: Boolean) {
            val selected = VoiceChanger.presetId
            for (chip in chips) chip.setChecked(chip.presetId == selected, animated)
            for (slider in sliders) slider.setHighlighted(slider.presetId == selected)
        }

        private fun caption(text: String): TextView {
            val view = TextView(context)
            view.text = text
            view.setTextColor(color(Theme.key_dialogTextGray2))
            view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            view.typeface = AndroidUtilities.bold()
            view.gravity = if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT
            return view
        }

        private fun captionParams() = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 14f, 22f, 8f)

        /** The "Advanced" header and, under it, the settings of Modulation, Echo and Noise; collapsed at first. */
        private fun addAdvanced(root: ViewGroup, body: LinearLayout) {
            val header = AdvancedHeader(context, resourcesProvider)
            body.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 8f, 10f, 8f, 0f))

            val panel = LinearLayout(context)
            panel.orientation = LinearLayout.VERTICAL
            panel.visibility = View.GONE
            body.addView(panel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

            val params = VoiceChanger.params
            val modulation = LocaleController.getString(R.string.VoiceChangerModulation)
            val echo = LocaleController.getString(R.string.VoiceChangerEcho)
            val noise = LocaleController.getString(R.string.VoiceChangerNoise)
            val delay = LocaleController.getString(R.string.VoiceChangerDelay)
            val volume = LocaleController.getString(R.string.VoiceChangerVolume)

            addSlider(panel, VoicePreset.MODULATION, modulation + " · " + LocaleController.getString(R.string.VoiceChangerTone),
                VoiceParams.TONE_MIN, VoiceParams.TONE_MAX, params.tone, { VoicePreset.toneText(it) }) { p, v -> p.copy(tone = v) }
            val hint = TextView(context)
            hint.text = LocaleController.getString(R.string.VoiceChangerToneHint)
            hint.setTextColor(color(Theme.key_dialogTextGray3))
            hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            hint.gravity = if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT
            panel.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 6f))
            addSlider(panel, VoicePreset.ECHO, "$echo · $delay",
                VoiceParams.STEP_MIN, VoiceParams.STEP_MAX, params.echoDelay, { VoicePreset.secondsText(it) }) { p, v -> p.copy(echoDelay = v) }
            addSlider(panel, VoicePreset.ECHO, "$echo · $volume",
                VoiceParams.STEP_MIN, VoiceParams.STEP_MAX, params.echoVolume, { VoicePreset.percentText(it) }) { p, v -> p.copy(echoVolume = v) }
            addSlider(panel, VoicePreset.NOISE, "$noise · $volume",
                VoiceParams.STEP_MIN, VoiceParams.STEP_MAX, params.noiseVolume, { VoicePreset.percentText(it) }) { p, v -> p.copy(noiseVolume = v) }
            panel.addView(View(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 6))

            header.setOnClickListener {
                val expand = panel.visibility != View.VISIBLE
                TransitionManager.beginDelayedTransition(root, TransitionSet()
                    .addTransition(Fade())
                    .addTransition(ChangeBounds())
                    .setDuration(220)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT))
                panel.visibility = if (expand) View.VISIBLE else View.GONE
                header.setExpanded(expand, true)
            }
        }

        private fun addSlider(
            panel: LinearLayout,
            presetId: Int,
            label: String,
            minValue: Int,
            maxValue: Int,
            value: Int,
            format: (Int) -> String,
            apply: (VoiceParams, Int) -> VoiceParams,
        ) {
            val slider = Slider(context, resourcesProvider, presetId, label, minValue, maxValue, value, format) { v ->
                // Moving a preset's setting picks that preset, so what is heard is what is set.
                VoiceChanger.params = apply(VoiceChanger.params, v)
                if (VoiceChanger.presetId != presetId) VoiceChanger.presetId = presetId
                refreshChips(true)
                recording?.onEffectChanged()
            }
            sliders.add(slider)
            panel.addView(slider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 4f, 0f, 0f))
        }
    }

    /** A rounded pill: accent-filled with light text when chosen, a soft gray with dark text otherwise; ripple on tap. */
    private class Chip(
        context: Context,
        private val resourcesProvider: Theme.ResourcesProvider?,
        val presetId: Int,
        text: String,
    ) : TextView(context) {
        private val fill = GradientDrawable()
        private var checked = false
        private var progress = 0f
        private var animator: ValueAnimator? = null

        init {
            setText(text)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            typeface = AndroidUtilities.bold()
            gravity = Gravity.CENTER
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            setPadding(AndroidUtilities.dp(16f), 0, AndroidUtilities.dp(16f), 0)
            fill.cornerRadius = AndroidUtilities.dp(17f).toFloat()
            background = fill
            val mask = GradientDrawable()
            mask.cornerRadius = fill.cornerRadius
            mask.setColor(0xFFFFFFFF.toInt())
            val ripple = ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), 0x26)
            foreground = RippleDrawable(ColorStateList.valueOf(ripple), null, mask)
            applyColors()
        }

        fun setChecked(value: Boolean, animated: Boolean) {
            if (value == checked && animator == null) {
                applyColors()
                return
            }
            checked = value
            isSelected = value
            animator?.cancel()
            animator = null
            val target = if (value) 1f else 0f
            if (!animated) {
                progress = target
                applyColors()
                return
            }
            val a = ValueAnimator.ofFloat(progress, target)
            a.duration = 180
            a.interpolator = CubicBezierInterpolator.EASE_OUT
            a.addUpdateListener {
                progress = it.animatedValue as Float
                applyColors()
            }
            a.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (animator === animation) animator = null
                }
            })
            animator = a
            a.start()
        }

        private fun applyColors() {
            val off = Theme.getColor(Theme.key_dialogBackgroundGray, resourcesProvider)
            val on = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
            val offText = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider)
            val onText = Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider)
            fill.setColor(ColorUtils.blendARGB(off, on, progress))
            setTextColor(ColorUtils.blendARGB(offText, onText, progress))
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(34f), MeasureSpec.EXACTLY))
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.RadioButton"
            info.isCheckable = true
            info.isChecked = checked
        }
    }

    /** Lays its children out in rows that wrap, each row centered; the first child is on the right in RTL. */
    private class ChipFlow(context: Context) : ViewGroup(context) {
        private val gap = AndroidUtilities.dp(8f)

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val available = max(0, width - paddingLeft - paddingRight)
            var x = 0
            var rows = 0
            var rowHeight = 0
            var height = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == GONE) continue
                child.measure(
                    MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                if (rows == 0 || (x > 0 && x + gap + child.measuredWidth > available)) {
                    if (rows > 0) height += rowHeight + gap
                    rows++
                    x = child.measuredWidth
                    rowHeight = child.measuredHeight
                } else {
                    x += gap + child.measuredWidth
                    rowHeight = max(rowHeight, child.measuredHeight)
                }
            }
            if (rows > 0) height += rowHeight
            setMeasuredDimension(width, height + paddingTop + paddingBottom)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            val available = width - paddingLeft - paddingRight
            val rtl = LocaleController.isRTL
            var y = paddingTop
            var i = 0
            while (i < childCount) {
                // One row: as many children as fit.
                var end = i
                var rowWidth = 0
                var rowHeight = 0
                while (end < childCount) {
                    val child = getChildAt(end)
                    if (child.visibility == GONE) {
                        end++
                        continue
                    }
                    val w = child.measuredWidth + if (rowWidth > 0) gap else 0
                    if (rowWidth > 0 && rowWidth + w > available) break
                    rowWidth += w
                    rowHeight = max(rowHeight, child.measuredHeight)
                    end++
                }
                var x = paddingLeft + (available - rowWidth) / 2
                for (k in i until end) {
                    val child = getChildAt(k)
                    if (child.visibility == GONE) continue
                    val left = if (rtl) width - x - child.measuredWidth else x
                    val top = y + (rowHeight - child.measuredHeight) / 2
                    child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
                    x += child.measuredWidth + gap
                }
                y += rowHeight + gap
                i = max(end, i + 1)
            }
        }
    }

    /** "Advanced" with a chevron that turns as the settings open and close. */
    private class AdvancedHeader(context: Context, private val resourcesProvider: Theme.ResourcesProvider?) : FrameLayout(context) {
        private val text = TextView(context)
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val arrow = Path()
        private var turn = 0f
        private var animator: ValueAnimator? = null

        init {
            setWillNotDraw(false)
            background = Theme.createRadSelectorDrawable(
                Theme.getColor(Theme.key_listSelector, resourcesProvider), 8, 8,
            )
            text.text = LocaleController.getString(R.string.VoiceChangerAdvanced)
            text.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider))
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            text.gravity = Gravity.CENTER_VERTICAL or if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT
            val rtl = LocaleController.isRTL
            addView(text, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat(),
                Gravity.CENTER_VERTICAL, if (rtl) 44f else 14f, 0f, if (rtl) 14f else 44f, 0f))
            arrowPaint.style = Paint.Style.STROKE
            arrowPaint.strokeWidth = AndroidUtilities.dp(2f).toFloat()
            arrowPaint.strokeCap = Paint.Cap.ROUND
            arrowPaint.strokeJoin = Paint.Join.ROUND
            arrowPaint.color = Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider)
            contentDescription = text.text
        }

        fun setExpanded(value: Boolean, animated: Boolean) {
            animator?.cancel()
            val target = if (value) 1f else 0f
            if (!animated) {
                turn = target
                invalidate()
                return
            }
            animator = ValueAnimator.ofFloat(turn, target).apply {
                duration = 220
                interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
                addUpdateListener {
                    turn = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = if (LocaleController.isRTL) AndroidUtilities.dp(26f).toFloat() else width - AndroidUtilities.dp(26f).toFloat()
            val cy = height / 2f
            val s = AndroidUtilities.dp(5f).toFloat()
            arrow.reset()
            arrow.moveTo(cx - s, cy - s / 2f)
            arrow.lineTo(cx, cy + s / 2f)
            arrow.lineTo(cx + s, cy - s / 2f)
            canvas.save()
            canvas.rotate(180f * turn, cx, cy)
            canvas.drawPath(arrow, arrowPaint)
            canvas.restore()
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.Button"
        }
    }

    /**
     * One setting: its name and value on a line, a stepped slider under it. The value applies when the finger lifts
     * (a recording switches effect then, not at every step). The name takes the accent color while its preset is chosen.
     */
    private class Slider(
        context: Context,
        private val resourcesProvider: Theme.ResourcesProvider?,
        val presetId: Int,
        label: String,
        private val minValue: Int,
        private val maxValue: Int,
        private var value: Int,
        private val format: (Int) -> String,
        private val onChanged: (Int) -> Unit,
    ) : LinearLayout(context) {
        private val name = TextView(context)
        private val valueText = TextView(context)
        private val seek = SeekBarView(context, resourcesProvider)

        init {
            orientation = VERTICAL
            val line = FrameLayout(context)
            name.text = label
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            name.setSingleLine(true)
            name.ellipsize = TextUtils.TruncateAt.END
            valueText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            valueText.typeface = AndroidUtilities.bold()
            valueText.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider))
            val rtl = LocaleController.isRTL
            line.addView(name, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(),
                (if (rtl) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL, if (rtl) 90f else 0f, 0f, if (rtl) 0f else 90f, 0f))
            line.addView(valueText, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                (if (rtl) Gravity.LEFT else Gravity.RIGHT) or Gravity.CENTER_VERTICAL))
            addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 6f, 22f, 0f))

            seek.setReportChanges(true)
            seek.setSeparatorsCount(maxValue - minValue + 1)
            seek.setOuterColor(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider))
            seek.setDelegate(object : SeekBarView.SeekBarViewDelegate {
                override fun onSeekBarDrag(stop: Boolean, progress: Float) {
                    val v = toValue(progress)
                    valueText.text = format(v)
                    if (stop && v != value) {
                        value = v
                        onChanged(v)
                    }
                }

                override fun getContentDescription(): CharSequence = label + ", " + format(value)

                override fun getStepsCount(): Int = maxValue - minValue
            })
            seek.setProgress(toProgress(value))
            addView(seek, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 38, 8f, 0f, 8f, 0f))
            valueText.text = format(value)
            setHighlighted(false)
        }

        private fun toValue(progress: Float): Int =
            (minValue + (progress.coerceIn(0f, 1f) * (maxValue - minValue)).roundToInt()).coerceIn(minValue, maxValue)

        private fun toProgress(v: Int): Float = (v - minValue).toFloat() / (maxValue - minValue)

        fun setHighlighted(on: Boolean) {
            name.setTextColor(Theme.getColor(if (on) Theme.key_dialogTextBlue2 else Theme.key_dialogTextBlack, resourcesProvider))
        }
    }

    /**
     * The recording, under the chips: the red mic (tap it to go back to the recording), a waveform of the last moments
     * and the timer, mirrored in RTL. Redrawn every frame while shown.
     */
    private class RecordingRow(
        context: Context,
        private val recording: Recording,
        resourcesProvider: Theme.ResourcesProvider?,
    ) : View(context) {
        private val levels = FloatArray(BARS)
        private var head = 0
        private var shown = 0f
        private var lastLevelTime = 0L
        private var level = 0f
        private val micPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val mic: Drawable? = ContextCompat.getDrawable(context, R.drawable.input_mic)?.mutate()
        private var dismissed = false

        private val observer = NotificationCenter.NotificationCenterDelegate { id, _, args ->
            if (id == NotificationCenter.recordProgressChanged && args.size > 1) {
                val amplitude = (args[1] as? Double) ?: 0.0
                // The record button's scale (WaveDrawable.MAX_AMPLITUDE).
                level = min(1f, (amplitude / 1800.0).toFloat())
            }
        }

        init {
            val red = Theme.getColor(Theme.key_text_RedBold, resourcesProvider)
            micPaint.color = red
            haloPaint.color = red
            barPaint.color = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
            dotPaint.color = red
            timePaint.color = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider)
            timePaint.textSize = AndroidUtilities.dp(15f).toFloat()
            timePaint.typeface = AndroidUtilities.bold()
            timePaint.fontFeatureSettings = "tnum"
            mic?.colorFilter = PorterDuffColorFilter(0xFFFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
            contentDescription = LocaleController.getString(R.string.VoiceChangerBackToRecording)
            background = Theme.getSelectorDrawable(false, resourcesProvider)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            NotificationCenter.getInstance(recording.account()).addObserver(observer, NotificationCenter.recordProgressChanged)
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            NotificationCenter.getInstance(recording.account()).removeObserver(observer, NotificationCenter.recordProgressChanged)
        }

        override fun onDraw(canvas: Canvas) {
            if (!recording.isActive()) {
                if (!dismissed) {
                    dismissed = true
                    // Gone from the screen without a stop notification (sent from elsewhere): close with it.
                    post { performClick() }
                }
                return
            }
            val rtl = LocaleController.isRTL
            val w = width.toFloat()
            val cy = height / 2f
            fun x(v: Float) = if (rtl) w - v else v

            // A new bar every 70 ms; the level eases toward the latest amplitude.
            val now = System.currentTimeMillis()
            shown += (level - shown) * 0.35f
            if (now - lastLevelTime >= 70) {
                lastLevelTime = now
                levels[head] = shown
                head = (head + 1) % BARS
            }

            // Mic, with a halo that breathes with the voice.
            val micX = x(AndroidUtilities.dp(38f).toFloat())
            val r = AndroidUtilities.dp(22f).toFloat()
            haloPaint.alpha = 0x30
            canvas.drawCircle(micX, cy, r + AndroidUtilities.dp(7f) * shown, haloPaint)
            canvas.drawCircle(micX, cy, r, micPaint)
            mic?.let {
                val half = AndroidUtilities.dp(12f)
                it.setBounds((micX - half).toInt(), (cy - half).toInt(), (micX + half).toInt(), (cy + half).toInt())
                it.draw(canvas)
            }

            // Timer at the other end, with a blinking dot.
            val t = max(0L, recording.elapsedMs())
            val seconds = t / 1000
            val time = String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
            val timeWidth = timePaint.measureText(time)
            val timeStart = w - AndroidUtilities.dp(20f) - timeWidth
            canvas.drawText(time, if (rtl) AndroidUtilities.dp(20f).toFloat() else timeStart, cy + AndroidUtilities.dp(5f), timePaint)
            val dotAlpha = 0.55f + 0.45f * kotlin.math.cos(now / 400.0).toFloat()
            dotPaint.alpha = (0xFF * dotAlpha.coerceIn(0f, 1f)).toInt()
            canvas.drawCircle(x(timeStart - AndroidUtilities.dp(10f)), cy, AndroidUtilities.dp(4f).toFloat(), dotPaint)

            // Waveform between them, newest bar next to the timer.
            val left = AndroidUtilities.dp(76f).toFloat()
            val right = timeStart - AndroidUtilities.dp(24f)
            val barW = AndroidUtilities.dp(3f).toFloat()
            val step = AndroidUtilities.dp(5f).toFloat()
            val count = min(BARS, ((right - left) / step).toInt())
            val maxH = AndroidUtilities.dp(26f).toFloat()
            val minH = AndroidUtilities.dp(3f).toFloat()
            for (i in 0 until count) {
                val v = levels[(head - 1 - i + BARS * 2) % BARS]
                val h = minH + (maxH - minH) * v
                val bx = right - i * step
                rect.set(x(bx) - barW / 2f, cy - h / 2f, x(bx) + barW / 2f, cy + h / 2f)
                canvas.drawRoundRect(rect, barW / 2f, barW / 2f, barPaint)
            }
            postInvalidateOnAnimation()
        }

        companion object {
            const val BARS = 64
        }
    }
}
