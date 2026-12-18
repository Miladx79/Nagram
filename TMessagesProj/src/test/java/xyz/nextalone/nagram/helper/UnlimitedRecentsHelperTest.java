package xyz.nextalone.nagram.helper;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class UnlimitedRecentsHelperTest {

    private static List<Long> merge(List<Long> server, List<Long> local) {
        return UnlimitedRecentsHelper.mergeKeepLocal(server, local, x -> x);
    }

    @Test
    public void localExtrasAreKeptAfterServerList() {
        assertEquals(Arrays.asList(5L, 4L, 3L, 2L, 1L), merge(Arrays.asList(5L, 4L, 3L), Arrays.asList(5L, 4L, 3L, 2L, 1L)));
    }

    @Test
    public void newServerItemsComeFirstWithoutDuplicates() {
        assertEquals(Arrays.asList(9L, 5L, 4L, 3L, 2L), merge(Arrays.asList(9L, 5L, 4L), Arrays.asList(5L, 4L, 3L, 2L)));
    }

    @Test
    public void serverOrderWins() {
        assertEquals(Arrays.asList(3L, 1L, 2L), merge(Arrays.asList(3L, 1L), Arrays.asList(1L, 2L, 3L)));
    }

    @Test
    public void emptyAndNullListsAreSafe() {
        assertEquals(Arrays.asList(1L, 2L), merge(Collections.emptyList(), Arrays.asList(1L, 2L)));
        assertEquals(Arrays.asList(1L, 2L), merge(Arrays.asList(1L, 2L), Collections.emptyList()));
        assertEquals(Collections.emptyList(), merge(null, null));
    }

    @Test
    public void nullItemsAndDuplicatesAreDropped() {
        assertEquals(Arrays.asList(1L, 2L, 3L), merge(Arrays.asList(1L, null, 1L, 2L), Arrays.asList(null, 3L, 2L)));
    }

    @Test
    public void limitCutsHugeLists() {
        List<Long> server = new ArrayList<>();
        List<Long> local = new ArrayList<>();
        for (long i = 0; i < 200; i++) {
            server.add(i);
        }
        for (long i = 0; i < 50_000; i++) {
            local.add(i);
        }
        List<Long> merged = UnlimitedRecentsHelper.mergeKeepLocal(server, local, x -> x, UnlimitedRecentsHelper.LOCAL_LIMIT);
        assertEquals(UnlimitedRecentsHelper.LOCAL_LIMIT, merged.size());
        assertEquals(server, merged.subList(0, 200));
        assertEquals(Long.valueOf(UnlimitedRecentsHelper.LOCAL_LIMIT - 1), merged.get(merged.size() - 1));
        assertEquals(Collections.emptyList(), UnlimitedRecentsHelper.mergeKeepLocal(server, local, x -> x, 0));
    }
}
