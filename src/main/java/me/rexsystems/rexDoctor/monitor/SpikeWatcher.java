package me.rexsystems.rexDoctor.monitor;

import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.profile.LagProfile;
import me.rexsystems.rexDoctor.profile.Spike;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The black box. It does nothing while ticks are short. As soon as one takes too long, it starts to
 * look at the main thread, so the reason is known even when nobody was watching.
 */
public final class SpikeWatcher {

    private static final int POLL_MILLIS = 10;

    private final Thread target;
    private final Supplier<PluginIndex> index;
    private final Consumer<Spike> listener;
    private final double threshold;
    private final double armAfter;
    private final int keep;
    private final long activeFrom;

    private final Deque<Spike> spikes = new ArrayDeque<>();
    private final Queue<Finished> finished = new ConcurrentLinkedQueue<>();
    private final Thread worker = new Thread(this::run, "RexDoctor Spike Watcher");
    private volatile boolean running = true;
    /** System.nanoTime() of the tick that is running now, or 0 between ticks. */
    private volatile long tickStart;

    private record Finished(long start, double millis, Instant time) {
    }

    /** What was seen of a tick that is still running. */
    private record Capture(long start, long gcBefore, LagProfile profile) {
    }

    /**
     * @param threshold     how long a tick must take to count as a spike, in milliseconds
     * @param warmupSeconds time after the start in which lag is normal and ignored
     */
    public SpikeWatcher(Thread target, Supplier<PluginIndex> index, double threshold, int warmupSeconds, int keep, Consumer<Spike> listener) {
        this.target = target;
        this.index = index;
        this.threshold = threshold;
        this.armAfter = Math.min(100, threshold / 2);
        this.keep = keep;
        this.listener = listener;
        this.activeFrom = System.nanoTime() + warmupSeconds * 1_000_000_000L;
        this.worker.setDaemon(true);
    }

    public void start() {
        worker.start();
    }

    public void stop() {
        running = false;
        worker.interrupt();
    }

    void tickStarted() {
        long now = System.nanoTime();
        tickStart = now == 0 ? 1 : now;
    }

    void tickEnded(double millis) {
        long start = tickStart;
        tickStart = 0;
        if (start != 0 && millis >= threshold && System.nanoTime() - activeFrom >= 0) {
            finished.add(new Finished(start, millis, Instant.now()));
        }
    }

    /**
     * @return recorded spikes, newest first
     */
    public List<Spike> spikes() {
        synchronized (spikes) {
            return List.copyOf(spikes);
        }
    }

    private void run() {
        Capture capture = null;
        long gcMillis = JvmStats.gcPauseMillis();
        try {
            while (running) {
                Thread.sleep(POLL_MILLIS);
                for (Finished tick = finished.poll(); tick != null; tick = finished.poll()) {
                    boolean seen = capture != null && capture.start() == tick.start();
                    double gc = JvmStats.gcPauseMillis() - (seen ? capture.gcBefore() : gcMillis);
                    record(new Spike(tick.time(), tick.millis(), Math.min(gc, tick.millis()),
                            seen ? capture.profile() : new LagProfile(PluginIndex.NONE)));
                }
                long start = tickStart;
                if (start == 0 || (System.nanoTime() - start) / 1_000_000.0 < armAfter) {
                    if (start == 0) {
                        gcMillis = JvmStats.gcPauseMillis();
                    }
                    continue;
                }
                StackTraceElement[] stack = target.getStackTrace();
                if (tickStart != start) {
                    continue;
                }
                if (capture == null || capture.start() != start) {
                    capture = new Capture(start, gcMillis, new LagProfile(index.get()));
                }
                capture.profile().add(stack, POLL_MILLIS);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void record(Spike spike) {
        synchronized (spikes) {
            spikes.addFirst(spike);
            while (spikes.size() > keep) {
                spikes.removeLast();
            }
        }
        listener.accept(spike);
    }
}
