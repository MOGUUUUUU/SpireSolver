package sts1solver.ui;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;

import sts1solver.util.Log;

/**
 * B59: what the frames look like while a search is running.
 *
 * <p>The 2026-10-31 elite fight froze the screen for 15.2s and the player reported "everything sped
 * up and stuttered after the solve". One slow-frame line per second cannot tell a search slice,
 * "a garbage collection" and "the driver stopped presenting" apart, so this keeps a per-frame
 * histogram and the GC counters over the search window and 5s after it.
 *
 * <p>Deliberately cheap: one {@link System#nanoTime()} pair and one int bump per frame; the report
 * is built once per second.
 */
public final class FrameStats {

    /** Frame-time histogram in whole milliseconds; the last bucket is "511ms or worse". */
    private static final int MAX_BUCKET = 511;
    private static final int[] HIST = new int[MAX_BUCKET + 1];

    /**
     * The sandbox borrows game statics, so search and drawing share the render thread.
     * Start with at most 60% of one frame, downshift on late frames, and ramp back up
     * slowly. Native search needs at least 4 ms per advance. Individual actions and
     * replay can still overrun a target because they must restore the world before yielding.
     */
    static final class SliceBudget {
        private static final int MIN_MS = 4;
        private static final int MAX_MS = 9;
        private final long lateNs;
        private final int ceiling;
        private int next;
        private int smooth;

        SliceBudget(int maxFps) {
            int fps = maxFps <= 0 ? 60 : Math.max(30, Math.min(maxFps, 144));
            lateNs = 1000000000L / fps + 2000000L; // tolerate normal frame limiter jitter
            ceiling = Math.max(MIN_MS, Math.min(MAX_MS, 600 / fps));
            next = ceiling;
        }

        void observe(long frameNs) {
            if (frameNs > lateNs) {
                next = Math.max(MIN_MS, next - 2);
                smooth = 0;
            } else if (next < ceiling && ++smooth >= 12) {
                next++;
                smooth = 0;
            }
        }

        int millis() { return next; }
    }

    private static SliceBudget slices = new SliceBudget(60);

    public static int searchSliceMs() {
        return slices.millis();
    }

    private static long lastFrameNano;
    private static long startNano;
    private static long lastReportNano;
    private static long stopNano;
    private static long frames;
    private static int worstMs;
    private static int busyBucket;
    private static boolean active;
    private static long gcCountAtStart;
    private static long gcMsAtStart;
    private static long gcCountAtReport;
    private static long gcMsAtReport;
    private static List<GarbageCollectorMXBean> gcBeans;

    private FrameStats() {
    }

    /** Called when a solve (quick, deep or a plan replay) starts. */
    public static void startSearch() {
        startSearch(60);
    }

    public static void startSearch(int maxFps) {
        slices = new SliceBudget(maxFps);
        active = true;
        stopNano = 0L;
        begin();
        Log.info("frame stats: sampling started " + gcNow() + " fpsLimit=" + maxFps
                + " sliceTarget=" + searchSliceMs() + "ms");
    }

    /** Called when the search is over: keep sampling for {@link #TAIL_MS}, then log the summary. */
    public static void finishSearch() {
        if (!active || stopNano != 0L) {
            return;
        }
        stopNano = System.nanoTime();
        logReport("search");
    }

    private static void begin() {
        java.util.Arrays.fill(HIST, 0);
        frames = 0L;
        worstMs = 0;
        busyBucket = 0;
        startNano = System.nanoTime();
        lastReportNano = startNano;
        lastFrameNano = startNano;
        gcCountAtStart = gcCount();
        gcMsAtStart = gcMs();
        gcCountAtReport = gcCountAtStart;
        gcMsAtReport = gcMsAtStart;
    }

    /** How long the sampler keeps running after the search ends (so the collection is covered). */
    public static final long TAIL_MS = 5000L;

    /** One call per rendered frame. Cheap enough to always call. */
    public static void tick() {
        if (!active) {
            return;
        }
        long now = System.nanoTime();
        if (lastFrameNano != 0L) {
            record(now - lastFrameNano);
        }
        lastFrameNano = now;
        if (now - lastReportNano >= 1000000000L) {
            logReport("running");
            lastReportNano = now;
        }
        if (stopNano != 0L && now - stopNano >= TAIL_MS * 1000000L) {
            logReport("final");
            active = false;
        }
    }

    private static void record(long frameNs) {
        if (stopNano == 0L) slices.observe(frameNs);
        int ms = (int) Math.min(Integer.MAX_VALUE, frameNs / 1000000L);
        HIST[Math.min(MAX_BUCKET, ms)]++;
        frames++;
        worstMs = Math.max(worstMs, ms);
        if (ms > 33) busyBucket++;
    }

    public static boolean active() {
        return active;
    }

    /** The line the logs carry; also the shape the gate asserts. */
    public static String describe() {
        int p50 = percentile(50);
        int p95 = percentile(95);
        long ms = lastFrameNano == 0L ? 0L : (lastFrameNano - startNano) / 1000000L;
        return "frames=" + frames + " over=" + ms + "ms p50=" + p50 + "ms p95=" + p95
                + "ms max=" + worstMs + "ms slow33=" + busyBucket + " sliceTarget=" + searchSliceMs() + "ms"
                + " gc=" + gcCount() + "/" + gcMs() + "ms (+" + (gcCount() - gcCountAtReport)
                + "/" + (gcMs() - gcMsAtReport) + "ms since report)"
                + " heap=" + heapNow() + "/" + Runtime.getRuntime().maxMemory() / (1024L * 1024L) + "MB";
    }

    private static void logReport(String phase) {
        Log.info("frame stats (" + phase + "): " + describe());
        gcCountAtReport = gcCount();
        gcMsAtReport = gcMs();
    }

    private static int percentile(int pct) {
        if (frames == 0L) {
            return 0;
        }
        long want = Math.max(1L, frames * pct / 100L);
        long seen = 0L;
        for (int i = 0; i <= MAX_BUCKET; i++) {
            seen += HIST[i];
            if (seen >= want) {
                return i;
            }
        }
        return MAX_BUCKET;
    }

    private static long heapNow() {
        Runtime r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory()) / (1024L * 1024L);
    }

    private static List<GarbageCollectorMXBean> beans() {
        if (gcBeans == null) {
            try {
                gcBeans = ManagementFactory.getGarbageCollectorMXBeans();
            } catch (Throwable t) {
                gcBeans = java.util.Collections.emptyList();
            }
        }
        return gcBeans;
    }

    public static long gcCount() {
        long n = 0L;
        for (GarbageCollectorMXBean b : beans()) {
            long v = b.getCollectionCount();
            if (v > 0L) {
                n += v;
            }
        }
        return n;
    }

    public static long gcMs() {
        long n = 0L;
        for (GarbageCollectorMXBean b : beans()) {
            long v = b.getCollectionTime();
            if (v > 0L) {
                n += v;
            }
        }
        return n;
    }

    /** B82: one short line for phase transitions and a slow heartbeat, so a heap that grows run
     * by run can be seen without a watchdog dump. */
    public static String heapLine() {
        return "heap=" + heapNow() + "/" + Runtime.getRuntime().maxMemory() / (1024L * 1024L)
                + "MB gc=" + gcCount() + "/" + gcMs() + "ms";
    }

    private static String gcNow() {
        return "gc=" + gcCount() + "/" + gcMs() + "ms heap=" + heapNow() + "MB";
    }

    /** Gate hook: forget the window without touching the counters the game owns. */
    public static void resetForTest() {
        active = false;
        stopNano = 0L;
        frames = 0L;
        worstMs = 0;
        busyBucket = 0;
        java.util.Arrays.fill(HIST, 0);
        startNano = System.nanoTime();
        lastReportNano = startNano;
        lastFrameNano = 0L;
    }

    /** Gate hook: pretend one frame took {@code ms} milliseconds. */
    public static void feedForTest(int ms) {
        if (!active) {
            return;
        }
        record(Math.max(0, ms) * 1000000L);
    }
}
