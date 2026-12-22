package me.rexsystems.rexDoctor;

import me.rexsystems.rexDoctor.command.DoctorCommand;
import me.rexsystems.rexDoctor.config.ConfigManager;
import me.rexsystems.rexDoctor.config.Messages;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.files.ServerFiles;
import me.rexsystems.rexDoctor.monitor.SpikeWatcher;
import me.rexsystems.rexDoctor.monitor.TickMonitor;
import me.rexsystems.rexDoctor.profile.Spike;
import me.rexsystems.rexDoctor.text.Text;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

// Not final, because the mocked server in the tests extends it.
public class RexDoctor extends JavaPlugin implements Listener {

    public static final String USE = "rexdoctor.use";
    public static final String NOTIFY = "rexdoctor.notify";
    public static final String RELOAD = "rexdoctor.reload";

    private final AtomicBoolean busy = new AtomicBoolean();
    private ConfigManager configManager;
    private Messages messages;
    private ExecutorService worker;
    private Doctor doctor;
    private TickMonitor ticks;
    private SpikeWatcher spikes;
    private Thread mainThread;
    private boolean folia;
    private Path root;
    private volatile Finding lastCrash;
    private volatile Instant lastSpikeNotice = Instant.EPOCH;

    @Override
    public void onEnable() {
        this.configManager = new ConfigManager(this);
        this.configManager.load();
        this.messages = new Messages(configManager);
        this.root = Path.of("").toAbsolutePath();
        this.folia = isFolia();
        this.mainThread = Thread.currentThread();
        this.worker = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "RexDoctor");
            thread.setDaemon(true);
            return thread;
        });
        this.doctor = new Doctor(this, configManager, root, folia, mainThread);

        startMonitor();
        getServer().getPluginManager().registerEvents(this, this);
        DoctorCommand command = new DoctorCommand(this);
        PluginCommand pluginCommand = getCommand("rexdoctor");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }

        worker.execute(() -> {
            Checkup checkup = doctor.scan();
            if (configManager.explainCrashOnStart()) {
                explainLastCrash(checkup);
            }
        });
        getLogger().info("RexDoctor enabled. Run /doctor for a checkup.");
    }

    @Override
    public void onDisable() {
        if (spikes != null) {
            spikes.stop();
        }
        if (worker != null) {
            worker.shutdownNow();
        }
        getLogger().info("RexDoctor disabled.");
    }

    public void reloadPlugin() {
        configManager.load();
        if (ticks != null) {
            HandlerList.unregisterAll(ticks);
        }
        if (spikes != null) {
            spikes.stop();
            spikes = null;
        }
        startMonitor();
    }

    private void startMonitor() {
        // Folia has no server tick that could be measured. The profiler works there, the black box does not.
        if (!folia && configManager.spikesEnabled()) {
            spikes = new SpikeWatcher(mainThread, doctor::index, configManager.spikeMillis(), configManager.spikeWarmupSeconds(),
                    configManager.spikesKept(), this::onSpike);
            spikes.start();
        }
        ticks = new TickMonitor(spikes);
        if (!folia) {
            getServer().getPluginManager().registerEvents(ticks, this);
        }
    }

    /**
     * Runs one examination at a time, away from the main thread.
     *
     * @return false when another one is still running
     */
    public boolean examine(Examination examination) {
        if (!busy.compareAndSet(false, true)) {
            return false;
        }
        try {
            worker.execute(() -> {
                try {
                    examination.run();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (Exception ex) {
                    getLogger().log(Level.WARNING, "The examination stopped with an error", ex);
                } finally {
                    busy.set(false);
                }
            });
            return true;
        } catch (RejectedExecutionException ex) {
            busy.set(false);
            return false;
        }
    }

    @FunctionalInterface
    public interface Examination {
        void run() throws Exception;
    }

    private void onSpike(Spike spike) {
        if (!configManager.spikeNotify()) {
            return;
        }
        Instant now = Instant.now();
        if (now.isBefore(lastSpikeNotice.plus(configManager.spikeNotifyCooldown()))) {
            return;
        }
        lastSpikeNotice = now;
        getLogger().warning("Lag spike: " + Text.millis(spike.millis()) + ", " + spike.describe() + ". See /doctor spikes");
        messages.broadcast(NOTIFY, "spike-notice", "length", Text.millis(spike.millis()), "reason", spike.describe());
    }

    /**
     * After a crash, nobody should have to dig through folders to learn why.
     */
    private void explainLastCrash(Checkup checkup) {
        ServerFiles files = new ServerFiles(root);
        List<Path> newest = files.crashReports(1);
        if (newest.isEmpty() || ServerFiles.modified(newest.getFirst()).toInstant().isBefore(Instant.now().minus(configManager.crashAge()))) {
            return;
        }
        Path report = newest.getFirst();
        Path memory = getDataFolder().toPath().resolve("last-crash.txt");
        String name = report.getFileName().toString();
        try {
            if (Files.exists(memory) && Files.readString(memory).strip().equals(name)) {
                return;
            }
            Files.writeString(memory, name);
        } catch (IOException ex) {
            getLogger().warning("Could not remember the last crash: " + ex.getMessage());
        }
        Optional<Finding> crash = checkup.crash(report);
        crash.ifPresent(finding -> {
            lastCrash = finding;
            getLogger().warning("The server crashed before this start. " + finding.title() + ". Run /doctor crash for details.");
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Finding crash = lastCrash;
        Player player = event.getPlayer();
        if (crash == null || !player.hasPermission(NOTIFY)) {
            return;
        }
        lastCrash = null;
        messages.send(player, "crash-notice", "title", crash.title());
    }

    private static boolean isFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public Messages getMessages() {
        return messages;
    }

    public Doctor getDoctor() {
        return doctor;
    }

    public TickMonitor getTicks() {
        return ticks;
    }

    /**
     * @return null when spikes are switched off or the server is Folia
     */
    public SpikeWatcher getSpikes() {
        return spikes;
    }
}
