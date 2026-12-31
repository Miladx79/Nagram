package xyz.nextalone.nagram.messageexport.appearance;

import org.telegram.ui.ActionBar.Theme;

/**
 * Where the export's service fills (date pills, action messages, the watermark) take their place on its wallpaper.
 * The wallpaper of an export repeats every period, each odd copy mirrored; the service source holds one copy and its
 * mirror, so a place is the top within two periods and the height is two periods.
 */
public final class MessageExportService {

    private MessageExportService() {
    }

    /** Builds the service source for this width before the fills of a drawing. */
    public static void prepare(Theme.ResourcesProvider provider, int width) {
        if (provider instanceof MessageExportThemeProvider themeProvider) {
            themeProvider.prepareService(width);
        }
    }

    /** The top of a fill on the service source; top as it is for other providers. */
    public static float top(Theme.ResourcesProvider provider, float top) {
        return provider instanceof MessageExportThemeProvider themeProvider ? themeProvider.serviceTop(top) : top;
    }

    /** The height the service source covers; fallback for other providers or when the period is not known yet. */
    public static int height(Theme.ResourcesProvider provider, int fallback) {
        return provider instanceof MessageExportThemeProvider themeProvider ? themeProvider.serviceHeight(fallback) : fallback;
    }
}
