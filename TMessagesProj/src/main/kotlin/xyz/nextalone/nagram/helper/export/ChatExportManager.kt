package xyz.nextalone.nagram.helper.export

import android.content.Intent
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.LaunchActivity
import java.io.File

/**
 * Owns the running export, so it lives on when the sheet is closed or the chat is left. One export at
 * a time (a second chat waits until the first is finished). The progress sheet and the foreground
 * service only observe it. Everything here runs on the UI thread.
 */
object ChatExportManager {

    internal const val EXTRA_SHOW = "nagramChatExportShow"
    internal const val EXTRA_ACCOUNT = "nagramChatExportAccount"
    internal const val EXTRA_DIALOG = "nagramChatExportDialog"
    internal const val EXTRA_TITLE = "nagramChatExportTitle"
    internal const val EXTRA_FOLDER = "nagramChatExportFolder"
    internal const val EXTRA_FILE = "nagramChatExportFile"
    internal const val EXTRA_MIME = "nagramChatExportMime"
    internal const val EXTRA_MESSAGES = "nagramChatExportMessages"
    internal const val EXTRA_SKIPPED = "nagramChatExportSkipped"
    internal const val EXTRA_PARTIAL = "nagramChatExportPartial"
    internal const val ACTION_RESULT = "xyz.nextalone.nagram.action.CHAT_EXPORT_RESULT"

    internal const val SHOW_PROGRESS = 1
    internal const val SHOW_CONFIRM_CANCEL = 2
    internal const val SHOW_RESULT = 3
    internal const val SHOW_RESULT_VIEW = 4
    internal const val SHOW_RESULT_FOLDER = 5

    internal var job: ExportJob? = null
        private set
    internal var progress: ExportProgress? = null
        private set

    private val listeners = ArrayList<Observer>()
    private var visibleSheet: ExportProgressSheet? = null

    internal interface Observer {
        fun onProgress(progress: ExportProgress)
        fun onFinished(progress: ExportProgress?)
    }

    internal fun addObserver(observer: Observer) {
        if (!listeners.contains(observer)) listeners.add(observer)
    }

    internal fun removeObserver(observer: Observer) {
        listeners.remove(observer)
    }

    internal fun isRunning(account: Int, dialogId: Long): Boolean =
        job?.let { it.account == account && it.dialogId == dialogId } == true

    internal fun start(fragment: BaseFragment, account: Int, dialogId: Long, title: String, options: ExportOptions) {
        if (job != null) return
        val newJob = ExportJob(account, dialogId, title, options, jobListener)
        job = newJob
        progress = newJob.snapshot()
        newJob.start()
        ChatExportService.start()
        showProgress(fragment)
    }

    internal fun stopAndSave() {
        job?.stopAndSave()
    }

    internal fun cancel() {
        job?.cancel()
    }

    // Android 15 limits dataSync services in the background to 6 hours a day: save rather than lose the work
    internal fun onBackgroundTimeLimit() {
        job?.let {
            if (!it.stopRequested && !it.cancelled) it.stopAndSave()
        }
    }

    internal fun showProgress(fragment: BaseFragment?, confirmCancel: Boolean = false) {
        val f = fragment ?: return
        if (job == null) return
        val activity = f.parentActivity ?: return
        val sheet = visibleSheet?.takeIf { it.isShowing } ?: ExportProgressSheet(activity, f).also { it.show() }
        if (confirmCancel) sheet.confirmCancel()
    }

    internal fun attachSheet(sheet: ExportProgressSheet) {
        visibleSheet = sheet
    }

    internal fun detachSheet(sheet: ExportProgressSheet) {
        if (visibleSheet === sheet) visibleSheet = null
    }

    private val jobListener = object : ExportJob.Listener {
        override fun onProgress(job: ExportJob, progress: ExportProgress) = onJobProgress(job, progress)
        override fun onFinished(job: ExportJob, result: ExportResult?, error: String?, cancelled: Boolean) =
            onJobFinished(job, result, error, cancelled)
    }

    private fun onJobProgress(job: ExportJob, progress: ExportProgress) {
        if (job !== this.job) return
        this.progress = progress
        listeners.toList().forEach { it.onProgress(progress) }
        ChatExportService.update(progress)
    }

    private fun onJobFinished(job: ExportJob, result: ExportResult?, error: String?, cancelled: Boolean) {
        if (job !== this.job) return
        this.job = null
        val last = progress
        progress = null
        ChatExportService.stop()
        val sheet = visibleSheet?.takeIf { it.isShowing }
        // the screen the sheet was opened from may be gone by now (the chat was closed)
        val sheetFragment = sheet?.fragment?.takeIf { it.parentActivity != null }
            ?: if (sheet != null) LaunchActivity.getSafeLastFragment() else null
        listeners.toList().forEach { it.onFinished(last) }
        if (cancelled) return
        val inApp = !ApplicationLoader.mainInterfacePaused
        val fragment = sheetFragment ?: LaunchActivity.getSafeLastFragment()
        if (result != null) {
            // nobody is looking at the sheet (or the app is in the background): leave a notification
            if (sheetFragment == null || !inApp) ChatExportService.notifyDone(result)
            if (sheetFragment != null) {
                ExportResultUi.showSaved(sheetFragment, result)
            } else if (fragment != null && inApp) {
                BulletinFactory.of(fragment).createSimpleBulletin(
                    R.raw.contact_check,
                    LocaleController.formatString(R.string.ChatExportDoneTitle, job.title),
                    LocaleController.getString(R.string.ChatExportView),
                ) {
                    ChatExportService.cancelDoneNotification()
                    LaunchActivity.getSafeLastFragment()?.let { ExportResultUi.showSaved(it, result) }
                }.show()
            }
        } else {
            val message = error ?: LocaleController.getString(R.string.ChatExportFailed)
            if (sheetFragment == null || !inApp) ChatExportService.notifyFailed(job.title, message)
            if (fragment != null && inApp) {
                BulletinFactory.of(fragment).createErrorBulletin(message).show()
            }
        }
    }

    /**
     * Called by LaunchActivity for every intent. Returns true when the intent was only for the export
     * (a tap on the finished-export notification); the progress notification opens the chat as a normal
     * "openchat" intent and the sheet is shown on top of it, so that one returns false.
     */
    @JvmStatic
    fun handleIntent(intent: Intent?): Boolean {
        val show = intent?.getIntExtra(EXTRA_SHOW, 0) ?: 0
        if (show == 0) return false
        if (intent!!.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) {
            intent.removeExtra(EXTRA_SHOW)
            return false
        }
        intent.removeExtra(EXTRA_SHOW)
        when (show) {
            SHOW_PROGRESS, SHOW_CONFIRM_CANCEL -> {
                // after the chat this intent opens is on screen
                AndroidUtilities.runOnUIThread({
                    showProgress(LaunchActivity.getSafeLastFragment(), show == SHOW_CONFIRM_CANCEL)
                }, 600)
                return false
            }
            SHOW_RESULT, SHOW_RESULT_VIEW, SHOW_RESULT_FOLDER -> {
                val result = resultFromIntent(intent) ?: return true
                ChatExportService.cancelDoneNotification()
                AndroidUtilities.runOnUIThread({
                    val fragment = LaunchActivity.getSafeLastFragment() ?: return@runOnUIThread
                    when (show) {
                        SHOW_RESULT_VIEW -> ExportResultUi.view(fragment, result.mainFile, result.mime)
                        SHOW_RESULT_FOLDER -> ExportResultUi.openFolder(fragment, result.folder)
                        else -> ExportResultUi.showSaved(fragment, result)
                    }
                }, 300)
                return true
            }
        }
        return false
    }

    internal fun putResult(intent: Intent, result: ExportResult): Intent = intent
        .putExtra(EXTRA_ACCOUNT, result.account)
        .putExtra(EXTRA_DIALOG, result.dialogId)
        .putExtra(EXTRA_TITLE, result.title)
        .putExtra(EXTRA_FOLDER, result.folder.absolutePath)
        .putExtra(EXTRA_FILE, result.mainFile.absolutePath)
        .putExtra(EXTRA_MIME, result.mime)
        .putExtra(EXTRA_MESSAGES, result.messages)
        .putExtra(EXTRA_SKIPPED, result.skipped)
        .putExtra(EXTRA_PARTIAL, result.partial)

    // the notification can outlive the process, so it carries the whole result
    private fun resultFromIntent(intent: Intent): ExportResult? {
        val folder = intent.getStringExtra(EXTRA_FOLDER) ?: return null
        val file = intent.getStringExtra(EXTRA_FILE) ?: return null
        val mainFile = File(file)
        if (!mainFile.exists()) return null
        return ExportResult(
            account = intent.getIntExtra(EXTRA_ACCOUNT, 0),
            dialogId = intent.getLongExtra(EXTRA_DIALOG, 0L),
            title = intent.getStringExtra(EXTRA_TITLE) ?: "",
            folder = File(folder),
            mainFile = mainFile,
            mime = intent.getStringExtra(EXTRA_MIME) ?: "text/html",
            messages = intent.getIntExtra(EXTRA_MESSAGES, 0),
            skipped = intent.getIntExtra(EXTRA_SKIPPED, 0),
            partial = intent.getBooleanExtra(EXTRA_PARTIAL, false),
            note = null,
        )
    }
}
