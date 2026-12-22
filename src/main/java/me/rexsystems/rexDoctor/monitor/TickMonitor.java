package me.rexsystems.rexDoctor.monitor;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.util.Arrays;

/**
 * Remembers how long the last minute of ticks took and tells the spike watcher when a tick starts and ends.
 */
public final class TickMonitor implements Listener {

    private static final int KEEP = 1200;

    private final double[] ticks = new double[KEEP];
    private final SpikeWatcher watcher;
    private int next;
    private int size;

    /**
     * @param watcher null when spikes are not recorded
     */
    public TickMonitor(SpikeWatcher watcher) {
        this.watcher = watcher;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTickStart(ServerTickStartEvent event) {
        if (watcher != null) {
            watcher.tickStarted();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTickEnd(ServerTickEndEvent event) {
        double millis = event.getTickDuration();
        synchronized (ticks) {
            ticks[next] = millis;
            next = (next + 1) % KEEP;
            size = Math.min(KEEP, size + 1);
        }
        if (watcher != null) {
            watcher.tickEnded(millis);
        }
    }

    /**
     * @return tick lengths in milliseconds, oldest first
     */
    public double[] recent() {
        synchronized (ticks) {
            double[] copy = new double[size];
            for (int i = 0; i < size; i++) {
                copy[i] = ticks[(next - size + i + KEEP) % KEEP];
            }
            return copy;
        }
    }

    public static double average(double[] ticks) {
        return ticks.length == 0 ? -1 : Arrays.stream(ticks).average().orElse(-1);
    }

    /**
     * The length that 95 of 100 ticks stay below.
     */
    public static double high(double[] ticks) {
        if (ticks.length == 0) {
            return -1;
        }
        double[] sorted = ticks.clone();
        Arrays.sort(sorted);
        return sorted[(int) Math.min(sorted.length - 1, Math.floor(sorted.length * 0.95))];
    }

    public static double max(double[] ticks) {
        return Arrays.stream(ticks).max().orElse(-1);
    }
}
