package xyz.nextalone.nagram.helper

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.radolyn.ayugram.AyuGhostConfig
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.LaunchActivity
import xyz.nextalone.nagram.NaConfig

/**
 * Long-press shortcut on the app icon that switches ghost mode on or off
 *.
 */
object GhostShortcutHelper {
    private const val SHORTCUT_ID = "na_toggle_ghost_mode"
    const val ACTION_TOGGLE_GHOST_MODE = "xyz.nextalone.nagram.action.TOGGLE_GHOST_MODE"

    @JvmStatic
    fun sync(context: Context?) {
        if (context == null) return
        try {
            if (NaConfig.ghostLauncherShortcut.Bool()) {
                val intent = Intent(context, LaunchActivity::class.java).setAction(ACTION_TOGGLE_GHOST_MODE)
                val shortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_ID)
                    .setShortLabel(getString(R.string.GhostMode))
                    .setLongLabel(getString(R.string.GhostMode))
                    .setIcon(IconCompat.createWithResource(context, R.drawable.na_shortcut_ghost))
                    // rank 2 sank below the "1 + a" ranks MediaDataController.buildShortcuts() gives recent
                    // chats, so the toggle showed up after them instead of right under "New conversation" (rank 0)
                    .setRank(0)
                    .setIntent(intent)
                    .build()
                ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            } else {
                ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(SHORTCUT_ID))
            }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    @JvmStatic
    fun handleAction(activity: LaunchActivity, intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        if (action != ACTION_TOGGLE_GHOST_MODE) return false
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return true
        val account = UserConfig.selectedAccount
        AyuGhostConfig.toggleGhostMode(account)
        val on = AyuGhostConfig.isGhostModeActive(account)
        GhostExtrasHelper.notifyGhostChanged()
        Toast.makeText(activity, getString(if (on) R.string.GhostModeEnabled else R.string.GhostModeDisabled), Toast.LENGTH_SHORT).show()
        return true
    }
}
