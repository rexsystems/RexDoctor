package me.rexsystems.rexDoctor.monitor;

import com.sun.management.OperatingSystemMXBean;
import me.rexsystems.rexDoctor.vitals.Vitals;
import org.bukkit.Bukkit;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Takes the measurements of the running server. Safe to call from any thread.
 */
public final class VitalsReader {

    private final boolean folia;
    private final OperatingSystemMXBean system;

    public VitalsReader(boolean folia) {
        this.folia = folia;
        this.system = ManagementFactory.getOperatingSystemMXBean() instanceof OperatingSystemMXBean bean ? bean : null;
        if (system != null) {
            // The first reading is always empty. The next one covers the time since this call.
            system.getProcessCpuLoad();
            system.getCpuLoad();
        }
    }

    public Vitals read(TickMonitor monitor, Path root) {
        double[] ticks = monitor.recent();
        Runtime runtime = Runtime.getRuntime();
        RuntimeMXBean java = ManagementFactory.getRuntimeMXBean();
        long free = -1;
        long total = -1;
        try {
            FileStore store = Files.getFileStore(root);
            free = store.getUsableSpace();
            total = store.getTotalSpace();
        } catch (IOException ignored) {
            // Some container file systems do not say how full they are.
        }
        return new Vitals(
                Bukkit.getName() + " " + Bukkit.getVersion(),
                Bukkit.getMinecraftVersion(),
                System.getProperty("java.version", "?"),
                folia,
                Bukkit.getOnlinePlayers().size(),
                java.getUptime(),
                tps(),
                TickMonitor.average(ticks),
                TickMonitor.high(ticks),
                TickMonitor.max(ticks),
                runtime.totalMemory() - runtime.freeMemory(),
                JvmStats.liveHeap(),
                runtime.maxMemory(),
                java.getUptime() <= 0 ? 0 : (double) JvmStats.gcPauseMillis() / java.getUptime(),
                runtime.availableProcessors(),
                system == null ? -1 : system.getProcessCpuLoad(),
                system == null ? -1 : system.getCpuLoad(),
                system == null ? -1 : system.getTotalMemorySize(),
                free,
                total,
                java.getInputArguments(),
                ticks);
    }

    private double[] tps() {
        if (folia) {
            // Every region has its own TPS there, so one number for the server would be wrong.
            return new double[0];
        }
        return Bukkit.getTPS();
    }
}
