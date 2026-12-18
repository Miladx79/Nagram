package xyz.nextalone.nagram.helper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * "Unlimited recent stickers / saved GIFs": the server only keeps its own limit
 * (stickers_recent_limit / saved_gifs_limit), so when the server list is synced we
 * keep the local items it dropped after it instead of throwing them away.
 * Pure logic, no Android or TL dependencies, so it is covered by a JVM test.
 */
public final class UnlimitedRecentsHelper {

    /** Safety ceiling for the local list, so it can never grow without bound. */
    public static final int LOCAL_LIMIT = 1000;

    public interface IdGetter<T> {
        long getId(T item);
    }

    private UnlimitedRecentsHelper() {
    }

    public static <T> ArrayList<T> mergeKeepLocal(List<T> server, List<T> local, IdGetter<T> ids) {
        return mergeKeepLocal(server, local, ids, Integer.MAX_VALUE);
    }

    /**
     * Server items first, in server order; then local items the server no longer has,
     * in local order. Null items and duplicate ids are dropped; result is cut at limit.
     */
    public static <T> ArrayList<T> mergeKeepLocal(List<T> server, List<T> local, IdGetter<T> ids, int limit) {
        ArrayList<T> result = new ArrayList<>();
        if (limit <= 0) {
            return result;
        }
        HashSet<Long> seen = new HashSet<>();
        addAll(result, seen, server, ids, limit);
        addAll(result, seen, local, ids, limit);
        return result;
    }

    private static <T> void addAll(ArrayList<T> out, HashSet<Long> seen, List<T> in, IdGetter<T> ids, int limit) {
        if (in == null) {
            return;
        }
        for (int i = 0, n = in.size(); i < n && out.size() < limit; i++) {
            T item = in.get(i);
            if (item != null && seen.add(ids.getId(item))) {
                out.add(item);
            }
        }
    }
}
