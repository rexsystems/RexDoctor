package me.rexsystems.rexDoctor.profile;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.text.Text;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns profiles and lag spikes into findings.
 */
public final class LagAnalyzer {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);

    /** A tick has 50 ms. A plugin that takes a tenth of that all by itself is worth a look. */
    private static final double HEAVY_MILLIS = 5;
    private static final double SEVERE_MILLIS = 15;
    /** Blocking the main thread is a bug at any size, but below this it is not what makes a server lag. */
    private static final double BLOCKING_MILLIS = 1;
    /** Server work is only worth advice when the server is close to its limit. */
    private static final double BUSY_LOAD = 0.6;

    private LagAnalyzer() {
    }

    public static List<Finding> analyze(LagProfile profile) {
        List<Finding> findings = new ArrayList<>();
        if (profile == null || profile.isEmpty()) {
            return findings;
        }
        for (LagProfile.PluginTime plugin : profile.plugins()) {
            Finding finding = pluginFinding(profile, plugin);
            if (finding != null) {
                findings.add(finding);
            }
        }
        if (profile.load() >= BUSY_LOAD) {
            for (Map.Entry<ServerWork, Double> entry : profile.serverWork()) {
                double share = profile.share(entry.getValue());
                ServerWork work = entry.getKey();
                if (share < 0.2 || work == ServerWork.OTHER) {
                    continue;
                }
                Finding.Builder builder = Finding.of("work-" + work.name().toLowerCase(Locale.ROOT),
                                share >= 0.4 ? Severity.WARNING : Severity.TIP, Category.LAG,
                                work.label() + " take" + (work.label().endsWith("s") ? "" : "s") + " " + Text.percent(share) + " of the server's time")
                        .because(work.explanation());
                work.advice().forEach(builder::step);
                findings.add(builder.build());
            }
        }
        return findings;
    }

    private static Finding pluginFinding(LagProfile profile, LagProfile.PluginTime plugin) {
        double share = profile.share(plugin.weight());
        // Without a tick length, assume a full 50 ms tick scaled by how busy the thread was.
        double millis = profile.millis(plugin.weight());
        double blockingMillis = profile.millis(plugin.blockingWeight());
        if (millis < 0) {
            millis = share * profile.load() * 50;
            blockingMillis = profile.share(plugin.blockingWeight()) * profile.load() * 50;
        }
        boolean blocks = blockingMillis >= BLOCKING_MILLIS && plugin.mainBlockingCause() != null;
        if (millis < HEAVY_MILLIS && !blocks) {
            return null;
        }
        Cause cause = blocks ? plugin.mainBlockingCause() : plugin.mainCause();
        Severity severity = millis >= SEVERE_MILLIS ? Severity.CRITICAL : Severity.WARNING;
        String title = blocks
                ? plugin.name() + " holds up the server while " + cause.label()
                : plugin.name() + " uses " + Text.millis(millis) + " of every tick";
        Finding.Builder builder = Finding.of(blocks ? "plugin-blocks" : "plugin-heavy", severity, Category.LAG, title)
                .because(cause.explanation() + " A tick has 50ms in total, and " + plugin.name() + " takes " + Text.millis(millis)
                        + " of it (" + Text.percent(share) + " of the work).")
                .step(cause.advice())
                .step("Update " + plugin.name() + ". If that does not help, send its author the methods listed below.")
                .plugin(plugin.name());
        for (Map.Entry<String, Double> method : plugin.hotMethods(4)) {
            builder.evidence(Text.percent(method.getValue() / plugin.weight()) + "  " + method.getKey());
        }
        return builder.build();
    }

    /**
     * Groups spikes by who caused them, because ten spikes from one plugin are one problem.
     */
    public static List<Finding> analyzeSpikes(List<Spike> spikes) {
        Map<String, List<Spike>> groups = new LinkedHashMap<>();
        for (Spike spike : spikes) {
            LagProfile.PluginTime culprit = spike.culprit();
            String key = spike.causedByMemory() ? "*memory" : culprit != null ? culprit.name() : "*server";
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(spike);
        }
        List<Finding> findings = new ArrayList<>();
        groups.forEach((key, group) -> findings.add(spikeFinding(key, group)));
        return findings;
    }

    private static Finding spikeFinding(String key, List<Spike> group) {
        Spike worst = group.stream().max(Comparator.comparingDouble(Spike::millis)).orElseThrow();
        String spikes = Text.count(group.size(), "lag spike");
        String length = "The longest one froze the server for " + Text.millis(worst.millis()) + ".";
        Severity severity = worst.millis() >= 3000 || group.size() >= 20 ? Severity.CRITICAL : Severity.WARNING;
        Finding.Builder builder;
        if (key.equals("*memory")) {
            builder = Finding.of("spikes-memory", severity, Category.LAG, spikes + " from Java cleaning up memory")
                    .because(length + " Java stops everything to free memory. Long stops mean the server has too little of it, or bad startup flags.")
                    .step("Use Aikar's flags or ZGC in the startup command. Paper has a generator: https://docs.papermc.io/misc/tools/start-script-gen")
                    .step("Check that the machine does not use swap. Memory on disk makes every cleanup take seconds.");
        } else if (key.equals("*server")) {
            if (worst.millis() < 1000 && group.size() < 5) {
                severity = Severity.TIP;
            }
            ServerWork work = worst.profile().serverWork().stream().findFirst().map(Map.Entry::getKey).orElse(ServerWork.OTHER);
            builder = Finding.of("spikes-server", severity, Category.LAG, spikes + " from the server itself")
                    .because(length + (work == ServerWork.OTHER ? " No plugin was running for most of it." : " Most of it was: " + work.label().toLowerCase(Locale.ROOT) + ". " + work.explanation()));
            work.advice().forEach(builder::step);
        } else {
            LagProfile.PluginTime culprit = worst.culprit();
            Cause cause = culprit.mainCause();
            builder = Finding.of("spikes-plugin", severity, Category.LAG, key + " caused " + spikes)
                    .because(length + " At that moment " + key + " was " + cause.label() + ". " + cause.explanation())
                    .step(cause.advice())
                    .step("Update " + key + ". If that does not help, send its author the methods listed below.")
                    .plugin(key);
            culprit.hotMethods(3).forEach(method -> builder.evidence(method.getKey()));
        }
        group.stream().sorted(Comparator.comparingDouble(Spike::millis).reversed()).limit(3).forEach(spike -> builder.evidence(
                TIME.format(spike.time().atZone(ZoneId.systemDefault())) + "  " + Text.millis(spike.millis()) + "  " + spike.describe()));
        return builder.build();
    }
}
