package xyz.nextalone.nagram.helper.export

import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLRPC
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Collected messages go to disk instead of RAM, so a chat with millions of messages can be exported.
 * Messages are appended in the order they arrive (newest first or oldest first) into chunk files of
 * [CHUNK_SIZE] messages, each a sequence of [length][TL-serialized message]. Reading back always
 * yields oldest first: a chunk is small enough to load and reverse in memory.
 * Only touched from the export job's own queue.
 */
internal class ExportSpool(private val dir: File, private val newestFirst: Boolean) {

    private val chunks = ArrayList<File>()
    private var out: DataOutputStream? = null
    private var inChunk = 0
    var count = 0
        private set
    var failed = 0
        private set

    // false when the message could not be stored (it is then left out of the export)
    fun append(message: TLRPC.Message): Boolean {
        val bytes = try {
            val data = SerializedData()
            message.serializeToStream(data)
            val array = data.toByteArray()
            data.cleanup()
            array
        } catch (e: Throwable) {
            FileLog.e("ChatExport: cannot serialize message ${message.id}: ${e.message}")
            failed++
            return false
        }
        val stream = out ?: openChunk()
        stream.writeInt(bytes.size)
        stream.write(bytes)
        count++
        if (++inChunk >= CHUNK_SIZE) closeChunk()
        return true
    }

    private fun openChunk(): DataOutputStream {
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "chunk_${chunks.size}.bin")
        chunks.add(file)
        inChunk = 0
        return DataOutputStream(BufferedOutputStream(FileOutputStream(file), 64 * 1024)).also { out = it }
    }

    private fun closeChunk() {
        try {
            out?.close()
        } catch (_: Exception) {
        }
        out = null
        inChunk = 0
    }

    // ends writing; call once before reading
    fun seal() = closeChunk()

    /** Every message, oldest first. [block] returns false to stop early. */
    fun forEachOldestFirst(block: (TLRPC.Message) -> Boolean) {
        seal()
        val order = if (newestFirst) chunks.asReversed() else chunks
        for (chunk in order) {
            val list = readChunk(chunk)
            if (newestFirst) list.reverse()
            for (m in list) {
                if (!block(m)) return
            }
        }
    }

    private fun readChunk(file: File): ArrayList<TLRPC.Message> {
        val list = ArrayList<TLRPC.Message>(CHUNK_SIZE)
        if (!file.exists()) return list
        DataInputStream(BufferedInputStream(FileInputStream(file), 64 * 1024)).use { input ->
            while (true) {
                val size = try {
                    input.readInt()
                } catch (_: EOFException) {
                    break
                }
                if (size <= 0 || size > MAX_RECORD) break
                val bytes = ByteArray(size)
                input.readFully(bytes)
                val data = SerializedData(bytes)
                try {
                    TLRPC.Message.TLdeserialize(data, data.readInt32(false), false)?.let { list.add(it) }
                } catch (e: Throwable) {
                    FileLog.e("ChatExport: cannot read a spooled message: ${e.message}")
                } finally {
                    data.cleanup()
                }
            }
        }
        return list
    }

    fun delete() {
        closeChunk()
        dir.deleteRecursively()
    }

    companion object {
        const val CHUNK_SIZE = 5_000
        private const val MAX_RECORD = 16 * 1024 * 1024

        fun root(): File = File(ApplicationLoader.getFilesDirFixed(), "chat_export_spool")

        // spools left by an export the system killed; only call while no export runs
        fun deleteStale() {
            try {
                root().deleteRecursively()
            } catch (_: Exception) {
            }
        }
    }
}
