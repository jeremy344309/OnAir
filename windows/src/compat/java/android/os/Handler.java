package android.os;

import java.util.*;
import java.util.concurrent.*;

/** Work for the screen's own thread. */
public class Handler {
    private static final ScheduledExecutorService CLOCK = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "later"); t.setDaemon(true); return t; });
    private final Map<Runnable, ScheduledFuture<?>> waiting = new ConcurrentHashMap<>();
    public Handler(Looper l) {}
    public boolean post(Runnable r) { javax.swing.SwingUtilities.invokeLater(r); return true; }
    public boolean postDelayed(Runnable r, long ms) { waiting.put(r, CLOCK.schedule(() -> { waiting.remove(r); javax.swing.SwingUtilities.invokeLater(r); }, ms, TimeUnit.MILLISECONDS)); return true; }
    public void removeCallbacks(Runnable r) { ScheduledFuture<?> f = waiting.remove(r); if (f != null) f.cancel(false); }
}
