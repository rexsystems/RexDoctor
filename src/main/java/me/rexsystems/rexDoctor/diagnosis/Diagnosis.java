package me.rexsystems.rexDoctor.diagnosis;

import me.rexsystems.rexDoctor.profile.LagProfile;
import me.rexsystems.rexDoctor.profile.Spike;
import me.rexsystems.rexDoctor.vitals.Vitals;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The outcome of a checkup.
 *
 * @param vitals  null when the server was not running
 * @param profile null when nothing was profiled
 */
public record Diagnosis(Instant time,
                        String subject,
                        List<Finding> findings,
                        Vitals vitals,
                        LagProfile profile,
                        List<Spike> spikes) {

    public Diagnosis {
        // Two sources can see the same problem, for example the log and the plugins folder.
        Map<String, Finding> unique = new LinkedHashMap<>();
        for (Finding finding : findings) {
            unique.merge(finding.id() + "|" + finding.plugin() + "|" + finding.title(), finding,
                    (first, second) -> second.severity().compareTo(first.severity()) < 0 ? second : first);
        }
        List<Finding> sorted = new ArrayList<>(unique.values());
        sorted.sort(Comparator.comparing(Finding::severity));
        findings = List.copyOf(sorted);
        spikes = List.copyOf(spikes);
    }

    /**
     * Health from 0 to 100. Each severity has a cap, so a long list of tips never looks like an emergency.
     */
    public int score() {
        int score = 100;
        for (Severity severity : Severity.values()) {
            score -= Math.min(severity.maxCost(), severity.cost() * (int) count(severity));
        }
        return Math.max(0, score);
    }

    public long count(Severity severity) {
        return findings.stream().filter(finding -> finding.severity() == severity).count();
    }

    public String verdict() {
        if (count(Severity.CRITICAL) > 0) {
            return score() < 50 ? "In critical condition" : "Needs treatment now";
        }
        int score = score();
        if (score >= 90) {
            return "Healthy";
        }
        return score >= 70 ? "Mostly healthy" : "Needs attention";
    }
}
