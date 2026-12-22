package me.rexsystems.rexDoctor.monitor;

import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.profile.LagProfile;
import me.rexsystems.rexDoctor.profile.Spike;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpikeWatcherTest {

    /** Everything in this test class counts as a plugin called Sleeper. */
    private static final PluginIndex INDEX = new PluginIndex() {
        @Override
        public String pluginOf(String className) {
            return className.startsWith(SpikeWatcherTest.class.getName()) ? "Sleeper" : null;
        }

        @Override
        public String pluginOfJar(String jarName) {
            return null;
        }
    };

    private static void tick(SpikeWatcher watcher, long millis) throws InterruptedException {
        watcher.tickStarted();
        long start = System.nanoTime();
        Thread.sleep(millis);
        watcher.tickEnded((System.nanoTime() - start) / 1_000_000.0);
    }

    @Test
    void catchesTheCulpritOfALongTick() throws InterruptedException {
        BlockingQueue<Spike> seen = new LinkedBlockingQueue<>();
        SpikeWatcher watcher = new SpikeWatcher(Thread.currentThread(), () -> INDEX, 300, 0, 5, seen::add);
        watcher.start();
        try {
            for (int i = 0; i < 5; i++) {
                tick(watcher, 5);
            }
            tick(watcher, 600);
            Spike spike = seen.poll(5, TimeUnit.SECONDS);
            assertEquals("Sleeper, sleeping on purpose", spike.describe());
            assertTrue(spike.millis() >= 600);
            assertEquals(List.of(spike), watcher.spikes());
        } finally {
            watcher.stop();
        }
    }

    @Test
    void sampleAddsUpToTheWatchedTime() throws InterruptedException {
        LagProfile profile = new StackSampler(List.of(Thread.currentThread())).sample(1, 5, INDEX);
        assertTrue(profile.busy() > 800 && profile.busy() < 1300, "busy for " + profile.busy());
    }
}
