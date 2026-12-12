package xyz.nextalone.nagram.helper.export

import android.os.Environment
import tw.nekomimi.nekogram.NekoConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object ExportFiles {
    // Downloads/<save folder>/Chat Export: written with plain File paths like the rest of the app's saving,
    // which on Android 11+ is allowed for files an app creates in Download
    internal fun exportRoot(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "${NekoConfig.customSavePath.String()}/Chat Export")

    // sortable and readable on every file system: 2026-12-12_14-05
    internal fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())

    // <chat>_<date> next to earlier exports; an export of the same chat in the same minute gets (2)
    internal fun newExportFolder(title: String): File = uniqueFile(exportRoot(), "${safeTitle(title)}_${stamp()}")

    // Keeps letters and digits of any script (Persian included), their combining marks and the
    // zero-width non-joiner Persian words need; drops emoji, bidi controls and characters that
    // FAT/exFAT cards or Windows refuse. Short enough to stay far from the 255 byte name limit.
    internal fun safeTitle(title: String): String {
        val sb = StringBuilder()
        var space = false
        var i = 0
        while (i < title.length) {
            val cp = title.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            val keep = Character.isLetterOrDigit(cp) || cp == '_'.code || cp == '-'.code || cp == 0x200C ||
                type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt()
            if (keep) {
                if (space && sb.isNotEmpty()) sb.append(' ')
                space = false
                sb.appendCodePoint(cp)
            } else if (Character.isWhitespace(cp) || cp == '.'.code || cp == ','.code) {
                space = true
            }
        }
        var out = sb.toString()
        if (out.length > 60) {
            var cut = 60
            if (Character.isHighSurrogate(out[cut - 1])) cut--
            out = out.substring(0, cut)
        }
        out = out.trim(' ', '\u200C', '-', '_')
        return out.ifEmpty { "chat" }
    }

    // name -> name(2) -> name(3)... keeping the extension, works for folders too
    internal fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while (candidate.exists()) {
            candidate = File(dir, "$base($n)$ext")
            n++
        }
        return candidate
    }
}
