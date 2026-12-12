/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.utils;

import android.util.LongSparseArray;

import java.util.ArrayList;



public class AyuState {
    private static final AyuStateVariable allowReadPacket = new AyuStateVariable();
    private static final AyuStateVariable hideSelection = new AyuStateVariable();
    private static final AyuStateVariable automaticallyScheduled = new AyuStateVariable();
    private static final LongSparseArray<ArrayList<Integer>> deletePermitted = new LongSparseArray<>();

    public static void setAllowReadPacket(boolean val, int resetAfter) {
        allowReadPacket.val = val;
        allowReadPacket.resetAfter = resetAfter;
    }

    // Nagram: "Burn" / "Mark as viewed" must reach the server even in ghost mode. The one-shot
    // counter above is shared by every read request on the stage queue (readHistory, message views...),
    // so another request could take it first; the request built for the action is let through by identity.
    private static volatile boolean forceNextRead;
    private static final java.util.Set<Object> forcedReads = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()));

    public static void forceNextRead() {
        forceNextRead = true;
    }

    public static void cancelForceNextRead() {
        forceNextRead = false;
    }

    /** Called where the read request is built (same thread as the action). */
    public static void tagForcedRead(Object request) {
        if (forceNextRead && request != null) {
            forceNextRead = false;
            forcedReads.add(request);
        }
    }

    public static boolean isForcedRead(Object request) {
        return request != null && forcedReads.remove(request);
    }

    /** Let exactly this read request through ghost mode (entinyGram GhostHelper.allowedRequests). */
    public static void allowRead(Object request) {
        if (request != null) {
            forcedReads.add(request);
        }
    }

    /** The one-shot "allow the next read" counter alone, without the account's global read setting. */
    public static boolean consumeAllowReadPacket() {
        return allowReadPacket.process();
    }

    public static boolean getAllowReadPacket() {
        return com.radolyn.ayugram.AyuGhostConfig.cur().sendReadMessagePackets || allowReadPacket.process();
    }

    public static void setAutomaticallyScheduled(boolean val, int resetAfter) {
        automaticallyScheduled.val = val;
        automaticallyScheduled.resetAfter = resetAfter;
    }

    /** Ghost mode toggled: drop one-shot state such as a pending "automatically scheduled" send. */
    public static void resetGhostMode() {
        setAutomaticallyScheduled(false, -1);
    }

    public static boolean getAutomaticallyScheduled() {
        return automaticallyScheduled.process();
    }

    public static void setHideSelection(boolean val, int resetAfter) {
        hideSelection.val = val;
        hideSelection.resetAfter = resetAfter;
    }

    public static boolean getHideSelection() {
        return hideSelection.process();
    }

    public static void permitDeleteMessage(long dialogId, int messageId) {
        var list = deletePermitted.get(dialogId);
        if (list == null) {
            list = new ArrayList<>();
            deletePermitted.put(dialogId, list);
        }

        list.add(messageId);
    }

    public static boolean isDeletePermitted(long dialogId, int messageId) {
        var list = deletePermitted.get(dialogId);
        if (list == null) {
            return false;
        }

        return list.contains(messageId);
    }

    public static void messageDeleted(long dialogId, int messageId) {
        var list = deletePermitted.get(dialogId);
        if (list == null) {
            return;
        }

        list.remove((Object) messageId);
    }
}
