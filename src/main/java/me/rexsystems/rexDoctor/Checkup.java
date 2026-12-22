package me.rexsystems.rexDoctor;

import me.rexsystems.rexDoctor.crash.CrashAnalyzer;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.files.ServerFiles;
import me.rexsystems.rexDoctor.files.SettingsAnalyzer;
import me.rexsystems.rexDoctor.log.LogAnalyzer;
import me.rexsystems.rexDoctor.log.LogEntry;
import me.rexsystems.rexDoctor.log.LogParser;
import me.rexsystems.rexDoctor.plugins.JarPluginIndex;
import me.rexsystems.rexDoctor.plugins.PluginAnalyzer;
import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.plugins.PluginJar;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Everything the doctor can find out from the files of a server. Works the same whether the server
 * runs or not, so the plugin and the terminal share it. All of this reads from disk and must not run on the main thread.
 */
public final class Checkup {

    private static final int MAX_CRASH_BYTES = 4 << 20;

    private final ServerFiles files;
    private final List<PluginJar> jars;
    private final PluginIndex index;

    public Checkup(ServerFiles files) {
        this.files = files;
        this.jars = PluginJar.scan(files.pluginsFolder());
        this.index = new JarPluginIndex(jars);
    }

    public PluginIndex index() {
        return index;
    }

    public List<Finding> plugins(int javaVersion, boolean folia) {
        return PluginAnalyzer.analyze(jars, javaVersion, folia);
    }

    public List<Finding> settings() {
        return SettingsAnalyzer.analyze(files, jars.stream().anyMatch(PluginJar::login));
    }

    /**
     * @param amount   how many log files to read, newest first
     * @param maxBytes how much of each file to read
     */
    public List<Finding> logs(int amount, int maxBytes) {
        List<LogEntry> entries = new ArrayList<>();
        for (Path log : files.logs(amount).reversed()) {
            try {
                entries.addAll(LogParser.parse(ServerFiles.readTail(log, maxBytes)));
            } catch (IOException ignored) {
                // The server may be rotating this file right now. The other logs still help.
            }
        }
        return new LogAnalyzer(index).analyze(entries);
    }

    /**
     * Crashes that are not older than the given age, newest first.
     */
    public List<Finding> crashes(int amount, Duration maxAge) {
        Instant oldest = Instant.now().minus(maxAge);
        List<Path> reports = new ArrayList<>(files.crashReports(amount));
        reports.addAll(files.jvmCrashes(amount));
        reports.removeIf(file -> ServerFiles.modified(file).toInstant().isBefore(oldest));
        reports.sort((a, b) -> ServerFiles.modified(b).compareTo(ServerFiles.modified(a)));
        List<Finding> findings = new ArrayList<>();
        for (Path report : reports.subList(0, Math.min(amount, reports.size()))) {
            crash(report).ifPresent(findings::add);
        }
        return findings;
    }

    public Optional<Finding> crash(Path report) {
        try {
            if (Files.size(report) > MAX_CRASH_BYTES) {
                return Optional.empty();
            }
            return CrashAnalyzer.analyze(report.getFileName().toString(), Files.readString(report), index);
        } catch (IOException ex) {
            return Optional.empty();
        }
    }
}
