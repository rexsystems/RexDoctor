package me.rexsystems.rexDoctor.log;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.profile.Blame;
import me.rexsystems.rexDoctor.text.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a whole log and sums it up. The same error a thousand times is one finding.
 */
public final class LogAnalyzer {

    private static final Pattern BEHIND = Pattern.compile("Can't keep up! Is the server overloaded\\? Running (\\d+)ms or (\\d+) ticks behind");
    private static final Pattern FROZEN = Pattern.compile("The server has (?:not responded for (\\d+)|stopped responding)");
    private static final Pattern RELOADED = Pattern.compile("issued server command: /(?:bukkit:)?(?:reload|rl)(?: confirm)?$|^Reload complete");
    private static final String DUMP_START = "Server thread dump";
    private static final int MAX_UNKNOWN = 8;

    private final PluginIndex index;

    public LogAnalyzer(PluginIndex index) {
        this.index = index;
    }

    /** A finding that is still being counted. */
    private static final class Group {

        private final Finding.Builder builder;
        private final String first;
        private String last;
        private int count;

        private Group(Finding.Builder builder, String time) {
            this.builder = builder;
            this.first = time;
        }

        private void add(String time) {
            count++;
            last = time;
        }

        private Finding finish() {
            if (count > 1) {
                builder.evidence("Seen " + count + " times between " + first + " and " + last);
            } else {
                builder.evidence("Seen once at " + first);
            }
            return builder.build();
        }
    }

    public List<Finding> analyze(List<LogEntry> entries) {
        Map<String, Group> known = new LinkedHashMap<>();
        Map<String, Group> unknown = new LinkedHashMap<>();
        List<Long> behind = new ArrayList<>();
        int reloads = 0;

        for (LogEntry entry : entries) {
            if (!entry.isProblem()) {
                if (RELOADED.matcher(entry.message()).find()) {
                    reloads++;
                }
                explain(entry, true, known);
                continue;
            }
            Matcher late = BEHIND.matcher(entry.message());
            if (late.find()) {
                behind.add(Long.parseLong(late.group(1)));
                continue;
            }
            if (entry.thread().contains("Watchdog") || FROZEN.matcher(entry.message()).find()) {
                // Handled below, where the whole dump can be read as one piece.
                continue;
            }
            if (!explain(entry, false, known)) {
                countUnknown(entry, unknown);
            }
        }

        List<Finding> findings = new ArrayList<>();
        known.values().forEach(group -> findings.add(group.finish()));
        findings.addAll(freezes(entries));
        unknown.values().stream()
                .sorted(Comparator.comparingInt((Group group) -> group.count).reversed())
                .limit(MAX_UNKNOWN)
                .forEach(group -> findings.add(group.finish()));
        if (!behind.isEmpty()) {
            findings.add(behindFinding(behind));
        }
        if (reloads > 0) {
            findings.add(Finding.of("reload", Severity.TIP, Category.PLUGINS, "Somebody uses /reload")
                    .because("/reload starts every plugin a second time inside the same server. It leaks memory, and many plugins break in ways that look like bugs.")
                    .step("Restart the server instead. To change one plugin's config, use that plugin's own reload command.")
                    .evidence(Text.count(reloads, "reload") + " in this log")
                    .build());
        }
        return findings;
    }

    private boolean explain(LogEntry entry, boolean info, Map<String, Group> groups) {
        String text = null;
        for (KnownIssue issue : KnownIssue.ALL) {
            if (info && !issue.anyLevel()) {
                continue;
            }
            text = text == null ? entry.text() : text;
            Matcher matcher = issue.pattern().matcher(text);
            if (!matcher.find()) {
                continue;
            }
            List<String> lines = new ArrayList<>(entry.details());
            lines.addFirst(entry.message());
            Trace trace = Trace.parse(lines, index);
            Finding.Builder builder = issue.explain().apply(matcher, trace);
            Finding preview = builder.build();
            Group group = groups.computeIfAbsent(preview.id() + "|" + preview.title(), key -> {
                addEvidence(builder, entry, trace);
                return new Group(builder, entry.time());
            });
            group.add(entry.time());
            return true;
        }
        return false;
    }

    /**
     * Errors nobody wrote an explanation for. Only stack traces count, because plain warnings are often harmless.
     */
    private void countUnknown(LogEntry entry, Map<String, Group> groups) {
        List<String> lines = new ArrayList<>(entry.details());
        lines.addFirst(entry.message());
        Trace trace = Trace.parse(lines, index);
        if (trace.exception().isEmpty() || trace.frames().isEmpty()) {
            return;
        }
        String place = trace.where() != null ? trace.where() : trace.frames().getFirst().toString();
        groups.computeIfAbsent(trace.exception() + "|" + place, key -> {
            String plugin = trace.plugin();
            Finding.Builder builder = Finding.of("error", plugin != null ? Severity.WARNING : Severity.TIP, Category.ERRORS,
                            (plugin != null ? plugin : "The server") + " throws " + trace.shortException())
                    .because((plugin != null
                            ? "The closest code to the error belongs to " + plugin + "."
                            : "No plugin shows up in the error, so it comes from the server or from data it could not read.")
                            + (trace.message().isEmpty() ? "" : " It says: " + Text.shorten(trace.message(), 160)))
                    .step(plugin != null
                            ? "Update " + plugin + ". If the newest version still does it, send the stack trace to its author."
                            : "Update Paper to the newest build of your version.")
                    .plugin(plugin);
            addEvidence(builder, entry, trace);
            return new Group(builder, entry.time());
        }).add(entry.time());
    }

    private static void addEvidence(Finding.Builder builder, LogEntry entry, Trace trace) {
        builder.evidence(Text.shorten(entry.message(), 220));
        if (!trace.exception().isEmpty() && !entry.message().contains(trace.exception())) {
            builder.evidence(Text.shorten(trace.exception() + (trace.message().isEmpty() ? "" : ": " + trace.message()), 220));
        }
        if (trace.where() != null) {
            builder.evidence("at " + trace.where());
        }
    }

    /**
     * When the server hangs, Paper's watchdog prints what the main thread is doing. That is the best clue there is.
     */
    private List<Finding> freezes(List<LogEntry> entries) {
        Map<String, Group> groups = new LinkedHashMap<>();
        int longest = 0;
        boolean killed = false;
        for (int i = 0; i < entries.size(); i++) {
            LogEntry entry = entries.get(i);
            Matcher frozen = FROZEN.matcher(entry.message());
            if (entry.isProblem() && frozen.find()) {
                if (frozen.group(1) != null) {
                    longest = Math.max(longest, Integer.parseInt(frozen.group(1)));
                } else {
                    killed = true;
                }
            }
            if (!entry.isProblem() || !entry.message().startsWith(DUMP_START)) {
                continue;
            }
            List<String> stack = new ArrayList<>(entry.details());
            boolean inside = false;
            for (int j = i + 1; j < Math.min(entries.size(), i + 600); j++) {
                String line = entries.get(j).message();
                if (line.contains("Stack:")) {
                    inside = true;
                } else if (inside && line.startsWith("-----")) {
                    break;
                } else if (inside) {
                    stack.add(line);
                }
            }
            Trace trace = Trace.parse(stack, index);
            Blame blame = Blame.of(trace.frames(), index);
            String plugin = blame != null && blame.plugin() != null ? blame.plugin() : trace.plugin();
            groups.computeIfAbsent(String.valueOf(plugin), key -> {
                Finding.Builder builder;
                if (plugin != null) {
                    boolean precise = blame != null && blame.cause() != null;
                    builder = Finding.of("freeze-plugin", Severity.CRITICAL, Category.LAG, plugin + " froze the whole server")
                            .because("Paper's watchdog looked at the main thread while it was stuck. " + plugin + " was "
                                    + (precise ? blame.cause().label() + ". " + blame.cause().explanation() : "running at that moment."))
                            .step(precise ? blame.cause().advice() : "Update " + plugin + ".")
                            .step("Send the lines below to the author of " + plugin + ".")
                            .plugin(plugin)
                            .evidence(precise ? blame.where() : trace.where());
                } else {
                    String work = blame == null || blame.work() == null ? "" : " It was busy with: " + blame.work().label().toLowerCase(Locale.ROOT) + ".";
                    builder = Finding.of("freeze-server", Severity.CRITICAL, Category.LAG, "The whole server froze")
                            .because("One tick took more than ten seconds and no plugin was on the stack." + work);
                    if (blame != null && blame.work() != null) {
                        blame.work().advice().forEach(builder::step);
                    }
                    trace.frames().stream().limit(4).forEach(frame -> builder.evidence("at " + frame));
                }
                return new Group(builder, entry.time());
            }).add(entry.time());
        }
        List<Finding> findings = new ArrayList<>();
        for (Group group : groups.values()) {
            if (longest > 0) {
                group.builder.evidence("Longest freeze in this log: " + longest + " seconds");
            }
            if (killed) {
                group.builder.evidence("The watchdog gave up and stopped the server");
            }
            findings.add(group.finish());
        }
        return findings;
    }

    private static Finding behindFinding(List<Long> behind) {
        long worst = behind.stream().mapToLong(Long::longValue).max().orElse(0);
        Severity severity = behind.size() >= 10 || worst >= 10_000 ? Severity.WARNING : Severity.TIP;
        return Finding.of("behind", severity, Category.LAG, "The server fell behind " + Text.count(behind.size(), "time"))
                .because("\"Can't keep up!\" means the server skipped ticks because it was late. A single one right after startup is normal. Many of them are lag that players feel.")
                .step("Run a checkup while the server is lagging. The lag profile then names the plugin or the kind of work.")
                .evidence("Worst delay: " + Text.millis(worst))
                .build();
    }
}
