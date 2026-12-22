package com.radolyn.ayugram.messages;

/**
 * "Download deleted media immediately" (ported from the eager part of Nagram X Turbo 0b4bfdac):
 * decides whether the media of a just-deleted message may be fetched right away.
 * Pure logic, no Android dependencies, so it is covered by JVM tests.
 */
public final class AyuEagerMediaPolicy {

    /** Never more than this many eager downloads at once, the rest wait in line. */
    public static final int MAX_ACTIVE = 3;
    /** A mass deletion (channel purge, history cleared) queues at most this many; the rest keep metadata only. */
    public static final int MAX_QUEUED = 100;

    private AyuEagerMediaPolicy() {
    }

    /**
     * @param unmeteredWifi  Telegram's auto-download network type is Wi-Fi (metered Wi-Fi counts as mobile)
     * @param wifiLimit      Save Media size limit on Wi-Fi in bytes, {@code <= 0} or {@code >= noLimit} = no limit
     * @param mobileLimit    Save Media size limit on mobile data in bytes, same convention
     * @return the limit in bytes for the current network, 0 = no limit
     */
    public static long sizeLimit(boolean unmeteredWifi, long wifiLimit, long mobileLimit, long noLimit) {
        long limit = unmeteredWifi ? wifiLimit : mobileLimit;
        if (limit <= 0 || limit >= noLimit) {
            return 0L;
        }
        return limit;
    }

    /**
     * @param roaming         the device is roaming: never spend roaming data on this
     * @param autoDownloadOff Telegram's auto-download is switched off (or empty) for the current network,
     *                        i.e. the user chose to save data there
     * @param size            file size in bytes, 0 when unknown (small photo sizes)
     * @param limit           result of {@link #sizeLimit}, 0 = no limit
     */
    public static boolean allowed(boolean roaming, boolean autoDownloadOff, long size, long limit) {
        if (roaming || autoDownloadOff) {
            return false;
        }
        if (size < 0) {
            return false;
        }
        return limit <= 0 || size <= limit;
    }

    /** fileLoaded/fileLoadFailed report the attach name, sometimes with a folder in front. */
    public static boolean keyMatches(String pendingKey, String loadedKey) {
        if (pendingKey == null || loadedKey == null || pendingKey.isEmpty() || loadedKey.isEmpty()) {
            return false;
        }
        return pendingKey.equals(loadedKey) || loadedKey.endsWith("/" + pendingKey);
    }
}
