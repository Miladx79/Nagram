package xyz.nextalone.nagram.helper.export

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.content.FileProvider
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import java.io.File
import java.util.Locale

// Shows an exported chat inside the app. A WebView on the file itself can follow the relative links
// to the media folder and to the other pages, which other apps opening a single content:// uri cannot.
internal class ExportHtmlViewer(private val page: File) : BaseFragment() {
    private var webView: WebView? = null
    private val root: File = page.parentFile ?: page

    @SuppressLint("SetJavaScriptEnabled")
    override fun createView(context: Context): View {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(root.name)
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                when (id) {
                    -1 -> finishFragment()
                    MENU_OPEN_WITH -> openWith(currentFile() ?: page)
                }
            }
        })
        actionBar.createMenu().addItem(0, R.drawable.ic_ab_other)
            .addSubItem(MENU_OPEN_WITH, R.drawable.msg_openin, LocaleController.getString(R.string.ChatExportViewerOpenWith))

        val frame = FrameLayout(context)
        val web = WebView(context)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // file:// pages of this export, their media and the other pages next to them
        web.settings.allowFileAccess = true
        web.settings.allowContentAccess = false
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.builtInZoomControls = true
        web.settings.displayZoomControls = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                handle(request.url)
        }
        frame.addView(web, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        webView = web
        fragmentView = frame
        // the page follows the app theme until the reader picks one inside the page
        web.loadUrl(Uri.fromFile(page).toString() + "?theme=" + (if (Theme.isCurrentThemeDark()) "d" else "l"))
        return frame
    }

    // true = handled here; pages of this export load in place, everything else leaves the viewer
    private fun handle(uri: Uri): Boolean {
        val activity = parentActivity ?: return true
        if (uri.scheme == "file") {
            val path = uri.path ?: return true
            val file = File(path)
            if (!isInside(file)) return true
            if (file.name.endsWith(".html", ignoreCase = true)) return false
            openWith(file)
            return true
        }
        try {
            Browser.openUrl(activity, uri)
        } catch (e: Exception) {
            FileLog.e(e)
        }
        return true
    }

    private fun isInside(file: File): Boolean = try {
        file.canonicalPath.startsWith(root.canonicalPath + File.separator)
    } catch (e: Exception) {
        false
    }

    private fun currentFile(): File? {
        val url = webView?.url ?: return null
        val path = Uri.parse(url).path ?: return null
        return File(path).takeIf { isInside(it) && it.exists() }
    }

    private fun openWith(file: File) {
        val activity = parentActivity ?: return
        try {
            val uri = FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file)
            val ext = file.extension.lowercase(Locale.US)
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(Intent.createChooser(intent, LocaleController.getString(R.string.ChatExportViewerOpenWith)))
        } catch (e: Exception) {
            FileLog.e(e)
            BulletinFactory.of(this).createErrorBulletin(LocaleController.getString(R.string.ChatExportFailed)).show()
        }
    }

    override fun onBackPressed(invoked: Boolean): Boolean {
        val web = webView
        if (web != null && web.canGoBack()) {
            if (invoked) web.goBack()
            return false
        }
        return super.onBackPressed(invoked)
    }

    // horizontal swipes belong to the page (photo viewer, filter chips, code blocks)
    override fun isSwipeBackEnabled(event: MotionEvent?): Boolean = false

    override fun onResume() {
        super.onResume()
        webView?.onResume()
    }

    override fun onPause() {
        super.onPause()
        webView?.onPause()
    }

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        webView?.let { web ->
            try {
                (web.parent as? FrameLayout)?.removeView(web)
                web.stopLoading()
                web.loadUrl("about:blank")
                web.destroy()
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
        webView = null
    }

    companion object {
        private const val MENU_OPEN_WITH = 1
    }
}
