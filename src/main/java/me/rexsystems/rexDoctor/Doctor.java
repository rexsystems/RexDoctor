package me.rexsystems.rexDoctor;

import me.rexsystems.rexDoctor.config.ConfigManager;
import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Diagnosis;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.files.ServerFiles;
import me.rexsystems.rexDoctor.monitor.CensusTaker;
import me.rexsystems.rexDoctor.monitor.SpikeWatcher;
import me.rexsystems.rexDoctor.monitor.StackSampler;
import me.rexsystems.rexDoctor.monitor.TickMonitor;
import me.rexsystems.rexDoctor.monitor.VitalsReader;
import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.profile.LagAnalyzer;
import me.rexsystems.rexDoctor.profile.LagProfile;
import me.rexsystems.rexDoctor.profile.Spike;
import me.rexsystems.rexDoctor.report.HtmlReport;
import me.rexsystems.rexDoctor.spark.SparkProfile;
import me.rexsystems.rexDoctor.vitals.Census;
import me.rexsystems.rexDoctor.vitals.CensusAnalyzer;
import me.rexsystems.rexDoctor.vitals.Vitals;
import me.rexsystems.rexDoctor.vitals.VitalsAnalyzer;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

/**
 * Examines the running server. Every method here takes time and runs on the doctor's own thread.
 */
public final class Doctor {

    private static final DateTimeFormatter FILE_NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT);

    private final RexDoctor plugin;
    private final ConfigManager config;
    private final Path root;
    private final Path pluginsFolder;
    private final boolean folia;
    private final Thread mainThread;
    private final VitalsReader vitalsReader;
    private volatile PluginIndex index = PluginIndex.NONE;

    /**
     * @param mainThread the thread that ticks the server, not used on Folia
     */
    Doctor(RexDoctor plugin, ConfigManager config, Path root, boolean folia, Thread mainThread) {
        this.plugin = plugin;
        this.config = config;
        this.root = root;
        this.pluginsFolder = plugin.getServer().getPluginsFolder().toPath();
        this.folia = folia;
        this.mainThread = mainThread;
        this.vitalsReader = new VitalsReader(folia);
    }

    /**
     * Knows which plugin a class belongs to. Empty until the first scan of the plugins folder is done.
     */
    PluginIndex index() {
        return index;
    }

    Checkup scan() {
        Checkup checkup = new Checkup(new ServerFiles(root, pluginsFolder));
        index = checkup.index();
        return checkup;
    }

    public Diagnosis full(TickMonitor ticks, SpikeWatcher spikes) throws InterruptedException {
        Checkup checkup = scan();
        CompletableFuture<Census> census = folia ? null : CensusTaker.take(plugin);
        LagProfile profile = profile(config.profileSeconds(), ticks);
        Vitals vitals = vitalsReader.read(ticks, root);
        List<Spike> recorded = spikes == null ? List.of() : spikes.spikes();

        List<Finding> findings = new ArrayList<>(VitalsAnalyzer.analyze(vitals));
        findings.addAll(LagAnalyzer.analyze(profile));
        findings.addAll(LagAnalyzer.analyzeSpikes(recorded));
        findings.addAll(checkup.crashes(5, config.crashAge()));
        findings.addAll(checkup.logs(config.logFiles(), config.logBytes()));
        findings.addAll(checkup.plugins(Runtime.version().feature(), folia));
        findings.addAll(disabledPlugins(findings));
        findings.addAll(checkup.settings());
        if (census != null) {
            try {
                findings.addAll(CensusAnalyzer.analyze(census.get(30, TimeUnit.SECONDS)));
            } catch (ExecutionException | TimeoutException ex) {
                plugin.getLogger().warning("Could not count entities: " + ex);
            }
        }
        return new Diagnosis(Instant.now(), subject(), findings, vitals, profile, recorded);
    }

    public LagProfile profile(int seconds, TickMonitor ticks) throws InterruptedException {
        List<Thread> threads = folia ? StackSampler.regionThreads() : List.of(mainThread);
        LagProfile profile = new StackSampler(threads).sample(seconds, config.sampleIntervalMillis(), index);
        double average = TickMonitor.average(lastTicks(ticks.recent(), seconds * 20));
        return average < 0 ? profile : profile.millisPerTick(average);
    }

    public Diagnosis logs() {
        return of(scan().logs(config.logFiles(), config.logBytes()));
    }

    public Diagnosis crashes() {
        return of(scan().crashes(10, config.crashAge()));
    }

    public Diagnosis spark(byte[] bytes) throws IOException {
        SparkProfile spark = SparkProfile.read(bytes, scan().index());
        return new Diagnosis(Instant.now(), "spark profile, Minecraft " + spark.minecraftVersion(),
                LagAnalyzer.analyze(spark.lag()), null, spark.lag(), List.of());
    }

    /**
     * Writes the report and deletes the oldest ones.
     *
     * @return the path as the owner sees it, from the server folder
     */
    public String saveReport(Diagnosis diagnosis) throws IOException {
        Path folder = plugin.getDataFolder().toPath().resolve("reports");
        Files.createDirectories(folder);
        String name = FILE_NAME.format(diagnosis.time().atZone(ZoneId.systemDefault())) + ".html";
        Files.writeString(folder.resolve(name), HtmlReport.render(diagnosis));
        try (Stream<Path> stream = Files.list(folder)) {
            List<Path> old = stream.filter(file -> file.getFileName().toString().endsWith(".html"))
                    .sorted(Comparator.comparing((Path file) -> file.getFileName().toString()).reversed())
                    .skip(config.reportsKept())
                    .toList();
            for (Path file : old) {
                Files.deleteIfExists(file);
            }
        }
        return "plugins/" + plugin.getDataFolder().getName() + "/reports/" + name;
    }

    private Diagnosis of(List<Finding> findings) {
        return new Diagnosis(Instant.now(), subject(), findings, null, null, List.of());
    }

    private String subject() {
        return Bukkit.getName() + " " + Bukkit.getMinecraftVersion();
    }

    private static double[] lastTicks(double[] ticks, int amount) {
        return ticks.length <= amount ? ticks : Arrays.copyOfRange(ticks, ticks.length - amount, ticks.length);
    }

    /**
     * Plugins that are installed but switched off, unless the log already explains why.
     */
    private static List<Finding> disabledPlugins(List<Finding> known) {
        Set<String> explained = new HashSet<>();
        known.stream().filter(finding -> finding.category() == Category.PLUGINS && finding.plugin() != null)
                .forEach(finding -> explained.add(finding.plugin()));
        List<Finding> findings = new ArrayList<>();
        for (Plugin installed : Bukkit.getPluginManager().getPlugins()) {
            if (!installed.isEnabled() && !explained.contains(installed.getName())) {
                findings.add(Finding.of("disabled-plugin", Severity.WARNING, Category.PLUGINS, installed.getName() + " is installed but not running")
                        .because("The plugin is loaded and switched off. It either gave up while starting or another plugin turned it off.")
                        .step("Look for " + installed.getName() + " in the log right after the server started.")
                        .plugin(installed.getName())
                        .build());
            }
        }
        return findings;
    }
}
