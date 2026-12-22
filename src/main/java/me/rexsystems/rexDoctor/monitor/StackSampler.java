package me.rexsystems.rexDoctor.monitor;

import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.profile.LagProfile;

import java.util.ArrayList;
import java.util.List;

/**
 * Looks at what the game threads are doing a few hundred times per second and adds it up.
 */
public final class StackSampler {

    private final List<Thread> threads;

    public StackSampler(List<Thread> threads) {
        this.threads = List.copyOf(threads);
    }

    /**
     * Folia has no main thread. Its worlds are ticked by a pool of region threads.
     */
    public static List<Thread> regionThreads() {
        List<Thread> found = new ArrayList<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().contains("Region Scheduler Thread")) {
                found.add(thread);
            }
        }
        return found;
    }

    /**
     * Blocks the calling thread until the time is over.
     */
    public LagProfile sample(int seconds, int intervalMillis, PluginIndex index) throws InterruptedException {
        LagProfile profile = new LagProfile(index);
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        long last = System.nanoTime();
        while (System.nanoTime() < end) {
            Thread.sleep(intervalMillis);
            long now = System.nanoTime();
            // Sleeping is never exact, so each sample counts for the time that really passed.
            double weight = (now - last) / 1_000_000.0;
            last = now;
            for (Thread thread : threads) {
                profile.add(thread.getStackTrace(), weight);
            }
        }
        return profile;
    }
}
