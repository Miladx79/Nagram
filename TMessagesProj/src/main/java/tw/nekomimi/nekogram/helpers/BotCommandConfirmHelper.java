package tw.nekomimi.nekogram.helpers;

import android.app.Activity;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

import xyz.nextalone.nagram.NaConfig;

/**
 * Ask before a tapped bot command is sent (entinyGram BotCommandConfirm.kt, 60f7fb60).
 * Covers taps on /commands inside messages and the bot command menu.
 * Setting: Chat > Confirm settings > "Confirm before sending bot commands" (NaConfig.confirmBotCommands, default off).
 */
public final class BotCommandConfirmHelper {

    private static boolean confirmed;

    private BotCommandConfirmHelper() {
    }

    /**
     * @return true when the confirmation dialog was shown; {@code proceed} then runs after "Send".
     */
    public static boolean intercept(BaseFragment fragment, String command, Runnable proceed) {
        if (confirmed || !NaConfig.INSTANCE.getConfirmBotCommands().Bool() || fragment == null) {
            return false;
        }
        Activity context = fragment.getParentActivity();
        if (context == null) {
            return false;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.ConfirmBotCommandTitle));
        builder.setMessage(command);
        builder.setPositiveButton(LocaleController.getString(R.string.Send), (d, w) -> {
            confirmed = true;
            try {
                proceed.run();
            } finally {
                confirmed = false;
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
        return true;
    }
}
