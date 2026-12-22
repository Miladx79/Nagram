package org.telegram.messenger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class ForwardResultCollectorTest {

    private static final class Recorder implements ForwardResultCollector.Listener {
        final List<int[]> calls = new ArrayList<>();
        final List<String> reasons = new ArrayList<>();

        @Override
        public synchronized void onForwardResult(int saved, int failed, String reason) {
            calls.add(new int[]{saved, failed});
            reasons.add(reason);
        }
    }

    @Test
    public void nothingSentReportsOnRelease() {
        Recorder r = new Recorder();
        ForwardResultCollector c = new ForwardResultCollector(r);
        assertFalse(c.isReported());
        c.release();
        assertEquals(1, r.calls.size());
        assertEquals(0, r.calls.get(0)[0]);
        assertEquals(0, r.calls.get(0)[1]);
        assertNull(r.reasons.get(0));
    }

    @Test
    public void waitsForEveryRequestBeforeReporting() {
        Recorder r = new Recorder();
        ForwardResultCollector c = new ForwardResultCollector(r);
        c.expect();
        c.expect();
        c.release();
        assertEquals(0, r.calls.size());
        c.done(100, 0, null);
        assertEquals(0, r.calls.size());
        c.done(3, 0, null);
        assertEquals(1, r.calls.size());
        assertEquals(103, r.calls.get(0)[0]);
        assertEquals(0, r.calls.get(0)[1]);
        assertNull(r.reasons.get(0));
    }

    @Test
    public void answersBeforeReleaseStillWaitForCaller() {
        // a fast server answer must not report while the caller is still sending later chunks
        Recorder r = new Recorder();
        ForwardResultCollector c = new ForwardResultCollector(r);
        c.expect();
        c.done(5, 0, null);
        assertEquals(0, r.calls.size());
        c.expect();
        c.done(0, 2, "CHAT_FORWARDS_RESTRICTED");
        assertEquals(0, r.calls.size());
        c.release();
        assertEquals(1, r.calls.size());
        assertEquals(5, r.calls.get(0)[0]);
        assertEquals(2, r.calls.get(0)[1]);
        assertEquals("CHAT_FORWARDS_RESTRICTED", r.reasons.get(0));
    }

    @Test
    public void keepsFirstFailureReasonAndIgnoresReasonWithoutFailure() {
        Recorder r = new Recorder();
        ForwardResultCollector c = new ForwardResultCollector(r);
        c.expect();
        c.expect();
        c.expect();
        c.done(1, 0, "ignored");
        c.done(0, 1, "first");
        c.done(0, 1, "second");
        c.release();
        assertEquals("first", r.reasons.get(0));
        assertEquals(2, r.calls.get(0)[1]);
    }

    @Test
    public void copierClosesCallerPart() {
        // copy path: the caller hands its own part to the copier, which answers once
        Recorder r = new Recorder();
        ForwardResultCollector c = new ForwardResultCollector(r);
        c.done(4, 1, "they can't be copied");
        assertEquals(1, r.calls.size());
        assertEquals(4, r.calls.get(0)[0]);
        assertEquals(1, r.calls.get(0)[1]);
        assertEquals("they can't be copied", r.reasons.get(0));
    }

    @Test
    public void reportsOnlyOnce() {
        Recorder r = new Recorder();
        ForwardResultCollector c = new ForwardResultCollector(r);
        c.release();
        c.release();
        c.expect();
        c.done(1, 1, "late");
        assertEquals(1, r.calls.size());
        assertTrue(c.isReported());
    }

    @Test
    public void nullListenerIsSafe() {
        ForwardResultCollector c = new ForwardResultCollector(null);
        c.done(0, 1, "x");
        assertTrue(c.isReported());
    }

    @Test
    public void concurrentAnswersReportExactlyOnce() throws Exception {
        final int n = 200;
        Recorder r = new Recorder();
        ForwardResultCollector c = new ForwardResultCollector(r);
        for (int i = 0; i < n; i++) {
            c.expect();
        }
        CountDownLatch go = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(n);
        for (int i = 0; i < n; i++) {
            final boolean ok = i % 2 == 0;
            new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException ignore) {
                }
                c.done(ok ? 1 : 0, ok ? 0 : 1, ok ? null : "err");
                finished.countDown();
            }).start();
        }
        go.countDown();
        assertTrue(finished.await(10, TimeUnit.SECONDS));
        assertEquals(0, r.calls.size());
        c.release();
        assertEquals(1, r.calls.size());
        assertEquals(n / 2, r.calls.get(0)[0]);
        assertEquals(n / 2, r.calls.get(0)[1]);
        assertEquals("err", r.reasons.get(0));
    }
}
