package xyz.nextalone.nagram.helper.export

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import org.telegram.ui.LaunchActivity

/**
 * Keeps the process alive while a chat export runs in the background and shows its progress, with
 * Stop and save / Cancel actions. Started from the foreground (when the export starts), like
 * Telegram's ImportingService; the export itself lives in [ChatExportManager], not here.
 */
class ChatExportService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var foreground = false
    private var lastNotifyAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nagram:chatExport").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> ChatExportManager.stopAndSave()
            ACTION_CANCEL -> ChatExportManager.cancel()
        }
        val progress = ChatExportManager.progress
        if (ChatExportManager.job == null || progress == null) {
            stopSelfSafely()
            return START_NOT_STICKY
        }
        goForeground(progress)
        return START_NOT_STICKY
    }

    private fun goForeground(progress: ExportProgress) {
        val notification = buildProgress(progress)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            foreground = true
        } catch (e: Throwable) {
            // ForegroundServiceStartNotAllowedException, e.g. when the dataSync time limit is used up;
            // the export goes on while the app is open, only without the background guarantee
            FileLog.e(e)
            notifySafely(NOTIFICATION_ID, notification)
        }
    }

    private fun onProgress(progress: ExportProgress) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotifyAt < NOTIFY_INTERVAL_MS) return
        lastNotifyAt = now
        // only onStartCommand tries startForeground: from the background it would throw on every update
        notifySafely(NOTIFICATION_ID, buildProgress(progress))
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // the dataSync time limit is used up (Android 15+): save what is there, then stop being foreground
        FileLog.d("ChatExportService timeout, type = $fgsType")
        ChatExportManager.onBackgroundTimeLimit()
        stopSelfSafely()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Throwable) {
        }
        wakeLock = null
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        NotificationManagerCompat.from(ApplicationLoader.applicationContext).cancel(NOTIFICATION_ID)
    }

    private fun stopSelfSafely() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        foreground = false
        stopSelf()
    }

    companion object {
        private const val NOTIFICATION_ID = 0x4E414558
        private const val DONE_NOTIFICATION_ID = 0x4E414559
        private const val ACTION_STOP = "xyz.nextalone.nagram.action.CHAT_EXPORT_STOP"
        private const val ACTION_CANCEL = "xyz.nextalone.nagram.action.CHAT_EXPORT_CANCEL"
        private const val NOTIFY_INTERVAL_MS = 1000L
        private const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L

        private var instance: ChatExportService? = null

        internal fun start() {
            val context = ApplicationLoader.applicationContext
            try {
                context.startService(Intent(context, ChatExportService::class.java))
            } catch (e: Throwable) {
                FileLog.e(e)
            }
        }

        internal fun update(progress: ExportProgress) {
            instance?.onProgress(progress)
        }

        internal fun stop() {
            val service = instance
            if (service != null) {
                service.stopSelfSafely()
            } else {
                NotificationManagerCompat.from(ApplicationLoader.applicationContext).cancel(NOTIFICATION_ID)
            }
        }

        internal fun notifyDone(result: ExportResult) {
            val context = ApplicationLoader.applicationContext
            val title = LocaleController.formatString(
                if (result.partial) R.string.ChatExportPartialTitle else R.string.ChatExportDoneTitle, result.title
            )
            val text = LocaleController.formatString(
                R.string.ChatExportDoneText, ExportFormat.num(result.messages.toLong()), ExportResultUi.shownPath(result)
            )
            val builder = baseBuilder()
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(resultIntent(context, result, ChatExportManager.SHOW_RESULT, 1))
                .addAction(0, LocaleController.getString(R.string.ChatExportView), resultIntent(context, result, ChatExportManager.SHOW_RESULT_VIEW, 2))
                .addAction(0, LocaleController.getString(R.string.ChatExportShowFolder), resultIntent(context, result, ChatExportManager.SHOW_RESULT_FOLDER, 3))
            notifySafely(DONE_NOTIFICATION_ID, builder.build())
        }

        internal fun notifyFailed(chatTitle: String, error: String) {
            val context = ApplicationLoader.applicationContext
            val open = Intent(context, LaunchActivity::class.java).setAction(Intent.ACTION_MAIN)
            val builder = baseBuilder()
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(LocaleController.formatString(R.string.ChatExportFailedTitle, chatTitle))
                .setContentText(error)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, 4, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            notifySafely(DONE_NOTIFICATION_ID, builder.build())
        }

        internal fun cancelDoneNotification() {
            NotificationManagerCompat.from(ApplicationLoader.applicationContext).cancel(DONE_NOTIFICATION_ID)
        }

        private fun baseBuilder(): NotificationCompat.Builder {
            // the same "other notifications" channel Telegram's import / upload services use
            NotificationsController.checkOtherNotificationsChannel()
            val channel = NotificationsController.OTHER_NOTIFICATIONS_CHANNEL ?: "Other3"
            return NotificationCompat.Builder(ApplicationLoader.applicationContext, channel)
                .setWhen(System.currentTimeMillis())
        }

        private fun buildProgress(p: ExportProgress): android.app.Notification {
            val context = ApplicationLoader.applicationContext
            val fraction = p.fraction()
            val builder = baseBuilder()
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(LocaleController.formatString(R.string.ChatExportNotifTitle, p.title))
                .setContentText(ExportProgressText.line(p))
                .setSubText(p.rangeLabel)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setProgress(1000, if (fraction < 0) 0 else (fraction * 1000).toInt(), fraction < 0)
                .setContentIntent(chatIntent(context, p, ChatExportManager.SHOW_PROGRESS, 10))
            if (!p.stopping && (p.phase == ExportPhase.PREPARING || p.phase == ExportPhase.COLLECTING || p.phase == ExportPhase.MEDIA)) {
                builder.addAction(0, LocaleController.getString(R.string.ChatExportStopSave), serviceIntent(context, ACTION_STOP, 11))
            }
            // Cancel would throw away a lot: then it opens the app and asks first
            val cancel = if (p.worthKeeping()) chatIntent(context, p, ChatExportManager.SHOW_CONFIRM_CANCEL, 12) else serviceIntent(context, ACTION_CANCEL, 12)
            builder.addAction(0, LocaleController.getString(R.string.Cancel), cancel)
            return builder.build()
        }

        // opens the exported chat, then the progress sheet on top of it
        private fun chatIntent(context: Context, p: ExportProgress, show: Int, requestCode: Int): PendingIntent {
            val intent = Intent(context, LaunchActivity::class.java)
            intent.action = "com.tmessages.openchat" + Math.random() + Integer.MAX_VALUE
            intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
            when {
                DialogObject.isEncryptedDialog(p.dialogId) -> intent.putExtra("encId", DialogObject.getEncryptedChatId(p.dialogId))
                p.dialogId > 0 -> intent.putExtra("userId", p.dialogId)
                else -> intent.putExtra("chatId", -p.dialogId)
            }
            intent.putExtra("currentAccount", p.account)
            intent.putExtra(ChatExportManager.EXTRA_SHOW, show)
            return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun resultIntent(context: Context, result: ExportResult, show: Int, requestCode: Int): PendingIntent {
            val intent = Intent(context, LaunchActivity::class.java)
            intent.action = ChatExportManager.ACTION_RESULT + show
            intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
            intent.putExtra(ChatExportManager.EXTRA_SHOW, show)
            ChatExportManager.putResult(intent, result)
            return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun serviceIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, ChatExportService::class.java).setAction(action)
            return PendingIntent.getService(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun notifySafely(id: Int, notification: android.app.Notification) {
            val context = ApplicationLoader.applicationContext
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            try {
                NotificationManagerCompat.from(context).notify(id, notification)
            } catch (e: Throwable) {
                FileLog.e(e)
            }
        }
    }
}
