package me.rexsystems.rexDoctor.monitor;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;

/**
 * Small readings from the Java runtime.
 */
final class JvmStats {

    private JvmStats() {
    }

    /**
     * Time the whole server stood still for memory cleanup since it started. Collectors that work next
     * to the game report their time too, but that time does not stop anybody.
     */
    static long gcPauseMillis() {
        long total = 0;
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            String name = collector.getName();
            if (!name.contains("Concurrent") && !name.contains("Cycles")) {
                total += Math.max(0, collector.getCollectionTime());
            }
        }
        return total;
    }

    /**
     * @return bytes that survived the last big cleanup, or -1 when there was none yet
     */
    static long liveHeap() {
        long live = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            String name = pool.getName();
            boolean longLived = name.contains("Old") || name.contains("Tenured") || name.equals("ZHeap") || name.equals("Shenandoah");
            if (pool.getType() != MemoryType.HEAP || !longLived) {
                continue;
            }
            MemoryUsage usage = pool.getCollectionUsage();
            live += usage == null ? 0 : usage.getUsed();
        }
        return live > 0 ? live : -1;
    }
}
