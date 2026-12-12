package com.radolyn.ayugram.utils;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import tw.nekomimi.nekogram.NekoConfig;

public class AyuGhostPreferences {
    public static final String ghostReadExclusionPrefix = "ghostModeReadExclusion_";
    public static final String ghostTypingExclusionPrefix = "ghostModeTypingExclusion_";
    // per-chat "Always hide" (entinyGram ghost mode chat overrides): works even with ghost mode off.
    // The old exclusion keys above stay the "Never hide" state, so existing exclusions keep working.
    public static final String ghostReadForcePrefix = "ghostModeReadForce_";
    public static final String ghostTypingForcePrefix = "ghostModeTypingForce_";
    // same prefix as GhostExtrasHelper.LIVE_OVERRIDE_PREFIX (per-chat Live override)
    public static final String ghostLiveOverridePrefix = "ghostModeLiveOverride_";

    public static final int OVERRIDE_DEFAULT = 0;
    public static final int OVERRIDE_ALWAYS = 1;
    public static final int OVERRIDE_NEVER = 2;

    private static final ConcurrentHashMap<Long, Boolean> ghostModeReadExclusions = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, Boolean> ghostModeTypingExclusions = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, Boolean> ghostModeReadForced = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, Boolean> ghostModeTypingForced = new ConcurrentHashMap<>();

    public static void setGhostModeReadExclusion(long chatId, boolean value) {
        long key = Math.abs(chatId);
        ghostModeReadExclusions.put(key, value);
        NekoConfig.getPreferences().edit().putBoolean(ghostReadExclusionPrefix + key, value).apply();
    }

    public static boolean getGhostModeReadExclusion(long chatId) {
        long key = Math.abs(chatId);
        return ghostModeReadExclusions.computeIfAbsent(key, k ->
                NekoConfig.getPreferences().getBoolean(ghostReadExclusionPrefix + k, false)
        );
    }

    public static void setGhostModeTypingExclusion(long chatId, boolean value) {
        long key = Math.abs(chatId);
        ghostModeTypingExclusions.put(key, value);
        NekoConfig.getPreferences().edit().putBoolean(ghostTypingExclusionPrefix + key, value).apply();
    }

    public static boolean getGhostModeTypingExclusion(long chatId) {
        long key = Math.abs(chatId);
        return ghostModeTypingExclusions.computeIfAbsent(key, k ->
                NekoConfig.getPreferences().getBoolean(ghostTypingExclusionPrefix + k, false)
        );
    }

    private static boolean getForced(ConcurrentHashMap<Long, Boolean> cache, String prefix, long chatId) {
        long key = Math.abs(chatId);
        return cache.computeIfAbsent(key, k -> NekoConfig.getPreferences().getBoolean(prefix + k, false));
    }

    /** Read receipts override for a chat: Default / Always hide / Never hide (the old "exclude from don't read"). */
    public static int getReadOverride(long chatId) {
        if (chatId == 0) return OVERRIDE_DEFAULT;
        if (getGhostModeReadExclusion(chatId)) return OVERRIDE_NEVER;
        if (getForced(ghostModeReadForced, ghostReadForcePrefix, chatId)) return OVERRIDE_ALWAYS;
        return OVERRIDE_DEFAULT;
    }

    /** Typing override for a chat: Default / Always hide / Never hide (the old "exclude from don't type"). */
    public static int getTypingOverride(long chatId) {
        if (chatId == 0) return OVERRIDE_DEFAULT;
        if (getGhostModeTypingExclusion(chatId)) return OVERRIDE_NEVER;
        if (getForced(ghostModeTypingForced, ghostTypingForcePrefix, chatId)) return OVERRIDE_ALWAYS;
        return OVERRIDE_DEFAULT;
    }

    public static void setReadOverride(long chatId, int state) {
        if (chatId == 0) return;
        long key = Math.abs(chatId);
        boolean never = state == OVERRIDE_NEVER;
        boolean always = state == OVERRIDE_ALWAYS;
        ghostModeReadExclusions.put(key, never);
        ghostModeReadForced.put(key, always);
        SharedPreferences.Editor editor = NekoConfig.getPreferences().edit();
        if (never) editor.putBoolean(ghostReadExclusionPrefix + key, true);
        else editor.remove(ghostReadExclusionPrefix + key);
        if (always) editor.putBoolean(ghostReadForcePrefix + key, true);
        else editor.remove(ghostReadForcePrefix + key);
        editor.apply();
    }

    public static void setTypingOverride(long chatId, int state) {
        if (chatId == 0) return;
        long key = Math.abs(chatId);
        boolean never = state == OVERRIDE_NEVER;
        boolean always = state == OVERRIDE_ALWAYS;
        ghostModeTypingExclusions.put(key, never);
        ghostModeTypingForced.put(key, always);
        SharedPreferences.Editor editor = NekoConfig.getPreferences().edit();
        if (never) editor.putBoolean(ghostTypingExclusionPrefix + key, true);
        else editor.remove(ghostTypingExclusionPrefix + key);
        if (always) editor.putBoolean(ghostTypingForcePrefix + key, true);
        else editor.remove(ghostTypingForcePrefix + key);
        editor.apply();
    }

    /** True when any read or typing override says "Always hide" (keeps the overrides reachable with ghost mode off). */
    public static boolean hasAnyOverride(long chatId) {
        return getReadOverride(chatId) != OVERRIDE_DEFAULT || getTypingOverride(chatId) != OVERRIDE_DEFAULT
                || NekoConfig.getPreferences().getInt(ghostLiveOverridePrefix + Math.abs(chatId), OVERRIDE_DEFAULT) != OVERRIDE_DEFAULT;
    }

    /**
     * Every chat key (absolute chat / user / secret chat id, as stored) that has a read, typing or live override,
     * sorted. Never pruned: dropping a chat that is just not loaded yet would silently change its behaviour.
     */
    public static ArrayList<Long> getOverriddenKeys() {
        TreeSet<Long> keys = new TreeSet<>();
        Map<String, ?> all = NekoConfig.getPreferences().getAll();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            String k = e.getKey();
            Object v = e.getValue();
            String id = null;
            if (k.startsWith(ghostReadExclusionPrefix) || k.startsWith(ghostTypingExclusionPrefix)
                    || k.startsWith(ghostReadForcePrefix) || k.startsWith(ghostTypingForcePrefix)) {
                if (Boolean.TRUE.equals(v)) id = k.substring(k.indexOf('_') + 1);
            } else if (k.startsWith(ghostLiveOverridePrefix)) {
                if (v instanceof Integer && (Integer) v != OVERRIDE_DEFAULT) id = k.substring(k.indexOf('_') + 1);
            }
            if (id == null) continue;
            try {
                long key = Long.parseLong(id);
                if (key != 0) keys.add(key);
            } catch (NumberFormatException ignore) {
            }
        }
        ArrayList<Long> list = new ArrayList<>(keys);
        Collections.sort(list);
        return list;
    }

    /** Read and typing back to Default (the Live override is reset by its own owner). */
    public static void clearReadTypingOverrides(long chatId) {
        setReadOverride(chatId, OVERRIDE_DEFAULT);
        setTypingOverride(chatId, OVERRIDE_DEFAULT);
    }
}
