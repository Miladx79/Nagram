package xyz.nextalone.nagram.helper.diff

import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLRPC

/**
 * Inline edit diff for the edit history screen. Based on AdminLogHelper.buildDiff /
 * appendRemapped (AdminLogHelper, MIT): old and new text merged into one string,
 * removed parts marked with TL_messageEntityDiffDelete (red strikethrough), added parts with
 * [GreenDiffInsert] (green), the text's own entities remapped onto the merged string.
 */
object EditDiffHelper {
    /** Myers keeps one row per edit step, so very long texts are not diffed (memory). */
    private const val MAX_TOTAL_LENGTH = 6000

    /** TL_messageEntityDiffInsert drawn green instead of the accent color (TextStyleSpan.FLAG_STYLE_DIFF_GREEN). */
    class GreenDiffInsert : TLRPC.TL_messageEntityDiffInsert()

    @JvmStatic
    fun canDiff(oldText: String?, newText: String?): Boolean {
        if (oldText.isNullOrEmpty() || newText.isNullOrEmpty() || oldText == newText) return false
        return oldText.length + newText.length <= MAX_TOTAL_LENGTH
    }

    /** Returns null when there is nothing useful to show (no change, too long, failure). */
    @JvmStatic
    fun buildDiff(
        oldText: String?,
        newText: String?,
        oldEntities: List<TLRPC.MessageEntity>?,
        newEntities: List<TLRPC.MessageEntity>?,
    ): Pair<String, ArrayList<TLRPC.MessageEntity>>? {
        if (!canDiff(oldText, newText)) return null
        oldText!!; newText!!
        return try {
            val ops = WordDiff.compute(oldText, newText)
            if (ops.none { it.kind != DiffKind.EQUAL }) return null
            val sb = StringBuilder(oldText.length + newText.length)
            val entities = ArrayList<TLRPC.MessageEntity>()
            for (op in ops) {
                val combinedStart = sb.length
                when (op.kind) {
                    DiffKind.EQUAL -> {
                        sb.append(oldText, op.oldStart, op.oldStart + op.length)
                        appendRemapped(entities, newEntities, op.newStart, op.length, combinedStart)
                    }

                    DiffKind.DELETE -> {
                        sb.append(oldText, op.oldStart, op.oldStart + op.length)
                        entities.add(TLRPC.TL_messageEntityDiffDelete().apply {
                            offset = combinedStart
                            length = op.length
                        })
                        appendRemapped(entities, oldEntities, op.oldStart, op.length, combinedStart)
                    }

                    DiffKind.INSERT -> {
                        sb.append(newText, op.newStart, op.newStart + op.length)
                        entities.add(GreenDiffInsert().apply {
                            offset = combinedStart
                            length = op.length
                        })
                        appendRemapped(entities, newEntities, op.newStart, op.length, combinedStart)
                    }
                }
            }
            sb.toString() to entities
        } catch (e: Throwable) {
            org.telegram.messenger.FileLog.e(e)
            null
        }
    }

    private fun appendRemapped(
        out: MutableList<TLRPC.MessageEntity>,
        sourceEnts: List<TLRPC.MessageEntity>?,
        sourceStart: Int,
        length: Int,
        combinedStart: Int,
    ) {
        if (sourceEnts.isNullOrEmpty()) return
        val sourceEnd = sourceStart + length
        for (e in sourceEnts) {
            // block-level entities (quotes, code blocks) and custom emoji spanning a cut would draw broken, skip them
            if (e is TLRPC.TL_messageEntityBlockquote || e is TLRPC.TL_messageEntityPre || e is TLRPC.TL_messageEntityCustomEmoji) {
                if (e.offset < sourceStart || e.offset + e.length > sourceEnd) continue
            }
            val eStart = maxOf(e.offset, sourceStart)
            val eEnd = minOf(e.offset + e.length, sourceEnd)
            if (eEnd <= eStart) continue
            val cloned = cloneEntity(e) ?: continue
            cloned.offset = combinedStart + (eStart - sourceStart)
            cloned.length = eEnd - eStart
            out.add(cloned)
        }
    }

    private fun cloneEntity(e: TLRPC.MessageEntity): TLRPC.MessageEntity? = try {
        val size = SerializedData(true)
        e.serializeToStream(size)
        val data = SerializedData(size.length())
        e.serializeToStream(data)
        val input = SerializedData(data.toByteArray())
        val c = TLRPC.MessageEntity.TLdeserialize(input, input.readInt32(false), false)
        size.cleanup(); data.cleanup(); input.cleanup()
        c
    } catch (t: Throwable) {
        null
    }
}
