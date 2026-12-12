package xyz.nextalone.nagram.helper.export

import android.Manifest
import android.content.Context
import android.content.DialogInterface
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.PermissionRequest

/** Texts shared by the progress sheet and the notification. */
internal object ExportProgressText {
    fun phase(p: ExportProgress): String = when {
        p.stopping && p.phase != ExportPhase.SAVING -> LocaleController.getString(R.string.ChatExportStopping)
        p.floodWaitSeconds > 0 -> LocaleController.formatString(R.string.ChatExportFloodWait, ExportFormat.num(p.floodWaitSeconds.toLong()))
        else -> when (p.phase) {
            ExportPhase.PREPARING -> LocaleController.getString(R.string.ChatExportPhasePreparing)
            ExportPhase.COLLECTING -> LocaleController.getString(R.string.ChatExportPhaseCollecting)
            ExportPhase.MEDIA -> LocaleController.getString(R.string.ChatExportPhaseMedia)
            else -> LocaleController.getString(R.string.ChatExportPhaseSaving)
        }
    }

    fun messages(p: ExportProgress): String =
        if (p.estimate > 0 && p.phase.ordinal <= ExportPhase.COLLECTING.ordinal) {
            LocaleController.formatString(R.string.ChatExportCollectedOf, ExportFormat.num(p.messages.toLong()), ExportFormat.num(p.estimate.toLong()))
        } else {
            LocaleController.formatString(R.string.ChatExportCollectedCount, ExportFormat.num(p.messages.toLong()))
        }

    fun media(p: ExportProgress): String? =
        if (!p.html || p.phase.ordinal < ExportPhase.MEDIA.ordinal || p.mediaTotal == 0) null
        else LocaleController.formatString(R.string.ChatExportMediaOf, ExportFormat.num(p.mediaDone.toLong()), ExportFormat.num(p.mediaTotal.toLong()))

    fun saving(p: ExportProgress): String? =
        if (p.phase != ExportPhase.SAVING || p.saveTotal <= 0) null
        else LocaleController.formatString(R.string.ChatExportSavingOf, ExportFormat.num(p.saveDone.toLong()), ExportFormat.num(p.saveTotal.toLong()))

    fun percent(p: ExportProgress): String? {
        val f = p.fraction()
        if (f < 0) return null
        val locale = LocaleController.getInstance().currentLocale ?: java.util.Locale.getDefault()
        return String.format(locale, if (f < 0.1f) "%.1f%%" else "%.0f%%", f * 100f)
    }

    // one line for the notification
    fun line(p: ExportProgress): String {
        val detail = when (p.phase) {
            ExportPhase.MEDIA -> media(p) ?: messages(p)
            ExportPhase.SAVING -> saving(p) ?: messages(p)
            else -> messages(p)
        }
        val pct = percent(p)
        return phase(p) + " · " + detail + if (pct != null && p.phase != ExportPhase.PREPARING) " · $pct" else ""
    }
}

/**
 * Progress of the running export. Closing it (Hide, back, swipe) leaves the export running in the
 * background; Stop and save writes what is there; Cancel throws it away (asks first when a lot was done).
 */
internal class ExportProgressSheet(context: Context, val fragment: BaseFragment) :
    BottomSheet(context, false), ChatExportManager.Observer {

    private val sheetColor = getThemedColor(Theme.key_dialogBackground)
    private val textColor = getThemedColor(Theme.key_dialogTextBlack)
    private val grayColor = getThemedColor(Theme.key_dialogTextGray2)
    private val accent = getThemedColor(Theme.key_featuredStickers_addButton)
    private val onAccent = getThemedColor(Theme.key_featuredStickers_buttonText)
    private val redColor = getThemedColor(Theme.key_text_RedBold)
    private val surface = ColorUtils.blendARGB(sheetColor, textColor, 0.07f)
    private val tonal = ColorUtils.blendARGB(sheetColor, accent, 0.16f)

    private val rangePill: TextView
    private val formatPill: TextView
    private val phaseText: TextView
    private val percentText: TextView
    private val bar: ProgressBarView
    private val messagesText: TextView
    private val mediaText: TextView
    private val savingText: TextView
    private val stopButton: TextView
    private var confirmDialog: AlertDialog? = null

    init {
        setApplyBottomPadding(false)
        setApplyTopPadding(false)
        fixNavigationBar(sheetColor)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(16f), dp(16f), dp(12f))
        }

        // header, same look as the options sheet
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
            text = LocaleController.getString(R.string.ChatExportProgressTitle)
        })
        titles.addView(TextView(context).apply {
            setTextColor(grayColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            text = ChatExportManager.progress?.title ?: ""
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
        top.addView(titles, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 14, 0, 8, 0))
        top.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.msg_close)
            colorFilter = PorterDuffColorFilter(textColor, PorterDuff.Mode.MULTIPLY)
            background = Theme.createSimpleSelectorRoundRectDrawable(dp(18f), ColorUtils.blendARGB(tonal, textColor, 0.1f), ColorUtils.setAlphaComponent(textColor, 40))
            contentDescription = LocaleController.getString(R.string.ChatExportHide)
            setOnClickListener { hideSheet() }
        }, LayoutHelper.createLinear(36, 36))
        header.addView(top)
        val pills = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        rangePill = pill(context)
        formatPill = pill(context)
        pills.addView(rangePill, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 8f, 0f))
        pills.addView(formatPill)
        header.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(pills)
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 14f, 0f, 0f))
        root.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        // progress card
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            background = rounded(surface, 22f)
        }
        val phaseRow = FrameLayout(context)
        phaseText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            typeface = AndroidUtilities.bold()
            setTextColor(textColor)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        percentText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            typeface = AndroidUtilities.bold()
            setTextColor(accent)
        }
        phaseRow.addView(phaseText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, -2f, Gravity.START or Gravity.CENTER_VERTICAL, 0f, 0f, 64f, 0f))
        phaseRow.addView(percentText, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        card.addView(phaseRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        bar = ProgressBarView(context, ColorUtils.blendARGB(surface, textColor, 0.12f), accent)
        card.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8, 0f, 12f, 0f, 10f))
        messagesText = detail(context)
        mediaText = detail(context)
        savingText = detail(context)
        card.addView(messagesText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        card.addView(mediaText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
        card.addView(savingText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
        root.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 14f, 0f, 0f))
        root.addView(TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            setTextColor(grayColor)
            text = LocaleController.getString(R.string.ChatExportBackgroundInfo)
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 8f, 6f, 8f, 0f))

        // actions
        stopButton = button(context, LocaleController.getString(R.string.ChatExportStopSave), onAccent, accent, ColorUtils.setAlphaComponent(onAccent, 60)) {
            ChatExportManager.stopAndSave()
            // the job confirms with its next update; don't let it be pressed twice meanwhile
            stopButton.isEnabled = false
            stopButton.alpha = 0.5f
            stopButton.text = LocaleController.getString(R.string.ChatExportStopping)
        }
        root.addView(stopButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52, 0f, 16f, 0f, 0f))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button(context, LocaleController.getString(R.string.ChatExportHide), accent, tonal, ColorUtils.setAlphaComponent(accent, 50), 15f) {
            hideSheet()
        }, LayoutHelper.createLinear(0, 48, 1f, 0, 0, 4, 0))
        row.addView(button(context, LocaleController.getString(R.string.Cancel), redColor, tonal, ColorUtils.setAlphaComponent(redColor, 50), 15f) {
            confirmCancel()
        }, LayoutHelper.createLinear(0, 48, 1f, 4, 0, 0, 0))
        root.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0f, 8f, 0f, 0f))

        setCustomView(root)
        ChatExportManager.progress?.let { bind(it) }
    }

    override fun show() {
        super.show()
        ChatExportManager.addObserver(this)
        ChatExportManager.attachSheet(this)
        val p = ChatExportManager.progress
        if (p == null) dismiss() else bind(p)
    }

    override fun dismiss() {
        ChatExportManager.removeObserver(this)
        ChatExportManager.detachSheet(this)
        confirmDialog?.dismiss()
        confirmDialog = null
        super.dismiss()
    }

    override fun onProgress(progress: ExportProgress) = bind(progress)

    override fun onFinished(progress: ExportProgress?) {
        dismiss()
    }

    private fun bind(p: ExportProgress) {
        rangePill.text = p.rangeLabel
        formatPill.text = if (p.html) "HTML" else "JSON"
        phaseText.text = ExportProgressText.phase(p)
        val pct = ExportProgressText.percent(p)
        percentText.text = pct ?: ""
        percentText.visibility = if (pct == null || p.phase == ExportPhase.PREPARING) View.GONE else View.VISIBLE
        bar.setFraction(if (p.floodWaitSeconds > 0) -1f else p.fraction())
        messagesText.text = ExportProgressText.messages(p)
        val media = ExportProgressText.media(p)
        mediaText.text = media ?: ""
        mediaText.visibility = if (media == null) View.GONE else View.VISIBLE
        val saving = ExportProgressText.saving(p)
        savingText.text = saving ?: ""
        savingText.visibility = if (saving == null) View.GONE else View.VISIBLE
        val canStop = !p.stopping && (p.phase == ExportPhase.PREPARING || p.phase == ExportPhase.COLLECTING || p.phase == ExportPhase.MEDIA)
        stopButton.isEnabled = canStop
        stopButton.alpha = if (canStop) 1f else 0.5f
        stopButton.text = LocaleController.getString(if (p.stopping) R.string.ChatExportStopping else R.string.ChatExportStopSave)
    }

    // closes the sheet only; on Android 13+ asks once for notifications so the progress stays visible
    private fun hideSheet() {
        dismiss()
        val activity = fragment.parentActivity ?: return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            PermissionRequest.canAskPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            PermissionRequest.requestPermission(Manifest.permission.POST_NOTIFICATIONS) { _ -> }
        }
    }

    fun confirmCancel() {
        val p = ChatExportManager.progress ?: return
        if (!p.worthKeeping()) {
            ChatExportManager.cancel()
            return
        }
        confirmDialog?.dismiss()
        val builder = AlertDialog.Builder(context)
            .setTitle(LocaleController.getString(R.string.ChatExportCancelTitle))
            .setMessage(LocaleController.formatString(R.string.ChatExportCancelText, ExportFormat.num(p.messages.toLong())))
            .setPositiveButton(LocaleController.getString(R.string.ChatExportDiscard)) { _, _ -> ChatExportManager.cancel() }
            .setNegativeButton(LocaleController.getString(R.string.ChatExportKeepGoing), null)
        val canStop = !p.stopping && p.phase != ExportPhase.SAVING
        if (canStop) {
            builder.setNeutralButton(LocaleController.getString(R.string.ChatExportStopSave)) { _, _ -> ChatExportManager.stopAndSave() }
        }
        val dialog = builder.create()
        confirmDialog = dialog
        dialog.show()
        (dialog.getButton(DialogInterface.BUTTON_POSITIVE) as? TextView)?.setTextColor(redColor)
    }

    private fun detail(context: Context) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        setTextColor(grayColor)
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

    private fun button(context: Context, label: String, color: Int, fill: Int, rippleColor: Int, textSize: Float = 16f, click: () -> Unit) =
        TextView(context).apply {
            text = label
            isAllCaps = false
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(12f), 0, dp(12f), 0)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, textSize)
            typeface = AndroidUtilities.bold()
            setTextColor(color)
            background = Theme.createSimpleSelectorRoundRectDrawable(dp(26f), fill, rippleColor)
            setOnClickListener { if (isEnabled) click() }
        }

    private fun rounded(color: Int, radiusDp: Float) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
    }

    private fun dp(value: Float) = AndroidUtilities.dp(value)

    // a rounded bar; a negative fraction shows a sliding segment (nothing to measure against yet)
    private class ProgressBarView(context: Context, private val track: Int, private val fill: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private var fraction = -1f
        private var shown = 0f
        private var lastFrame = 0L

        fun setFraction(value: Float) {
            fraction = value
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = h / 2f
            paint.color = track
            rect.set(0f, 0f, w, h)
            canvas.drawRoundRect(rect, r, r, paint)
            paint.color = fill
            val now = SystemClock.elapsedRealtime()
            val rtl = LocaleController.isRTL
            if (fraction < 0f) {
                val period = 1400f
                val t = (now % period.toLong()) / period
                val seg = w * 0.3f
                val start = -seg + (w + seg) * t
                val left = if (rtl) w - start - seg else start
                rect.set(left.coerceAtLeast(0f), 0f, (left + seg).coerceAtMost(w), h)
                if (rect.width() > 0) canvas.drawRoundRect(rect, r, r, paint)
                invalidate()
            } else {
                // ease towards the new value so frequent small updates look smooth
                val dt = if (lastFrame == 0L) 16L else (now - lastFrame).coerceIn(0L, 64L)
                shown += (fraction - shown) * (dt / 160f).coerceAtMost(1f)
                if (Math.abs(fraction - shown) < 0.001f) shown = fraction
                val filled = (w * shown.coerceIn(0f, 1f)).coerceAtLeast(h)
                if (rtl) rect.set(w - filled, 0f, w, h) else rect.set(0f, 0f, filled, h)
                canvas.drawRoundRect(rect, r, r, paint)
                if (shown != fraction) invalidate()
            }
            lastFrame = now
        }
    }
}
