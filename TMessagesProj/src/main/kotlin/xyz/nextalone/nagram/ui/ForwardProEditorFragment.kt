package xyz.nextalone.nagram.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MediaController
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.messenger.VideoEditedInfo
import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.Components.EditTextCaption
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.PhotoViewer
import tw.nekomimi.nekogram.helpers.ForwardProHelper
import tw.nekomimi.nekogram.helpers.ForwardProHelper.MediaReplacement
import xyz.nextalone.nagram.NaConfig
import java.io.File
import kotlin.math.ceil
import kotlin.math.max

/**
 * r31: entinyGram's full-screen Forward Pro editor (src/fork/ui/MessageEditorFragment.kt): a stock bubble preview on the
 * wallpaper, tap a message to edit its text or caption, reset, remove links, replace text in all selected messages,
 * editor height from the settings. Ours on top: replace the media of a photo / video / file message (gallery or file
 * picker) and edit a photo in Telegram's photo editor (crop, draw, filters). Everything changed goes out as a copy.
 */
class ForwardProEditorFragment(
    private val items: List<Item>,
    initialMedia: Map<Int, MediaReplacement>,
    private val maxEditorLines: Int,
    private val onResult: (Result?) -> Unit,
) : BaseFragment() {

    class Item(
        val carrier: MessageObject,
        val editable: Boolean,
        val original: CharSequence,
        val initial: CharSequence,
        val isMedia: Boolean,
        val resultKey: Int,
    )

    class Result(val texts: Map<Int, CharSequence>, val media: Map<Int, MediaReplacement>)

    private val multi = items.size > 1
    private val texts = items.map { it.initial }.toMutableList()
    private val media = HashMap<Int, MediaReplacement>().apply {
        items.forEachIndexed { i, item -> initialMedia[item.resultKey]?.let { put(i, it) } }
    }
    private val initialMediaKeys = HashMap(media)
    private var selected = items.indexOfFirst { it.editable }.coerceAtLeast(0)
    private var finished = false
    private var pendingResult: Result? = null
    private var expanded = !multi
    private var editor: EditTextCaption? = null
    private var previewHolder: FrameLayout? = null
    private var panel: View? = null
    private var strip: View? = null
    private var trailing: ImageView? = null
    private var label: TextView? = null
    private var mediaTool: ImageView? = null
    private var pickingFor = -1
    private var pickingFile = false

    override fun createView(context: Context): View {
        actionBar.setAddToContainer(false)
        hasOwnBackground = true

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, AndroidUtilities.statusBarHeight, 0, 0)
        }
        val root = object : FrameLayout(context) {
            // r32: the panel sits on the bottom edge like the chat's input field: only what the navigation bar or the
            // keyboard really covers of this screen is kept free (the fixed nav bar padding left a gap where the screen
            // already ends above the navigation bar)
            private val frame = android.graphics.Rect()
            private val location = IntArray(2)
            private val layoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener { updateBottomInset() }

            private fun updateBottomInset() {
                if (height == 0) return
                getWindowVisibleDisplayFrame(frame)
                getLocationOnScreen(location)
                val covered = (location[1] + height - frame.bottom).coerceIn(0, height / 2)
                if (column.paddingBottom != covered) {
                    column.setPadding(0, column.paddingTop, 0, covered)
                }
            }

            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            }

            override fun onDetachedFromWindow() {
                viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
                super.onDetachedFromWindow()
            }

            override fun dispatchDraw(canvas: Canvas) {
                drawWallpaper(canvas, measuredWidth, measuredHeight)
                super.dispatchDraw(canvas)
            }
        }
        root.setWillNotDraw(false)

        column.addView(createTopBar(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56))

        val holder = FrameLayout(context)
        previewHolder = holder
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(holder, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        column.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f))
        showPreview()

        val panelView = createPanel(context)
        panel = panelView
        panelView.visibility = if (expanded) View.VISIBLE else View.GONE
        column.addView(panelView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 8f, 4f, 8f, 8f))

        val stripView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
            setTextColor(Theme.getColor(Theme.key_chat_messagePanelHint, resourceProvider))
            gravity = Gravity.CENTER
            background = Theme.createRoundRectDrawable(dp(28f), Theme.getColor(Theme.key_chat_messagePanelBackground, resourceProvider))
            text = LocaleController.getString(R.string.ForwardProEditorTapToEdit)
            visibility = if (expanded) View.GONE else View.VISIBLE
            setOnClickListener { select(selected) }
        }
        strip = stripView
        column.addView(stripView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56, 8f, 4f, 8f, 8f))

        root.addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        fragmentView = root
        updateMediaTool()
        return root
    }

    override fun onResume() {
        super.onResume()
        AndroidUtilities.requestAdjustResize(parentActivity, classGuid)
    }

    override fun onPause() {
        super.onPause()
        AndroidUtilities.removeAdjustResize(parentActivity, classGuid)
    }

    override fun onBackPressed(invoked: Boolean): Boolean {
        if (!isDirty()) return true
        if (invoked) confirmDiscard()
        return false
    }

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        if (!finished) {
            finished = true
            val result = pendingResult
            AndroidUtilities.runOnUIThread { onResult(result) }
        }
    }

    private fun isDirty() = items.indices.any { !sameText(texts[it], items[it].initial) } || media != initialMediaKeys

    /**
     * r33: texts are compared by what would be sent (text + entities), not by span objects: the editor adds its own
     * spans (emoji, spell check), so an untouched message counted as edited and went out as a copy without its
     * "forwarded from" header.
     */
    private fun sameText(a: CharSequence, b: CharSequence): Boolean {
        if (a === b) return true
        if (a.toString() != b.toString()) return false
        return entityBytes(a).contentEquals(entityBytes(b))
    }

    private fun entityBytes(text: CharSequence): ByteArray {
        val entities = ForwardProHelper.readContent(currentAccount, text).entities
        if (entities.isEmpty()) return ByteArray(0)
        val data = SerializedData()
        try {
            for (entity in entities) entity.serializeToStream(data)
            return data.toByteArray()
        } finally {
            data.cleanup()
        }
    }

    private fun confirmDiscard() {
        val ctx = parentActivity ?: return
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(LocaleController.getString(R.string.DiscardChanges))
            .setMessage(LocaleController.getString(R.string.AreYouSure))
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .setPositiveButton(LocaleController.getString(R.string.Discard)) { _, _ -> finishFragment() }
            .show()
    }

    private fun replaceText() {
        val ctx = parentActivity ?: return
        val fields = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), 0, dp(20f), 0)
        }
        fun field(label: Int) = android.widget.EditText(ctx).apply {
            hint = LocaleController.getString(label)
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider))
            setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourceProvider))
            fields.addView(this)
        }
        val find = field(R.string.ForwardProBulkFind)
        val replacement = field(R.string.ForwardProBulkWith)
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(LocaleController.getString(R.string.ForwardProReplace))
            .setView(fields)
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .setPositiveButton(LocaleController.getString(R.string.Apply)) { _, _ ->
                val needle = find.text.toString()
                if (needle.isEmpty()) return@setPositiveButton
                val value = replacement.text.toString()
                val changes = mutableMapOf<Int, CharSequence>()
                val controller = MessagesController.getInstance(currentAccount)
                for (i in items.indices) {
                    if (!items[i].editable) continue
                    val source = texts[i]
                    val matches = source.toString().indicesOfLiteral(needle)
                    if (matches.isEmpty()) continue
                    val limit = if (items[i].isMedia) controller.captionMaxLengthLimit else controller.getMaxMessageLength()
                    val copy = SpannableStringBuilder(source)
                    for (at in matches.asReversed()) copy.replace(at, at + needle.length, value)
                    if ((!items[i].isMedia && copy.isBlank()) || Character.codePointCount(copy, 0, copy.length) > limit) {
                        Toast.makeText(ctx, LocaleController.getString(R.string.ForwardProInvalid), Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    changes[i] = copy
                }
                changes.forEach { (index, text) -> texts[index] = text }
                select(selected)
                showPreview()
            }
            .show()
    }

    private fun String.indicesOfLiteral(needle: String): List<Int> = buildList {
        var start = 0
        while (true) {
            val at = this@indicesOfLiteral.indexOf(needle, start)
            if (at < 0) break
            add(at)
            start = at + needle.length
        }
    }

    private fun confirmReset() {
        val ctx = parentActivity ?: return
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(LocaleController.getString(R.string.Reset))
            .setMessage(LocaleController.getString(R.string.AreYouSure))
            .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
            .setPositiveButton(LocaleController.getString(R.string.Reset)) { _, _ ->
                editor?.setText(SpannableStringBuilder(items[selected].original))
                editor?.setSelection(editor?.text?.length ?: 0)
                media.remove(selected)
                updateMediaTool()
                showPreview()
            }
            .show()
    }

    private fun hasEmptyText(): Boolean {
        val bad = items.indices.any { items[it].editable && !items[it].isMedia && texts[it].trim().isEmpty() }
        if (bad) Toast.makeText(context, LocaleController.getString(R.string.ForwardProEditorEmptyNotice), Toast.LENGTH_SHORT).show()
        return bad
    }

    private fun done() {
        if (pendingResult != null || hasEmptyText()) return
        val result = LinkedHashMap<Int, CharSequence>()
        for (i in items.indices) {
            if (items[i].editable && !sameText(texts[i], items[i].original)) {
                result[items[i].resultKey] = SpannableStringBuilder(texts[i])
            }
        }
        val mediaResult = LinkedHashMap<Int, MediaReplacement>()
        media.forEach { (i, m) -> mediaResult[items[i].resultKey] = m }
        pendingResult = Result(result, mediaResult)
        finishFragment()
    }

    private fun apply() {
        if (hasEmptyText()) return
        showPreview()
        setExpanded(false)
    }

    private fun select(index: Int) {
        val item = items[index]
        if (!item.editable) return
        selected = index
        label?.text = LocaleController.getString(if (item.isMedia) R.string.Caption else R.string.EditMessage)
        editor?.hint = LocaleController.getString(if (item.isMedia) R.string.ForwardProEditorPlaceholder else R.string.Message)
        editor?.setText(SpannableStringBuilder(texts[index]))
        editor?.setSelection(editor?.text?.length ?: 0)
        updateMediaTool()
        setExpanded(true)
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        panel?.visibility = if (value) View.VISIBLE else View.GONE
        strip?.visibility = if (value) View.GONE else View.VISIBLE
        trailing?.setImageResource(if (value) R.drawable.msg_views else R.drawable.msg_send)
        if (value) {
            editor?.requestFocus()
            editor?.let { AndroidUtilities.showKeyboard(it) }
        } else {
            editor?.let { AndroidUtilities.hideKeyboard(it) }
        }
    }

    private fun circle(context: Context, icon: Int, size: Int = HEADER_BUTTON): ImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER
        setImageResource(icon)
        colorFilter = PorterDuffColorFilter(Theme.getColor(Theme.key_chat_messagePanelIcons, resourceProvider), PorterDuff.Mode.SRC_IN)
        background = Theme.createRoundRectDrawable(dp(size / 2f), Theme.getColor(Theme.key_chat_messagePanelBackground, resourceProvider))
    }

    private fun createTopBar(context: Context): View {
        val bar = FrameLayout(context)
        val back = circle(context, R.drawable.ic_ab_back).apply {
            if (LocaleController.isRTL) scaleX = -1f
            contentDescription = LocaleController.getString(R.string.Back)
            setOnClickListener { if (onBackPressed(true)) finishFragment() }
        }
        // r33: same sizes as the chat screen's header (back button, chat photo + name pill, menu button): 46dp glass
        // buttons 6dp from the edge, a 46dp pill 6dp beside them, title 17.5dp / subtitle 13.5dp
        bar.addView(back, LayoutHelper.createFrameRelatively(HEADER_BUTTON.toFloat(), HEADER_BUTTON.toFloat(), Gravity.START or Gravity.CENTER_VERTICAL, HEADER_GAP, 0f, 0f, 0f))

        val title = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = LayoutHelper.getAbsoluteGravityStart() or Gravity.CENTER_VERTICAL
            setPadding(dp(14f), 0, dp(14f), 0)
            background = Theme.createRoundRectDrawable(dp(HEADER_BUTTON / 2f), Theme.getColor(Theme.key_chat_messagePanelBackground, resourceProvider))
        }
        title.addView(TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17.5f)
            typeface = AndroidUtilities.bold()
            setTextColor(Theme.getColor(Theme.key_chat_messagePanelText, resourceProvider))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = LayoutHelper.getAbsoluteGravityStart()
            text = LocaleController.getString(R.string.ForwardProEdit)
        })
        if (multi) {
            title.addView(TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f)
                setTextColor(Theme.getColor(Theme.key_chat_messagePanelHint, resourceProvider))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = LayoutHelper.getAbsoluteGravityStart()
                text = LocaleController.formatPluralString("messages", items.size)
            })
        }
        val side = HEADER_GAP * 2 + HEADER_BUTTON
        bar.addView(title, LayoutHelper.createFrameRelatively(LayoutHelper.WRAP_CONTENT.toFloat(), HEADER_BUTTON.toFloat(), Gravity.START or Gravity.CENTER_VERTICAL, side, 0f, side, 0f))

        val action = circle(context, if (expanded) R.drawable.msg_views else R.drawable.msg_send).apply {
            contentDescription = LocaleController.getString(R.string.Done)
            setOnClickListener { if (expanded) apply() else done() }
        }
        trailing = action
        bar.addView(action, LayoutHelper.createFrameRelatively(HEADER_BUTTON.toFloat(), HEADER_BUTTON.toFloat(), Gravity.END or Gravity.CENTER_VERTICAL, 0f, 0f, HEADER_GAP, 0f))
        return bar
    }

    private fun createPanel(context: Context): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Theme.createRoundRectDrawable(dp(24f), Theme.getColor(Theme.key_chat_messagePanelBackground, resourceProvider))
        }
        val accent = Theme.getColor(Theme.key_chat_messagePanelSend, resourceProvider)
        val rtl = LocaleController.isRTL
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), 0, dp(4f), 0)
        }
        fun addTool(child: View, params: LinearLayout.LayoutParams) {
            header.addView(child, if (rtl) 0 else -1, params)
        }
        addTool(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.msg_edit)
            colorFilter = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN)
        }, LayoutHelper.createLinear(40, 44))
        addTool(TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            typeface = AndroidUtilities.bold()
            setTextColor(accent)
            text = LocaleController.getString(if (items[selected].isMedia) R.string.Caption else R.string.EditMessage)
            gravity = LayoutHelper.getAbsoluteGravityStart()
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            label = this
        }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 4, 0, 4, 0))

        fun tool(icon: Int, description: Int, click: (View) -> Unit) = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(icon)
            colorFilter = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN)
            background = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourceProvider), Theme.RIPPLE_MASK_CIRCLE_20DP)
            contentDescription = LocaleController.getString(description)
            setOnClickListener { click(it) }
        }
        if (multi && NaConfig.forwardFindReplace.Bool()) {
            addTool(tool(R.drawable.msg_search, R.string.ForwardProReplace) { replaceText() }, LayoutHelper.createLinear(40, 44))
        }
        mediaTool = tool(R.drawable.msg_gallery, R.string.ForwardProReplaceMedia) { showMediaOptions(it) }
        addTool(mediaTool!!, LayoutHelper.createLinear(40, 44))
        addTool(tool(R.drawable.msg_retry, R.string.Reset) { confirmReset() }, LayoutHelper.createLinear(40, 44))
        addTool(tool(R.drawable.msg_link, R.string.ForwardProLinks) {
            editor?.setText(ForwardProHelper.removeLinks(texts[selected]))
            editor?.setSelection(editor?.text?.length ?: 0)
        }, LayoutHelper.createLinear(40, 44))
        addTool(tool(R.drawable.msg_close, R.string.Close) { setExpanded(false) }, LayoutHelper.createLinear(40, 44))
        box.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46))

        val lines = maxEditorLines.coerceIn(3, 24)
        val edit = object : EditTextCaption(context, resourceProvider) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                // never taller than two thirds of the free space, so the preview and the buttons stay visible with the keyboard open
                val maxHeightSpec = if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.AT_MOST) {
                    View.MeasureSpec.makeMeasureSpec(View.MeasureSpec.getSize(heightMeasureSpec) * 2 / 3, View.MeasureSpec.AT_MOST)
                } else {
                    heightMeasureSpec
                }
                super.onMeasure(widthMeasureSpec, maxHeightSpec)
            }
        }.apply {
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            setTextColor(Theme.getColor(Theme.key_chat_messagePanelText, resourceProvider))
            setHintTextColor(Theme.getColor(Theme.key_chat_messagePanelHint, resourceProvider))
            hint = LocaleController.getString(if (items[selected].isMedia) R.string.ForwardProEditorPlaceholder else R.string.Message)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 1
            maxLines = lines
            isVerticalScrollBarEnabled = true
            gravity = LayoutHelper.getAbsoluteGravityStart() or Gravity.TOP
            if (rtl) textDirection = View.TEXT_DIRECTION_FIRST_STRONG_RTL
            setCursorColor(Theme.getColor(Theme.key_chat_messagePanelCursor, resourceProvider))
            setCursorSize(dp(20f))
            setCursorWidth(1.5f)
            setPadding(dp(if (rtl) 8f else 16f), dp(8f), dp(if (rtl) 16f else 8f), dp(12f))
            setText(texts[selected])
            setSelection(text?.length ?: 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    texts[selected] = SpannableStringBuilder(s ?: "")
                }
            })
        }
        editor = edit

        val send = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.msg_send)
            colorFilter = PorterDuffColorFilter(0xffffffff.toInt(), PorterDuff.Mode.SRC_IN)
            background = Theme.createCircleDrawable(dp(38f), accent)
            contentDescription = LocaleController.getString(R.string.Done)
            setOnClickListener { done() }
        }
        val inputRow = LinearLayout(context).apply { gravity = Gravity.BOTTOM }
        inputRow.addView(edit, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        inputRow.addView(send, if (rtl) 0 else -1, LayoutHelper.createLinear(38, 38, Gravity.BOTTOM, if (rtl) 8 else 0, 0, if (rtl) 0 else 8, 8))
        box.addView(inputRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        return box
    }

    // ---------------------------------------------------------------- media (ours)

    private fun updateMediaTool() {
        val item = items.getOrNull(selected) ?: return
        mediaTool?.visibility = if (ForwardProHelper.mediaReplaceable(item.carrier)) View.VISIBLE else View.GONE
    }

    private fun showMediaOptions(anchor: View) {
        val index = selected
        val item = items.getOrNull(index) ?: return
        if (!ForwardProHelper.mediaReplaceable(item.carrier)) return
        val options = ItemOptions.makeOptions(this, anchor)
        // r32: the picker opens once the menu (and its dim) has closed
        options.add(R.drawable.msg_gallery, LocaleController.getString(R.string.ForwardProReplaceMediaGallery)) { AndroidUtilities.runOnUIThread({ pick(index, false) }, 200) }
        options.add(R.drawable.msg_sendfile, LocaleController.getString(R.string.ForwardProReplaceMediaFile)) { AndroidUtilities.runOnUIThread({ pick(index, true) }, 200) }
        val current = media[index]
        if (current?.kind == MediaReplacement.KIND_PHOTO || current == null && item.carrier.isPhoto) {
            options.add(R.drawable.msg_photoeditor, LocaleController.getString(R.string.ForwardProEditPhoto)) { editPhoto(index) }
        }
        if (current != null) {
            options.add(R.drawable.msg_retry, LocaleController.getString(R.string.ForwardProRestoreMedia)) {
                media.remove(index)
                showPreview()
            }
        }
        options.show()
    }

    private fun pick(index: Int, file: Boolean) {
        pickingFor = index
        pickingFile = file
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT)
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            if (file) {
                intent.type = "*/*"
            } else {
                intent.type = "*/*"
                intent.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
            }
            startActivityForResult(intent, REQUEST_PICK)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    override fun onActivityResultFragment(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResultFragment(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        val index = pickingFor
        if (index !in items.indices) return
        val ctx = parentActivity ?: return
        val resolver = ctx.contentResolver
        val asFile = pickingFile
        // r32: only the uri is kept (name and type read off the UI thread); the file is read when it is sent, where the
        // message shows its upload progress, as Telegram's attach does. Nothing is copied or decoded here.
        Utilities.globalQueue.postRunnable {
            val mime = try {
                resolver.getType(uri)
            } catch (e: Throwable) {
                null
            } ?: ""
            val name = displayName(resolver, uri)
            val ext = name?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() && it.length <= 8 }
                ?: android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
            AndroidUtilities.runOnUIThread {
                if (parentActivity == null || fragmentView == null) return@runOnUIThread
                val kind = when {
                    asFile -> MediaReplacement.KIND_FILE
                    mime.startsWith("video/") -> MediaReplacement.KIND_VIDEO
                    else -> MediaReplacement.KIND_PHOTO
                }
                media[index] = MediaReplacement(null, kind, name, uri.toString(), ext)
                showPreview()
                Toast.makeText(ctx, LocaleController.getString(R.string.ForwardProMediaCopyNotice), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun displayName(resolver: android.content.ContentResolver, uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Throwable) {
        null
    }

    private fun sourceFile(message: MessageObject): File? {
        val attach = message.messageOwner.attachPath
        if (!attach.isNullOrEmpty()) File(attach).takeIf { it.exists() && it.length() > 0 }?.let { return it }
        val loader = FileLoader.getInstance(currentAccount)
        loader.getPathToMessage(message.messageOwner, false, true)?.takeIf { it.exists() && it.length() > 0 }?.let { return it }
        loader.getPathToMessage(message.messageOwner, true, true)?.takeIf { it.exists() && it.length() > 0 }?.let { return it }
        val size = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize())
        if (size != null) {
            loader.getPathToAttach(size, true)?.takeIf { it.exists() && it.length() > 0 }?.let { return it }
            loader.getPathToAttach(size, false)?.takeIf { it.exists() && it.length() > 0 }?.let { return it }
        }
        return null
    }

    private fun editPhoto(index: Int) {
        val item = items.getOrNull(index) ?: return
        val picked = media[index]?.takeIf { it.kind == MediaReplacement.KIND_PHOTO && it.path == null && it.uri != null }
        if (picked != null) {
            // r32: a picked photo is read off the UI thread
            Utilities.globalQueue.postRunnable {
                val file = tw.nekomimi.nekogram.helpers.NoQuoteForwardHelper.resolveReplacementFile(picked)
                AndroidUtilities.runOnUIThread {
                    if (parentActivity == null || fragmentView == null || media[index] !== picked) return@runOnUIThread
                    if (file == null) {
                        Toast.makeText(parentActivity, LocaleController.getString(R.string.UnknownError), Toast.LENGTH_SHORT).show()
                        return@runOnUIThread
                    }
                    openPhotoEditor(index, file.absolutePath)
                }
            }
            return
        }
        val path = media[index]?.takeIf { it.kind == MediaReplacement.KIND_PHOTO }?.path ?: sourceFile(item.carrier)?.absolutePath
        openPhotoEditor(index, path)
    }

    private fun openPhotoEditor(index: Int, path: String?) {
        val activity = parentActivity ?: return
        if (path == null) {
            Toast.makeText(activity, LocaleController.getString(R.string.PleaseDownload), Toast.LENGTH_SHORT).show()
            return
        }
        AndroidUtilities.hideKeyboard(editor)
        val entry = MediaController.PhotoEntry(0, 0, 0, path, 0, false, 0, 0, 0)
        val photos = ArrayList<Any>()
        photos.add(entry)
        PhotoViewer.getInstance().setParentActivity(this, resourceProvider)
        PhotoViewer.getInstance().openPhotoForSelect(photos, 0, 2, false, object : PhotoViewer.EmptyPhotoViewerProvider() {
            override fun sendButtonPressed(index2: Int, videoEditedInfo: VideoEditedInfo?, notify: Boolean, scheduleDate: Int, scheduleRepeatPeriod: Int, forceDocument: Boolean) {
                val result = entry.imagePath
                if (!result.isNullOrEmpty() && (entry.isCropped || entry.isPainted || entry.isFiltered)) {
                    media[index] = MediaReplacement(result, MediaReplacement.KIND_PHOTO, null)
                    showPreview()
                }
            }

            override fun canCaptureMorePhotos() = false
            override fun allowSendingSubmenu() = false
        }, null)
    }

    // entiny: a tap on the bubble or the empty space beside it opens that message for editing
    private inner class TapRow(context: Context, private val index: Int) : FrameLayout(context) {
        private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (multi || !expanded) select(index)
                return true
            }
        })

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            detector.onTouchEvent(ev)
            return false
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            detector.onTouchEvent(event)
            return true
        }
    }

    private fun mediaRow(ctx: Context, replacement: MediaReplacement): View {
        val row = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(6f), dp(12f), dp(6f))
            background = Theme.createRoundRectDrawable(dp(14f), Theme.getColor(Theme.key_chat_messagePanelBackground, resourceProvider))
        }
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Theme.createRoundRectDrawable(dp(8f), Theme.getColor(Theme.key_chat_messagePanelHint, resourceProvider) and 0x30ffffff)
            clipToOutline = true
        }
        fun showIcon() {
            thumb.scaleType = ImageView.ScaleType.CENTER
            thumb.setImageResource(R.drawable.msg_sendfile)
            thumb.colorFilter = PorterDuffColorFilter(Theme.getColor(Theme.key_chat_messagePanelIcons, resourceProvider), PorterDuff.Mode.SRC_IN)
        }
        fun showBitmap(bitmap: Bitmap) {
            thumb.colorFilter = null
            thumb.scaleType = ImageView.ScaleType.CENTER_CROP
            thumb.setImageBitmap(bitmap)
        }
        // r32: the thumbnail is decoded off the UI thread, once per replacement (a big video froze the editor)
        when {
            replacement.kind == MediaReplacement.KIND_FILE -> showIcon()
            thumbs.containsKey(replacement) -> thumbs[replacement]?.let { showBitmap(it) } ?: showIcon()
            else -> {
                showIcon()
                val resolver = ctx.contentResolver
                Utilities.globalQueue.postRunnable {
                    val bitmap = loadThumb(resolver, replacement)
                    AndroidUtilities.runOnUIThread {
                        thumbs[replacement] = bitmap
                        if (bitmap != null && thumb.isAttachedToWindow) showBitmap(bitmap)
                    }
                }
            }
        }
        row.addView(thumb, LayoutHelper.createLinear(48, 48))
        row.addView(TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setTextColor(Theme.getColor(Theme.key_chat_messagePanelText, resourceProvider))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            text = LocaleController.getString(R.string.ForwardProReplaceMedia) +
                (replacement.name?.let { "\n$it" } ?: if (replacement.kind == MediaReplacement.KIND_PHOTO) "\n" + LocaleController.getString(R.string.ForwardProEditPhoto) else "")
        }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 10, 0, 0, 0))
        return row
    }

    private val thumbs = HashMap<MediaReplacement, Bitmap?>()

    /** Background thread. */
    private fun loadThumb(resolver: android.content.ContentResolver, replacement: MediaReplacement): Bitmap? {
        val size = dp(96f)
        try {
            val uri = replacement.uri?.let { Uri.parse(it) }
            if (uri != null && android.os.Build.VERSION.SDK_INT >= 29) {
                try {
                    return resolver.loadThumbnail(uri, android.util.Size(size, size), null)
                } catch (ignored: Throwable) {
                }
            }
            if (replacement.kind == MediaReplacement.KIND_VIDEO) {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    if (uri != null) retriever.setDataSource(ApplicationLoader.applicationContext, uri) else retriever.setDataSource(replacement.path)
                    val frame = retriever.getFrameAtTime(0) ?: return null
                    val scale = size.toFloat() / max(frame.width, frame.height)
                    return if (scale < 1f) Bitmap.createScaledBitmap(frame, max(1, (frame.width * scale).toInt()), max(1, (frame.height * scale).toInt()), true) else frame
                } finally {
                    try {
                        retriever.release()
                    } catch (ignored: Throwable) {
                    }
                }
            }
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            if (uri != null) resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } else BitmapFactory.decodeFile(replacement.path, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) return null
            o.inSampleSize = max(1, max(o.outWidth, o.outHeight) / size)
            o.inJustDecodeBounds = false
            return if (uri != null) resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } else BitmapFactory.decodeFile(replacement.path, o)
        } catch (e: Throwable) {
            FileLog.e(e)
            return null
        }
    }

    private fun showPreview() {
        val ctx = context ?: return
        val holder = previewHolder ?: return
        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        for (i in items.indices) {
            val item = items[i]
            val message = if (item.editable) copyWithText(item.carrier, texts[i]) else item.carrier
            val cell = ChatMessageCell(ctx, currentAccount, false, null, resourceProvider).apply {
                isChat = false
                setFullyDraw(true)
                delegate = object : ChatMessageCell.ChatMessageCellDelegate {
                    override fun canPerformActions() = true
                }
                setMessageObject(message, null, false, false, false)
            }
            val row = TapRow(ctx, i)
            val inner = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            inner.addView(cell, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            media[i]?.let {
                inner.addView(mediaRow(ctx, it), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                    if (LocaleController.isRTL) Gravity.LEFT else Gravity.RIGHT, 12, 2, 12, 6))
            }
            row.addView(inner, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            column.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        holder.setOnClickListener { if (!expanded) select(selected) }
        holder.removeAllViews()
        holder.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    // entiny: the original message stays untouched, the preview renders a serialized copy with the edited text
    private fun copyWithText(source: MessageObject, text: CharSequence): MessageObject {
        val owner = source.messageOwner
        val data = SerializedData(owner.objectSize)
        owner.serializeToStream(data)
        val read = SerializedData(data.toByteArray())
        val copy = TLRPC.Message.TLdeserialize(read, read.readInt32(false), false)
        val holder = arrayOf<CharSequence>(SpannableStringBuilder(text))
        val entities = MediaDataController.getInstance(currentAccount).getEntities(holder, true)
        copy.message = holder[0].toString()
        copy.entities = entities ?: ArrayList()
        // r33: the TL copy loses the local fields (the file's local path is only serialized for own outgoing messages,
        // dialog_id never) and was built without checking the media on disk, so a downloaded photo / video / file showed
        // as not downloaded in the preview and the cell started loading it again. Keep them and check the disk.
        copy.attachPath = owner.attachPath
        copy.dialog_id = owner.dialog_id
        if (copy.params == null && owner.params != null) copy.params = HashMap(owner.params)
        return MessageObject(currentAccount, copy, true, true).apply {
            if (source.mediaExists) mediaExists = true
            if (source.attachPathExists) attachPathExists = true
        }
    }

    private fun drawWallpaper(canvas: Canvas, width: Int, height: Int) {
        val drawable = Theme.getCachedWallpaperNonBlocking() ?: return
        drawable.alpha = 255
        if (drawable is BitmapDrawable) {
            canvas.save()
            if (drawable.tileModeX == Shader.TileMode.REPEAT) {
                val scale = 2.0f / AndroidUtilities.density
                canvas.scale(scale, scale)
                drawable.setBounds(0, 0, ceil(width / scale).toInt(), ceil(height / scale).toInt())
            } else {
                val scale = max(width.toFloat() / drawable.intrinsicWidth, height.toFloat() / drawable.intrinsicHeight)
                val w = ceil(drawable.intrinsicWidth * scale).toInt()
                val h = ceil(drawable.intrinsicHeight * scale).toInt()
                val x = (width - w) / 2
                val y = (height - h) / 2
                canvas.clipRect(0, 0, width, height)
                drawable.setBounds(x, y, x + w, y + h)
            }
            drawable.draw(canvas)
            canvas.restore()
        } else {
            drawable.setBounds(0, 0, width, height)
            drawable.draw(canvas)
        }
    }

    companion object {
        private const val REQUEST_PICK = 31031
        private const val HEADER_BUTTON = 46
        private const val HEADER_GAP = 6f
    }
}
