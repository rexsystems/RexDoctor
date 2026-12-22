package me.rexsystems.rexDoctor.profile;

import java.time.Instant;

/**
 * One tick that took far too long.
 *
 * @param gcMillis how much of it was Java cleaning up memory
 */
public record Spike(Instant time, double millis, double gcMillis, LagProfile profile) {

    public boolean causedByMemory() {
        return gcMillis >= millis * 0.5;
    }

    /**
     * The plugin that took most of the tick, or null when it was the server or nobody in particular.
     */
    public LagProfile.PluginTime culprit() {
        if (causedByMemory() || profile.isEmpty()) {
            return null;
        }
        return profile.plugins().stream().findFirst().filter(plugin -> profile.share(plugin.weight()) >= 0.4).orElse(null);
    }

    public String describe() {
        if (causedByMemory()) {
            return "Java memory cleanup";
        }
        LagProfile.PluginTime culprit = culprit();
        if (culprit != null) {
            return culprit.name() + ", " + culprit.mainCause().label();
        }
        return profile.serverWork().stream().findFirst().map(entry -> entry.getKey().label()).orElse("too short to catch");
    }
}
