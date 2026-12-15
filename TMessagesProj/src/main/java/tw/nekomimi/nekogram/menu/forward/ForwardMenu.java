package tw.nekomimi.nekogram.menu.forward;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.graphics.drawable.Drawable;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ItemOptions;

import java.util.Set;
import java.util.function.IntConsumer;

import xyz.nextalone.nagram.NaConfig;
import xyz.nextalone.nagram.helper.MessageMenuCompact;

/**
 * The Forward menu: one list of items for the message menu's Forward submenu and for the Forward buttons
 * (selected messages in a chat, the media viewer, shared media, search results), so every place shows the same
 * items with the same icons and texts.
 */
public final class ForwardMenu {

    private ForwardMenu() {
    }

    /** One row of the menu, added by the host to its own popup layout. */
    public interface ItemSink {
        void add(int id, int iconResId, Drawable iconDrawable, CharSequence text);
    }

    /** N-Settings > Chat > Message menu submenus. Off: the message menu has no submenus and Forward buttons forward at once (stock). */
    public static boolean isEnabled() {
        return NaConfig.INSTANCE.getMessageMenuSubmenus().Bool();
    }

    /**
     * Adds the menu's items in their order: Forward (only when withForward: from a Forward button), Forward without quote,
     * Forward without caption (when there is a caption), Add to Saved Messages (when canSave).
     * Items the user hid in the message menu settings (Message menu > Hide) are left out; Forward itself always stays.
     *
     * @return how many items were added
     */
    public static int fill(boolean withForward, boolean hasCaption, boolean canSave, ItemSink sink) {
        final Set<Integer> hidden = MessageMenuCompact.getHiddenSet();
        int count = 0;
        if (withForward) {
            sink.add(ForwardItem.ID_FORWARD, R.drawable.msg_forward, null, getString(R.string.Forward));
            count++;
        }
        if (!hidden.contains(ForwardItem.ID_FORWARD_NOQUOTE)) {
            sink.add(ForwardItem.ID_FORWARD_NOQUOTE, 0, new ForwardDrawable(ForwardItem.ID_FORWARD_NOQUOTE), getString(R.string.NoQuoteForward));
            count++;
        }
        if (hasCaption && !hidden.contains(ForwardItem.ID_FORWARD_NOCAPTION)) {
            sink.add(ForwardItem.ID_FORWARD_NOCAPTION, 0, new ForwardDrawable(ForwardItem.ID_FORWARD_NOCAPTION), getString(R.string.NoCaptionForward));
            count++;
        }
        if (canSave && !hidden.contains(ForwardItem.ID_SAVE_MESSAGE)) {
            sink.add(ForwardItem.ID_SAVE_MESSAGE, R.drawable.msg_saved, null, getString(R.string.AddToSavedMessages));
            count++;
        }
        return count;
    }

    /**
     * Shows the Forward menu as a popup from a Forward button.
     *
     * @param options made by the host for its button (ItemOptions.makeOptions(fragment or container, button))
     * @param onItemClick gets ForwardItem.ID_*
     */
    public static void show(ItemOptions options, boolean hasCaption, boolean canSave, IntConsumer onItemClick) {
        if (options == null) {
            return;
        }
        fill(true, hasCaption, canSave, (id, iconResId, iconDrawable, text) -> {
            options.add(iconResId, iconDrawable, text, Theme.key_actionBarDefaultSubmenuItemIcon, Theme.key_actionBarDefaultSubmenuItem, () -> onItemClick.accept(id));
            if (options.subItem != null) {
                // as wide as the rows of the message menu's Forward submenu (ActionBarMenuItem.addItem)
                options.subItem.setMinimumWidth(dp(196));
            }
        });
        options.show();
    }
}
