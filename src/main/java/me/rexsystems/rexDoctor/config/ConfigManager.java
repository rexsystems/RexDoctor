package me.rexsystems.rexDoctor.config;

import me.rexsystems.rexDoctor.RexDoctor;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.Duration;
import java.util.List;

public class ConfigManager {

    private final RexDoctor plugin;
    // Commands and background threads read this while a reload replaces it.
    private volatile FileConfiguration config;

    public ConfigManager(RexDoctor plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        new ConfigAutoUpdater(plugin).update();
        plugin.reloadConfig();
        this.config = plugin.getConfig();
    }

    public int profileSeconds() {
        return clamp("checkup.profile-seconds", 15, 5, 120);
    }

    public int sampleIntervalMillis() {
        return clamp("checkup.sample-interval-millis", 4, 1, 50);
    }

    public int logFiles() {
        return clamp("checkup.log-files", 1, 1, 20);
    }

    public int logBytes() {
        return clamp("checkup.log-megabytes", 20, 1, 200) << 20;
    }

    public Duration crashAge() {
        return Duration.ofDays(clamp("checkup.crash-days", 7, 1, 365));
    }

    public boolean spikesEnabled() {
        return config.getBoolean("spikes.enabled", true);
    }

    public int spikeMillis() {
        return clamp("spikes.min-millis", 250, 100, 60_000);
    }

    public int spikeWarmupSeconds() {
        return clamp("spikes.warmup-seconds", 60, 0, 3600);
    }

    public int spikesKept() {
        return clamp("spikes.keep", 50, 1, 500);
    }

    public boolean spikeNotify() {
        return config.getBoolean("spikes.notify", true);
    }

    public Duration spikeNotifyCooldown() {
        return Duration.ofSeconds(clamp("spikes.notify-cooldown-seconds", 300, 0, 86_400));
    }

    public boolean explainCrashOnStart() {
        return config.getBoolean("explain-last-crash", true);
    }

    public boolean reportsEnabled() {
        return config.getBoolean("reports.enabled", true);
    }

    public int reportsKept() {
        return clamp("reports.keep", 20, 1, 1000);
    }

    public int findingsPerPage() {
        return clamp("findings-per-page", 8, 3, 15);
    }

    public String message(String path) {
        String raw = config.getString("messages." + path, "");
        return raw.replace("{prefix}", config.getString("messages.prefix", ""));
    }

    public List<String> messageLines(String path) {
        return config.getStringList("messages." + path);
    }

    private int clamp(String path, int fallback, int min, int max) {
        return Math.clamp(config.getInt(path, fallback), min, max);
    }
}
