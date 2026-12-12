package xyz.nextalone.nagram.helper.export

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory
import java.io.File

internal object ExportResultUi {
    // "View" opens the main file, "Show folder" jumps to it in the file manager
    internal fun showSaved(fragment: BaseFragment, result: ExportResult) {
        val context = fragment.parentActivity ?: return
        AlertDialog.Builder(context)
            .setTitle(LocaleController.getString(R.string.ChatExport))
            .setMessage(savedMessage(result))
            .setPositiveButton(LocaleController.getString(R.string.ChatExportView)) { _, _ ->
                view(fragment, result.mainFile, result.mime)
            }
            .setNeutralButton(LocaleController.getString(R.string.ChatExportShowFolder)) { _, _ ->
                openFolder(fragment, result.folder)
            }
            .setNegativeButton(LocaleController.getString(R.string.OK), null)
            .create()
            .show()
    }

    /**
     * "View": an HTML archive opens in the in-app viewer, which can follow its relative links to media,
     * other pages and the font (other apps get one content:// file and cannot); anything else, or when
     * the viewer cannot be presented, goes to the system chooser.
     */
    internal fun view(fragment: BaseFragment, file: File, mime: String) {
        if (mime != "text/html" || !fragment.presentFragment(ExportHtmlViewer(file))) {
            openWithChooser(fragment, file, mime)
        }
    }

    // the folder (HTML) or the file (JSON) as a path under Download/
    internal fun shownPath(result: ExportResult): String {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val shown = if (result.mainFile.parentFile == result.folder && result.mime == "text/html") result.folder else result.mainFile
        return downloads.name + "/" + shown.absolutePath.removePrefix(downloads.absolutePath).trimStart('/')
    }

    internal fun openFolder(fragment: BaseFragment, folder: File) {
        val activity = fragment.parentActivity ?: return
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath
        val relative = folder.absolutePath.removePrefix(storageRoot).trimStart('/')
        // the stock Files app understands a documents-provider uri for a directory on primary storage
        val docUri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$relative")
        val attempts = listOf(
            Intent(Intent.ACTION_VIEW).setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR),
            Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(folder), "resource/folder"),
        )
        for (intent in attempts) {
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                activity.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        AndroidUtilities.addToClipboard(folder.absolutePath)
        BulletinFactory.of(fragment).createCopyBulletin(folder.absolutePath).show()
    }

    internal fun openWithChooser(fragment: BaseFragment, file: File, mime: String) {
        val activity = fragment.parentActivity ?: return
        try {
            val uri = FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file)
            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(uri, mime)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(Intent.createChooser(intent, LocaleController.getString(R.string.ChatExportView)))
        } catch (e: Exception) {
            BulletinFactory.of(fragment).createErrorBulletin(
                LocaleController.getString(R.string.ChatExportFailed)
            ).show()
        }
    }

    private fun savedMessage(result: ExportResult): String {
        val sb = StringBuilder()
        if (result.partial) {
            sb.append(LocaleController.formatString(R.string.ChatExportPartialSaved, ExportFormat.num(result.messages.toLong())))
            sb.append("\n")
        }
        sb.append(LocaleController.formatString(R.string.ChatExportSaved, shownPath(result)))
        if (result.skipped > 0) {
            sb.append("\n").append(LocaleController.formatString(R.string.ChatExportSkipped, result.skipped))
        }
        if (!result.note.isNullOrEmpty()) {
            sb.append("\n").append(result.note)
        }
        return sb.toString()
    }
}
