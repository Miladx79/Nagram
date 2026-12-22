package org.telegram.messenger;

/**
 * Nagram XF: collects the real outcome of one save / forward that may be split into several server requests
 * or handed to the background copier, and reports it once, after the last part answered.
 * <p>
 * It starts with one open part held by the caller: every extra request calls {@link #expect()} before it goes out,
 * every part calls {@link #done(int, int, String)} once when it is answered, and the caller closes its own part with
 * {@link #release()} (or hands it to the copier, which closes it with {@code done}).
 * Pure Java on purpose (unit-tested on the JVM); the listener is called on whatever thread answered last.
 */
public final class ForwardResultCollector {

    public interface Listener {
        /**
         * @param saved  messages the server confirmed (or the copier handed to the sender)
         * @param failed messages that were rejected or skipped
         * @param reason why the first failure happened, null when nothing failed
         */
        void onForwardResult(int saved, int failed, String reason);
    }

    private final Listener listener;
    private int pending = 1;
    private int saved;
    private int failed;
    private String reason;
    private boolean reported;

    public ForwardResultCollector(Listener listener) {
        this.listener = listener;
    }

    /** One more request is about to go out; it must call {@link #done(int, int, String)} once. */
    public synchronized void expect() {
        if (!reported) {
            pending++;
        }
    }

    /** One part was answered: {@code ok} messages reached the chat, {@code bad} did not, because of {@code why}. */
    public void done(int ok, int bad, String why) {
        int s, f;
        String r;
        synchronized (this) {
            if (reported) {
                return;
            }
            saved += Math.max(0, ok);
            failed += Math.max(0, bad);
            if (bad > 0 && reason == null && why != null && why.length() > 0) {
                reason = why;
            }
            if (--pending > 0) {
                return;
            }
            reported = true;
            s = saved;
            f = failed;
            r = f > 0 ? reason : null;
        }
        if (listener != null) {
            listener.onForwardResult(s, f, r);
        }
    }

    /** The caller has sent every request; closes the part it held from the start. */
    public void release() {
        done(0, 0, null);
    }

    public synchronized boolean isReported() {
        return reported;
    }
}
