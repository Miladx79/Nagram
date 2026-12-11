package tw.nekomimi.nekogram.helpers;

import android.app.Activity;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.Locale;

import xyz.nextalone.nagram.NaConfig;

/** Decides when a document opens in the in-app PDF viewer, and opens it in another app on request. */
public class PdfViewerHelper {

    public static final String PDF_MIME = "application/pdf";

    public static boolean isPdf(MessageObject messageObject) {
        if (messageObject == null) {
            return false;
        }
        TLRPC.Document document = messageObject.getDocument();
        if (document == null) {
            return false;
        }
        if (document.mime_type != null && PDF_MIME.equals(document.mime_type.toLowerCase(Locale.ROOT))) {
            return true;
        }
        String name = messageObject.getDocumentName();
        return !TextUtils.isEmpty(name) && name.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    /** True when the setting is on and the downloaded file is a PDF the viewer can take. */
    public static boolean shouldOpenInApp(MessageObject messageObject, File file) {
        return NaConfig.INSTANCE.getInAppPdfViewer().Bool()
                && file != null && file.isFile() && file.length() > 0
                && isPdf(messageObject);
    }

    /** The previous behaviour: hand the file to another app. */
    public static void openExternally(MessageObject messageObject, File file, Activity activity) {
        if (activity == null) {
            return;
        }
        boolean opened = false;
        if (messageObject != null) {
            opened = AndroidUtilities.openForView(messageObject, activity, null, false);
        }
        if (!opened && file != null) {
            String name = messageObject != null ? messageObject.getDocumentName() : file.getName();
            AndroidUtilities.openForView(file, name, PDF_MIME, activity, null, false);
        }
    }
}
