package me.rexsystems.rexDoctor.diagnosis;

import java.util.ArrayList;
import java.util.List;

/**
 * One thing the doctor noticed: what it is, why it happens and what to do about it.
 *
 * @param plugin the plugin at fault, or null when no single plugin is
 */
public record Finding(String id,
                      Severity severity,
                      Category category,
                      String title,
                      String explanation,
                      List<String> steps,
                      List<String> evidence,
                      String plugin) {

    public Finding {
        steps = List.copyOf(steps);
        evidence = List.copyOf(evidence);
    }

    public static Builder of(String id, Severity severity, Category category, String title) {
        return new Builder(id, severity, category, title);
    }

    public static final class Builder {

        private final String id;
        private final Severity severity;
        private final Category category;
        private final String title;
        private final List<String> steps = new ArrayList<>();
        private final List<String> evidence = new ArrayList<>();
        private String explanation = "";
        private String plugin;

        private Builder(String id, Severity severity, Category category, String title) {
            this.id = id;
            this.severity = severity;
            this.category = category;
            this.title = title;
        }

        public Builder because(String text) {
            this.explanation = text;
            return this;
        }

        public Builder step(String text) {
            steps.add(text);
            return this;
        }

        public Builder evidence(String line) {
            if (line != null && !line.isBlank()) {
                evidence.add(line.strip());
            }
            return this;
        }

        public Builder evidence(List<String> lines) {
            lines.forEach(this::evidence);
            return this;
        }

        public Builder plugin(String name) {
            this.plugin = name;
            return this;
        }

        public Finding build() {
            return new Finding(id, severity, category, title, explanation, steps, evidence, plugin);
        }
    }
}
