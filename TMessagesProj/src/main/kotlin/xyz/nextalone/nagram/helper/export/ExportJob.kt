package xyz.nextalone.nagram.helper.export

import org.telegram.tlgen.*

import android.media.MediaScannerConnection
import android.os.SystemClock
import org.telegram.SQLite.SQLiteDatabase
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DispatchQueue
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.NativeByteBuffer
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * One chat export, independent of any screen. Everything below runs on the job's own [queue] (one
 * thread), so the state needs no locks; only [cancelled] / [stopRequested] are set from outside.
 *
 * Phases: collect the chosen range page by page into an on-disk [ExportSpool] (HTML also notes which
 * messages carry wanted media), download that media a few files at a time, then write the archive.
 * "Stop and save" jumps straight to writing with what is there; Cancel drops everything.
 *
 * History paging (messages.getHistory, 100 per page, results newest first):
 *  - All / Last N: offset_id = the oldest id seen so far, walking back from the newest message.
 *  - Date range: the first page starts at offset_date = the day after "to", then offset_id paging,
 *    stopping at the first message older than "from". Nothing newer than the range is fetched.
 *  - First N: walks forward from the oldest message: offset_id = newest id seen + 1 with
 *    add_offset = -100 returns the 100 messages just above it, min_id drops any overlap.
 */
internal class ExportJob(
    val account: Int,
    val dialogId: Long,
    val title: String,
    val options: ExportOptions,
    private val listener: Listener,
) {
    interface Listener {
        // both on the UI thread
        fun onProgress(job: ExportJob, progress: ExportProgress)
        fun onFinished(job: ExportJob, result: ExportResult?, error: String?, cancelled: Boolean)
    }

    private val queue = DispatchQueue("nagramChatExport")
    private val controller = MessagesController.getInstance(account)

    @Volatile
    var cancelled = false
        private set

    @Volatile
    var stopRequested = false
        private set

    @Volatile
    private var phase = ExportPhase.PREPARING

    private val rangeLabel = options.rangeLabel()
    private val newestFirst = options.rangeKind != ExportRangeKind.FIRST
    private val spool = ExportSpool(
        File(ExportSpool.root(), "${account}_${dialogId}_${System.currentTimeMillis()}"),
        newestFirst,
    )
    private var peer: TLGen_InputPeer? = null
    private var reqId = 0
    private var estimate = -1
    private var firstPage = true
    private var pages = 0
    private var retries = 0
    private var pageDelay = BASE_PAGE_DELAY_MS
    private var floodUntil = 0L

    // paging cursors: oldest id taken so far (walking back) / newest id taken so far (walking forward)
    private var minTakenId = Int.MAX_VALUE
    private var maxTakenId = 0
    private var offsetId = 0

    private var partial = false
    private var note: String? = null
    private var finished = false

    // media
    private val items = ArrayList<ExportItem>()
    private val usedNames = HashSet<String>()
    private val outstanding = ArrayList<ExportItem>()
    private var nextItem = 0
    private var mediaDone = 0
    private var lastActivityAt = 0L
    private var observer: NotificationCenter.NotificationCenterDelegate? = null
    private var stallCheck: Runnable? = null

    // saving
    private var saveDone = 0
    private var saveTotal = 0
    private var lastPublishAt = 0L

    fun start() {
        queue.postRunnable { prepare() }
    }

    fun stopAndSave() {
        if (cancelled || stopRequested) return
        stopRequested = true
        queue.postRunnable {
            publish(true)
            when (phase) {
                ExportPhase.PREPARING, ExportPhase.COLLECTING -> {
                    phase = ExportPhase.COLLECTING
                    finishCollecting()
                }
                ExportPhase.MEDIA -> finishMedia()
                else -> {}
            }
        }
    }

    fun cancel() {
        if (cancelled) return
        cancelled = true
        queue.postRunnable {
            if (reqId != 0) ConnectionsManager.getInstance(account).cancelRequest(reqId, true)
            reqId = 0
            if (phase == ExportPhase.MEDIA) cancelOutstandingDownloads()
            removeObserver()
            phase = ExportPhase.CANCELLED
            report(null, null, true)
        }
    }

    fun snapshot(): ExportProgress {
        val now = SystemClock.elapsedRealtime()
        return ExportProgress(
            account = account,
            dialogId = dialogId,
            title = title,
            html = options.html,
            rangeLabel = rangeLabel,
            phase = phase,
            messages = spool.count,
            estimate = estimate,
            mediaDone = mediaDone,
            mediaTotal = items.size,
            saveDone = saveDone,
            saveTotal = saveTotal,
            floodWaitSeconds = if (floodUntil > now) ((floodUntil - now + 999) / 1000).toInt() else 0,
            stopping = stopRequested,
        )
    }

    private fun publish(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPublishAt < PUBLISH_INTERVAL_MS) return
        lastPublishAt = now
        val progress = snapshot()
        AndroidUtilities.runOnUIThread { listener.onProgress(this, progress) }
    }

    // ---- collecting ----

    private fun prepare() {
        if (cancelled) return
        // spools an export killed with the process left behind (only one export runs at a time)
        ExportSpool.deleteStale()
        publish(true)
        peer = controller.getInputPeer(dialogId)
        if (peer == null || peer is TLGen_InputPeer_inputPeerEmpty) {
            fail(LocaleController.getString(R.string.ChatExportFailed))
            return
        }
        if (options.rangeKind == ExportRangeKind.DATES) estimateDateRange() else beginCollecting()
    }

    // one messages.search with an empty query counts the messages in the date range
    private fun estimateDateRange() {
        val req = TLMethod_messages_search()
        req.peer = peer
        req.q = ""
        req.filter = TLGen_MessagesFilter_inputMessagesFilterEmpty()
        req.min_date = options.rangeFrom - 1
        req.max_date = options.rangeToExclusive()
        req.limit = 1
        reqId = ConnectionsManager.getInstance(account).sendRequest(req) { response, _ ->
            queue.postRunnable {
                reqId = 0
                if (cancelled || phase != ExportPhase.PREPARING) return@postRunnable
                if (response is TLGen_messages_Messages) {
                    estimate = if (response.count > 0) response.count else response.messages.size
                }
                beginCollecting()
            }
        }
    }

    private fun beginCollecting() {
        phase = ExportPhase.COLLECTING
        publish(true)
        requestPage()
    }

    private fun requestPage() {
        if (cancelled || phase != ExportPhase.COLLECTING) return
        val req = TLMethod_messages_getHistory()
        req.peer = peer
        req.limit = PAGE_SIZE
        when (options.rangeKind) {
            ExportRangeKind.FIRST -> {
                req.offset_id = maxTakenId + 1
                req.add_offset = -PAGE_SIZE
                req.min_id = maxTakenId
            }
            ExportRangeKind.DATES -> {
                if (offsetId == 0) req.offset_date = options.rangeToExclusive() else req.offset_id = offsetId
            }
            else -> req.offset_id = offsetId
        }
        reqId = ConnectionsManager.getInstance(account).sendRequest(req) { response, error ->
            queue.postRunnable { onPage(response, error) }
        }
    }

    private fun onPage(response: TLObject?, error: TLRPC.TL_error?) {
        reqId = 0
        if (cancelled || phase != ExportPhase.COLLECTING) return
        if (error != null || response !is TLGen_messages_Messages) {
            onPageError(error)
            return
        }
        retries = 0
        pages++
        val users = ArrayList(response.users)
        val chats = ArrayList(response.chats)
        AndroidUtilities.runOnUIThread {
            controller.putUsers(users, false)
            controller.putChats(chats, false)
        }
        if (firstPage) {
            firstPage = false
            if (options.rangeKind != ExportRangeKind.DATES) {
                val total = if (response.count > 0) response.count else response.messages.size
                estimate = when (options.rangeKind) {
                    ExportRangeKind.LAST, ExportRangeKind.FIRST -> minOf(total, options.rangeCount)
                    else -> total
                }
            }
        }

        val messages = if (newestFirst) response.messages.sortedByDescending { it.id } else response.messages.sortedBy { it.id }
        var reachedEnd = messages.isEmpty()
        var pageMin = Int.MAX_VALUE
        val takenMaxBefore = maxTakenId
        val from = options.rangeFrom
        val toExclusive = if (options.rangeKind == ExportRangeKind.DATES) options.rangeToExclusive() else 0
        for (m in messages) {
            if (m.id < pageMin) pageMin = m.id
            // ids only move one way, which also drops any overlap between pages without remembering every id
            if (newestFirst) {
                if (m.id >= minTakenId) continue
                minTakenId = m.id
            } else {
                if (m.id <= maxTakenId) continue
                maxTakenId = m.id
            }
            if (m is TLRPC.TL_messageEmpty) continue
            if (options.rangeKind == ExportRangeKind.DATES) {
                if (m.date >= toExclusive) continue
                if (m.date < from) {
                    reachedEnd = true
                    break
                }
            }
            if (!options.serviceMessages && isService(m)) continue
            if (!spool.append(m)) continue
            if (options.html) addItem(m, spool.count)
            if ((options.rangeKind == ExportRangeKind.LAST || options.rangeKind == ExportRangeKind.FIRST) &&
                spool.count >= options.rangeCount
            ) {
                reachedEnd = true
                break
            }
        }
        if (!reachedEnd) {
            if (newestFirst) {
                // the next page starts below the oldest message of this one; no progress means the start of the chat
                if (offsetId != 0 && pageMin >= offsetId) reachedEnd = true else offsetId = pageMin
            } else if (maxTakenId == takenMaxBefore) {
                // walking forward, a page with nothing newer means the newest message was reached
                reachedEnd = true
            }
        }
        publish()
        if (pages % SPACE_CHECK_PAGES == 0 && lowOnSpace(ExportSpool.root())) {
            partial = true
            note = LocaleController.getString(R.string.ChatExportLowSpace)
            finishCollecting()
            return
        }
        if (reachedEnd) {
            finishCollecting()
        } else {
            pageDelay = maxOf(BASE_PAGE_DELAY_MS, pageDelay - 10)
            queue.postRunnable({ requestPage() }, pageDelay)
        }
    }

    private fun onPageError(error: TLRPC.TL_error?) {
        val text = error?.text ?: ""
        val flood = floodSeconds(text)
        if (flood > 0) {
            // Telegram asks to slow down: wait as told, then go on more slowly
            pageDelay = minOf(MAX_PAGE_DELAY_MS, maxOf(pageDelay * 2, 500L))
            floodUntil = SystemClock.elapsedRealtime() + flood * 1000L
            tickFlood()
            queue.postRunnable({
                floodUntil = 0
                publish(true)
                requestPage()
            }, flood * 1000L + 300L)
            return
        }
        FileLog.e("ChatExport: getHistory failed for $dialogId: $text")
        val fatal = text.startsWith("CHANNEL_PRIVATE") || text.startsWith("CHANNEL_INVALID") ||
            text.startsWith("PEER_ID_INVALID") || text.startsWith("CHAT_ID_INVALID") ||
            text.startsWith("MSG_ID_INVALID") || text.startsWith("AUTH_KEY")
        if (!fatal && retries < MAX_RETRIES) {
            retries++
            queue.postRunnable({ requestPage() }, minOf(30_000L, 1000L shl retries))
            return
        }
        if (spool.count > 0) {
            partial = true
            note = text.ifEmpty { null }
            finishCollecting()
        } else {
            fail(text.ifEmpty { LocaleController.getString(R.string.ChatExportFailed) })
        }
    }

    // keeps the countdown moving while waiting out a FLOOD_WAIT
    private fun tickFlood() {
        if (cancelled || phase != ExportPhase.COLLECTING) return
        publish(true)
        if (floodUntil > SystemClock.elapsedRealtime()) queue.postRunnable({ tickFlood() }, 1000L)
    }

    private fun finishCollecting() {
        if (phase != ExportPhase.COLLECTING || cancelled) return
        if (reqId != 0) {
            ConnectionsManager.getInstance(account).cancelRequest(reqId, true)
            reqId = 0
        }
        floodUntil = 0
        spool.seal()
        val total = spool.count
        if (total == 0) {
            fail(LocaleController.getString(R.string.ChatExportNothing))
            return
        }
        if (stopRequested) partial = true
        // positions in the final oldest-first order
        if (newestFirst) items.forEach { it.position = total - it.position + 1 }
        items.sortBy { it.position }
        estimate = total
        when {
            !options.html -> finalizeJson()
            items.isEmpty() || stopRequested -> finalizeHtml()
            else -> startMedia()
        }
    }

    // ---- media ----

    private fun addItem(m: TLRPC.Message, arrival: Int) {
        val kind = kindOf(m) ?: return
        if (!options.enabled(kind)) return
        val item = ExportItem(m, kind, entryName(kind, m))
        item.position = arrival
        item.attachName = m.media?.let { media ->
            if (media.photo != null) largestPhotoSize(media.photo)?.let { FileLoader.getAttachFileName(it) }
            else media.document?.let { FileLoader.getAttachFileName(it) }
        }
        if (mediaSizeBytes(m, kind) > options.sizeLimitMb * 1024L * 1024L) item.overLimit = true
        items.add(item)
    }

    private fun startMedia() {
        phase = ExportPhase.MEDIA
        publish(true)
        attachLocalPaths()
        if (cancelled || phase != ExportPhase.MEDIA) return
        val delegate = object : NotificationCenter.NotificationCenterDelegate {
            override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
                if (account != this@ExportJob.account) return
                val name = args.getOrNull(0) as? String
                queue.postRunnable { onFileEvent(id, name) }
            }
        }
        observer = delegate
        AndroidUtilities.runOnUIThread {
            if (observer !== delegate) return@runOnUIThread
            val center = NotificationCenter.getInstance(account)
            for (event in OBSERVED_FILE_EVENTS) center.addObserver(delegate, event)
        }
        lastActivityAt = SystemClock.elapsedRealtime()
        scheduleStallCheck()
        pump()
    }

    private fun onFileEvent(id: Int, name: String?) {
        if (cancelled || phase != ExportPhase.MEDIA) return
        lastActivityAt = SystemClock.elapsedRealtime()
        when (id) {
            NotificationCenter.fileLoadProgressChanged -> return
            // a failed load never reaches disk, so mark it here or it blocks the export forever
            NotificationCenter.fileLoadFailed -> outstanding.forEach { if (!it.done && it.attachName == name) it.failed = true }
        }
        pump()
    }

    private fun pump() {
        if (cancelled || phase != ExportPhase.MEDIA) return
        val loader = FileLoader.getInstance(account)
        val iterator = outstanding.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            if (!item.done) resolve(item)
            if (item.done) {
                iterator.remove()
                mediaDone++
            }
        }
        var budget = PUMP_BUDGET
        while (outstanding.size < MAX_CONCURRENT_DOWNLOADS && nextItem < items.size && budget-- > 0) {
            val item = items[nextItem++]
            if (!item.done) resolve(item)
            if (item.done) {
                mediaDone++
                continue
            }
            item.requested = true
            outstanding.add(item)
            lastActivityAt = SystemClock.elapsedRealtime()
            triggerDownload(loader, item)
        }
        publish()
        if (outstanding.isEmpty() && nextItem >= items.size) {
            finishMedia()
        } else if (budget <= 0 && outstanding.size < MAX_CONCURRENT_DOWNLOADS) {
            // many files were already on disk: continue in the next turn so stop/cancel stay responsive
            queue.postRunnable { pump() }
        }
    }

    // some loads end silently (no loaded/failed event); if nothing moves for a while, skip what's stuck
    private fun scheduleStallCheck() {
        val check = Runnable {
            if (cancelled || phase != ExportPhase.MEDIA) return@Runnable
            if (SystemClock.elapsedRealtime() - lastActivityAt > STALL_TIMEOUT_MS) {
                outstanding.forEach { if (!it.done) resolve(it) }
                outstanding.forEach { if (!it.done) it.failed = true }
                lastActivityAt = SystemClock.elapsedRealtime()
            }
            pump()
            scheduleStallCheck()
        }
        stallCheck = check
        queue.postRunnable(check, STALL_CHECK_INTERVAL_MS)
    }

    private fun finishMedia() {
        if (phase != ExportPhase.MEDIA || cancelled) return
        stallCheck?.let { queue.cancelRunnable(it) }
        stallCheck = null
        removeObserver()
        if (stopRequested) cancelOutstandingDownloads()
        outstanding.clear()
        finalizeHtml()
    }

    private fun removeObserver() {
        val delegate = observer ?: return
        observer = null
        AndroidUtilities.runOnUIThread {
            val center = NotificationCenter.getInstance(account)
            for (event in OBSERVED_FILE_EVENTS) center.removeObserver(delegate, event)
        }
    }

    private fun cancelOutstandingDownloads() {
        val loader = FileLoader.getInstance(account)
        for (item in outstanding) {
            if (item.done) continue
            val media = item.message.media ?: continue
            try {
                if (media.photo != null) {
                    largestPhotoSize(media.photo)?.let { loader.cancelLoadFile(it) }
                } else {
                    media.document?.let { loader.cancelLoadFile(it) }
                }
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }

    private fun resolve(item: ExportItem) {
        val loader = FileLoader.getInstance(account)
        val media = item.message.media ?: return
        val local = item.localPath?.let(::File)?.takeIf { it.exists() && it.length() > 0 }
        if (local != null) {
            item.file = local
            return
        }
        val file = if (media.photo != null) {
            val sizes = media.photo.sizes
            var found: File? = null
            for (i in sizes.indices.reversed()) {
                found = listOf(false, true)
                    .mapNotNull { loader.getPathToAttach(sizes[i], it) }
                    .firstOrNull { it.exists() && it.length() > 0 }
                if (found != null) break
            }
            found
        } else {
            val doc = media.document ?: return
            listOf(false, true)
                .mapNotNull { loader.getPathToAttach(doc, it) }
                .firstOrNull { it.exists() && it.length() > 0 }
        }
        if (file != null) item.file = file
    }

    private fun triggerDownload(loader: FileLoader, item: ExportItem) {
        val media = item.message.media ?: run { item.failed = true; return }
        try {
            if (media.photo != null) {
                val photo = media.photo
                val size = largestPhotoSize(photo) ?: run { item.failed = true; return }
                loader.loadFile(ImageLocation.getForPhoto(size, photo), photo, "jpg", FileLoader.PRIORITY_NORMAL, 1)
            } else {
                val doc = media.document ?: run { item.failed = true; return }
                loader.loadFile(doc, media, FileLoader.PRIORITY_NORMAL, 1)
            }
        } catch (e: Exception) {
            item.failed = true
        }
    }

    // own sent media never lands in the download dirs, its original path lives only in the local db row
    private fun attachLocalPaths() {
        val own = items.filter { it.message.out && it.message.id > 0 && !it.overLimit }
        if (own.isEmpty()) return
        val storage = MessagesStorage.getInstance(account)
        val latch = CountDownLatch(1)
        storage.storageQueue.postRunnable {
            try {
                val db = storage.database ?: return@postRunnable
                for (chunk in own.chunked(500)) {
                    if (cancelled) break
                    val found = storedAttachPaths(db, chunk.map { it.message.id })
                    for (item in chunk) item.localPath = found[item.message.id]
                }
            } catch (e: Throwable) {
                FileLog.e(e)
            } finally {
                latch.countDown()
            }
        }
        latch.await(30, TimeUnit.SECONDS)
    }

    private fun storedAttachPaths(db: SQLiteDatabase, mids: Collection<Int>): HashMap<Int, String> {
        val result = HashMap<Int, String>()
        if (mids.isEmpty()) return result
        val cursor = db.queryFinalized("SELECT mid, data FROM messages_v2 WHERE uid = ? AND mid IN (${mids.joinToString(",")})", dialogId)
        try {
            while (cursor.next()) {
                val mid = cursor.intValue(0)
                if (cursor.isNull(1)) continue
                val data: NativeByteBuffer = try {
                    cursor.byteBufferValue(1)
                } catch (e: Throwable) {
                    null
                } ?: continue
                try {
                    TLRPC.Message.TLdeserialize(data, data.readInt32(false), false)?.also { it.readAttachPath(data, 0) }
                        ?.attachPath?.takeIf { it.isNotEmpty() }?.let { result[mid] = it }
                } catch (e: Throwable) {
                    FileLog.e(e)
                } finally {
                    data.reuse()
                }
            }
        } finally {
            cursor.dispose()
        }
        return result
    }

    // ---- writing ----

    private fun finalizeHtml() {
        phase = ExportPhase.SAVING
        if (stopRequested) partial = true
        publish(true)
        val folder = ExportFiles.newExportFolder(title)
        try {
            if (!folder.mkdirs()) throw Exception("cannot create $folder")
            // after Stop and save, files that are already on the device still go in, nothing more is downloaded
            for (item in items) {
                if (cancelled) break
                if (!item.done) {
                    resolve(item)
                    if (!item.done) item.notDownloaded = true
                }
            }
            val toCopy = items.filter { it.file != null }
            // copying the media, then the pages: the writer reports messages written of the total
            saveTotal = toCopy.size + spool.count
            saveDone = 0
            for (item in toCopy) {
                if (cancelled) break
                val src = item.file ?: continue
                try {
                    val dst = File(folder, item.entryName)
                    dst.parentFile?.mkdirs()
                    FileInputStream(src).use { input -> FileOutputStream(dst).use { input.copyTo(it, 64 * 1024) } }
                } catch (e: Exception) {
                    FileLog.e("ChatExport: copy ${item.entryName}: ${e.message}")
                    item.file = null
                    item.failed = true
                }
                saveDone++
                publish()
            }
            if (cancelled) {
                folder.deleteRecursively()
                return
            }
            val skipped = items.count { it.file == null }
            val main = writeHtml(folder, toCopy.size, skipped)
            if (cancelled) {
                folder.deleteRecursively()
                return
            }
            MediaScannerConnection.scanFile(ApplicationLoader.applicationContext, arrayOf(main.absolutePath), arrayOf("text/html"), null)
            report(ExportResult(account, dialogId, title, folder, main, "text/html", spool.count, skipped, partial, note), null, false)
        } catch (e: Throwable) {
            FileLog.e("ChatExport: save folder failed: ${e.message}")
            if (cancelled) {
                folder.deleteRecursively()
                return
            }
            fail(if (e is OutOfMemoryError) LocaleController.getString(R.string.ChatExportOutOfMemory) else e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Streams the spool through the HTML writer, which pages the chat itself (2,000 messages a page,
     * albums never split, replies across pages linked) and walks the feed twice: once to plan the
     * pages, once to write them. The spool is read from disk on each walk, oldest first by id, so
     * memory stays bounded however large the chat is. Returns messages.html.
     */
    private fun writeHtml(folder: File, copied: Int, skipped: Int): File {
        val session = ExportSession(null, account, dialogId)
        session.options = options
        session.items = items
        session.skipped = skipped
        session.rangeLabel = rangeLabel
        session.partial = partial
        session.note = note
        return ExportHtml.write(
            session, controller, title, items, folder,
            feed = { visit -> spool.forEachOldestFirst { m -> visit(m) && !cancelled } },
            progress = { done, total ->
                saveDone = copied + done
                saveTotal = copied + total
                publish()
            },
        )
    }

    private fun finalizeJson() {
        phase = ExportPhase.SAVING
        if (stopRequested) partial = true
        saveTotal = spool.count
        saveDone = 0
        publish(true)
        val root = ExportFiles.exportRoot()
        val file = ExportFiles.uniqueFile(root, "${ExportFiles.safeTitle(title)}_${ExportFiles.stamp()}${ExportJson.FILENAME_SUFFIX}")
        try {
            if (!root.exists() && !root.mkdirs()) throw Exception("cannot create $root")
            ExportJson.write(file, controller, dialogId, title, rangeLabel, partial, spool, { done ->
                saveDone = done
                publish()
            }, { cancelled })
            if (cancelled) {
                file.delete()
                return
            }
            MediaScannerConnection.scanFile(ApplicationLoader.applicationContext, arrayOf(file.absolutePath), arrayOf("application/json"), null)
            report(ExportResult(account, dialogId, title, root, file, "application/json", spool.count, 0, partial, note), null, false)
        } catch (e: Throwable) {
            FileLog.e("ChatExport: save json failed: ${e.message}")
            file.delete()
            if (cancelled) return
            fail(e.message ?: e.javaClass.simpleName)
        }
    }

    // ---- ending ----

    private fun fail(error: String) {
        phase = ExportPhase.FAILED
        report(null, error, false)
    }

    private fun report(result: ExportResult?, error: String?, wasCancelled: Boolean) {
        if (finished) return
        finished = true
        if (phase != ExportPhase.CANCELLED) phase = if (result != null) ExportPhase.DONE else ExportPhase.FAILED
        stallCheck?.let { queue.cancelRunnable(it) }
        removeObserver()
        try {
            spool.delete()
        } catch (e: Exception) {
            FileLog.e(e)
        }
        val progress = snapshot()
        AndroidUtilities.runOnUIThread {
            listener.onProgress(this, progress)
            listener.onFinished(this, result, error, wasCancelled)
        }
        queue.recycle()
    }

    companion object {
        const val PAGE_SIZE = 100
        private const val BASE_PAGE_DELAY_MS = 150L
        private const val MAX_PAGE_DELAY_MS = 3_000L
        private const val MAX_RETRIES = 6
        private const val PUBLISH_INTERVAL_MS = 300L
        private const val SPACE_CHECK_PAGES = 20
        private const val LOW_SPACE_BYTES = 150L * 1024 * 1024
        private const val MAX_CONCURRENT_DOWNLOADS = 6
        private const val PUMP_BUDGET = 200
        private const val STALL_TIMEOUT_MS = 30_000L
        private const val STALL_CHECK_INTERVAL_MS = 5_000L
        private val OBSERVED_FILE_EVENTS = intArrayOf(
            NotificationCenter.fileLoaded,
            NotificationCenter.fileLoadFailed,
            NotificationCenter.fileLoadProgressChanged,
        )

        // FLOOD_WAIT_X / FLOOD_PREMIUM_WAIT_X -> X seconds, 0 for any other error
        fun floodSeconds(text: String): Int {
            if (!text.startsWith("FLOOD_WAIT_") && !text.startsWith("FLOOD_PREMIUM_WAIT_")) return 0
            return text.substringAfterLast('_').toIntOrNull()?.coerceIn(1, 24 * 3600) ?: 5
        }

        fun lowOnSpace(dir: File): Boolean = try {
            val probe = if (dir.exists()) dir else dir.parentFile ?: dir
            probe.usableSpace in 1 until LOW_SPACE_BYTES
        } catch (_: Exception) {
            false
        }

        fun isService(m: TLRPC.Message): Boolean = m is TLRPC.TL_messageService || m.action != null

        fun kindOf(m: TLRPC.Message): ExportMediaKind? {
            val media = m.media ?: return null
            if (media is TLRPC.TL_messageMediaPhoto || media.photo != null) return ExportMediaKind.PHOTO
            val doc = media.document ?: return null
            if (media.voice) return ExportMediaKind.VOICE
            if (media.video) return if (media.round) ExportMediaKind.ROUND else ExportMediaKind.VIDEO
            if (media is TLRPC.TL_messageMediaDocument) {
                for (attr in doc.attributes) {
                    if (attr is TLRPC.TL_documentAttributeSticker) return ExportMediaKind.STICKER
                    if (attr is TLRPC.TL_documentAttributeAnimated) return ExportMediaKind.GIF
                }
                return ExportMediaKind.DOCUMENT
            }
            return null
        }

        private fun mediaSizeBytes(m: TLRPC.Message, kind: ExportMediaKind): Long {
            val media = m.media ?: return 0L
            return when (kind) {
                ExportMediaKind.PHOTO -> largestPhotoSize(media.photo)?.size?.toLong() ?: 0L
                else -> media.document?.size ?: 0L
            }
        }

        private fun largestPhotoSize(photo: TLRPC.Photo?): TLRPC.PhotoSize? = photo?.sizes?.lastOrNull()

        private fun docExt(document: TLRPC.Document?, fallback: String): String {
            val fromName = FileLoader.getDocumentFileName(document).substringAfterLast('.', "")
            if (fromName.isNotEmpty() && fromName.length <= 5) return fromName.lowercase(Locale.US)
            return when (document?.mime_type) {
                "video/mp4" -> "mp4"
                "video/webm" -> "webm"
                "image/webp" -> "webp"
                "application/x-tgsticker" -> "tgs"
                "audio/ogg" -> "ogg"
                "image/gif" -> "gif"
                else -> fallback
            }
        }

        private fun safeFileName(name: String?): String {
            val cleaned = (name ?: "file")
                .replace(Regex("[^\\p{L}\\p{N} ._-]"), "")
                .trim()
                .ifEmpty { "file" }
            return cleaned.take(120)
        }
    }

    // media file names carry the message id, so they stay stable whatever range or order is exported
    private fun entryName(kind: ExportMediaKind, m: TLRPC.Message): String {
        val stamp = SimpleDateFormat("dd-MM-yyyy_HH-mm-ss", Locale.US)
            .apply { timeZone = TimeZone.getDefault() }
            .format(Date(m.date * 1000L))
        val media = m.media
        val id = m.id
        val base = when (kind) {
            ExportMediaKind.PHOTO -> "photos/photo_${id}@$stamp.jpg"
            ExportMediaKind.VIDEO -> "videos/video_${id}@$stamp.${docExt(media?.document, "mp4")}"
            ExportMediaKind.VOICE -> "voice/voice_${id}@$stamp.ogg"
            ExportMediaKind.ROUND -> "video_messages/round_${id}@$stamp.mp4"
            ExportMediaKind.STICKER -> "stickers/sticker_${id}@$stamp.${docExt(media?.document, "webp")}"
            ExportMediaKind.GIF -> "gifs/gif_${id}@$stamp.${docExt(media?.document, "mp4")}"
            ExportMediaKind.DOCUMENT -> "documents/" + safeFileName(FileLoader.getDocumentFileName(media?.document))
        }
        var name = base
        var n = 2
        while (!usedNames.add(name)) {
            name = if (base.contains('.')) base.substringBeforeLast('.') + "($n)." + base.substringAfterLast('.') else "$base($n)"
            n++
        }
        return name
    }
}
