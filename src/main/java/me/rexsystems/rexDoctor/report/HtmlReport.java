package me.rexsystems.rexDoctor.report;

import me.rexsystems.rexDoctor.diagnosis.Diagnosis;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.profile.LagProfile;
import me.rexsystems.rexDoctor.profile.Spike;
import me.rexsystems.rexDoctor.text.Redactor;
import me.rexsystems.rexDoctor.text.Text;
import me.rexsystems.rexDoctor.vitals.Vitals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Writes a diagnosis as one HTML file that needs nothing else, not even an internet connection.
 */
public final class HtmlReport {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
    private static final Pattern CODE = Pattern.compile("`([^`]+)`");
    private static final Pattern LINK = Pattern.compile("(https://[\\w./#?=&;-]+[\\w/])");
    private static final int STRIP_WIDTH = 1000;
    private static final int STRIP_HEIGHT = 150;

    private HtmlReport() {
    }

    public static String render(Diagnosis diagnosis) throws IOException {
        StringBuilder body = new StringBuilder(16_384);
        header(body, diagnosis);
        if (diagnosis.vitals() != null) {
            strip(body, diagnosis.vitals());
            vitals(body, diagnosis.vitals());
        }
        findings(body, diagnosis);
        if (diagnosis.profile() != null && !diagnosis.profile().isEmpty()) {
            profile(body, diagnosis.profile());
        }
        if (!diagnosis.spikes().isEmpty()) {
            spikes(body, diagnosis.spikes());
        }
        return resource("report.html")
                .replace("{{title}}", escape(diagnosis.subject()))
                .replace("{{body}}", body);
    }

    private static void header(StringBuilder out, Diagnosis diagnosis) {
        String state = diagnosis.count(Severity.CRITICAL) > 0 ? "critical" : diagnosis.count(Severity.WARNING) > 0 ? "warning" : "good";
        out.append("<header class=\"").append(state).append("\">\n<div class=\"score\"><b>").append(diagnosis.score())
                .append("</b><span>of 100</span></div>\n<div class=\"verdict\"><h1>").append(escape(diagnosis.verdict()))
                .append("</h1>\n<p>").append(summary(diagnosis)).append("</p></div>\n<p class=\"meta\">")
                .append(escape(diagnosis.subject())).append("<br>")
                .append(DATE.format(diagnosis.time().atZone(ZoneId.systemDefault()))).append("</p>\n</header>\n");
    }

    private static String summary(Diagnosis diagnosis) {
        List<String> parts = new ArrayList<>();
        add(parts, diagnosis.count(Severity.CRITICAL), "critical problem");
        add(parts, diagnosis.count(Severity.WARNING), "warning");
        add(parts, diagnosis.count(Severity.TIP), "tip");
        return parts.isEmpty() ? "Nothing to complain about." : String.join(", ", parts) + ". Start at the top.";
    }

    private static void add(List<String> parts, long amount, String name) {
        if (amount > 0) {
            parts.add(Text.count(amount, name));
        }
    }

    /**
     * The length of the last ticks, drawn like the paper strip of a heart monitor.
     */
    private static void strip(StringBuilder out, Vitals vitals) {
        double[] ticks = vitals.recentTicks();
        if (ticks.length < 20) {
            return;
        }
        double top = 60;
        for (double tick : ticks) {
            top = Math.max(top, Math.min(tick * 1.1, 400));
        }
        StringBuilder line = new StringBuilder();
        // One point per pixel is enough. The slowest tick of each group is kept, or spikes would vanish.
        int group = Math.max(1, (int) Math.ceil(ticks.length / (double) STRIP_WIDTH));
        int points = (ticks.length + group - 1) / group;
        for (int i = 0; i < points; i++) {
            double slowest = 0;
            for (int j = i * group; j < Math.min(ticks.length, (i + 1) * group); j++) {
                slowest = Math.max(slowest, ticks[j]);
            }
            double x = i * (double) STRIP_WIDTH / Math.max(1, points - 1);
            double y = STRIP_HEIGHT - Math.min(slowest, top) / top * STRIP_HEIGHT;
            line.append(String.format(Locale.ROOT, "%.1f,%.1f ", x, y));
        }
        double limit = STRIP_HEIGHT - 50 / top * STRIP_HEIGHT;
        out.append("<figure class=\"strip\">\n<svg viewBox=\"0 0 ").append(STRIP_WIDTH).append(' ').append(STRIP_HEIGHT)
                .append("\" preserveAspectRatio=\"none\" role=\"img\" aria-label=\"Length of the last ").append(ticks.length).append(" ticks\">")
                .append(String.format(Locale.ROOT, "<line x1=\"0\" x2=\"%d\" y1=\"%.1f\" y2=\"%.1f\"/>", STRIP_WIDTH, limit, limit))
                .append("<polyline points=\"").append(line.toString().strip()).append("\"/></svg>\n<figcaption>Tick length over the last ")
                .append(Text.count(Math.round(ticks.length / 20.0), "second"))
                .append(". Above the dashed line a tick takes longer than 50ms, and the server lags.</figcaption>\n</figure>\n");
    }

    private static void vitals(StringBuilder out, Vitals vitals) {
        out.append("<dl class=\"vitals\">\n");
        if (vitals.tps().length > 0) {
            vital(out, "TPS", Text.number(Math.min(20, vitals.tps()[0])), "20 is perfect");
        }
        if (vitals.msptAverage() >= 0) {
            vital(out, "Average tick", Text.millis(vitals.msptAverage()), "longest " + Text.millis(vitals.msptMax()));
        }
        long used = vitals.heapLive() >= 0 ? vitals.heapLive() : vitals.heapUsed();
        vital(out, "Memory", Text.bytes(used), "of " + Text.bytes(vitals.heapMax()) + (vitals.heapLive() >= 0 ? " after cleanup" : ""));
        if (vitals.processCpu() >= 0) {
            vital(out, "CPU", Text.percent(vitals.processCpu()), "of " + Text.count(vitals.cores(), "core"));
        }
        if (vitals.diskFree() >= 0) {
            vital(out, "Disk", Text.bytes(vitals.diskFree()), "free");
        }
        vital(out, "Players", String.valueOf(vitals.players()), "online");
        out.append("</dl>\n<p class=\"software\">").append(escape(vitals.server())).append(", Java ").append(escape(vitals.java())).append("</p>\n");
    }

    private static void vital(StringBuilder out, String name, String value, String note) {
        out.append("<div><dt>").append(name).append("</dt><dd><b>").append(escape(value)).append("</b> <span>").append(escape(note)).append("</span></dd></div>\n");
    }

    private static void findings(StringBuilder out, Diagnosis diagnosis) {
        out.append("<section>\n<h2>Findings</h2>\n");
        if (diagnosis.findings().isEmpty()) {
            out.append("<p>The doctor found nothing wrong.</p>\n");
        }
        for (Finding finding : diagnosis.findings()) {
            boolean open = finding.severity() == Severity.CRITICAL || finding.severity() == Severity.WARNING;
            out.append("<details class=\"finding ").append(finding.severity().key()).append('"').append(open ? " open" : "").append(">\n<summary><span class=\"tag\">")
                    .append(finding.severity().label()).append("</span><h3>").append(escape(finding.title())).append("</h3><span class=\"category\">")
                    .append(finding.category().label()).append("</span></summary>\n<div class=\"details\">\n<p>").append(rich(finding.explanation())).append("</p>\n");
            if (!finding.steps().isEmpty()) {
                out.append("<h4>What to do</h4>\n<ol>\n");
                finding.steps().forEach(step -> out.append("<li>").append(rich(step)).append("</li>\n"));
                out.append("</ol>\n");
            }
            if (!finding.evidence().isEmpty()) {
                out.append("<pre>");
                finding.evidence().forEach(line -> out.append(escape(line)).append('\n'));
                out.append("</pre>\n");
            }
            out.append("</div>\n</details>\n");
        }
        out.append("</section>\n");
    }

    private record Bar(String name, String note, double weight, boolean plugin) {
    }

    private static void profile(StringBuilder out, LagProfile profile) {
        List<Bar> bars = new ArrayList<>();
        profile.plugins().forEach(plugin -> bars.add(new Bar(plugin.name(), plugin.mainCause().label(), plugin.weight(), true)));
        profile.serverWork().forEach(entry -> bars.add(new Bar(entry.getKey().label(), "server", entry.getValue(), false)));
        bars.sort(Comparator.comparingDouble(Bar::weight).reversed());
        double widest = bars.getFirst().weight();
        out.append("<section>\n<h2>Where the time goes</h2>\n<p>The main thread was busy ").append(Text.percent(profile.load()))
                .append(" of the time. <span class=\"key plugin\">Plugins</span> <span class=\"key server\">The server itself</span></p>\n<table class=\"bars\">\n");
        for (Bar bar : bars.subList(0, Math.min(14, bars.size()))) {
            double millis = profile.millis(bar.weight());
            out.append("<tr class=\"").append(bar.plugin() ? "plugin" : "server").append("\"><th scope=\"row\">").append(escape(bar.name()))
                    .append("<small>").append(escape(bar.note())).append("</small></th><td class=\"bar\"><i style=\"width:")
                    .append(String.format(Locale.ROOT, "%.1f", Math.max(0.5, bar.weight() / widest * 100))).append("%\"></i></td><td>")
                    .append(Text.percent(profile.share(bar.weight()))).append("</td><td>")
                    .append(millis < 0 ? "" : Text.millis(millis) + " per tick").append("</td></tr>\n");
        }
        out.append("</table>\n</section>\n");
    }

    private static void spikes(StringBuilder out, List<Spike> spikes) {
        out.append("<section>\n<h2>Lag spikes</h2>\n<table class=\"spikes\">\n<thead><tr><th>Time</th><th>Frozen for</th><th>What was running</th></tr></thead>\n<tbody>\n");
        spikes.stream().sorted(Comparator.comparingDouble(Spike::millis).reversed()).limit(20).forEach(spike -> out.append("<tr><td>")
                .append(TIME.format(spike.time().atZone(ZoneId.systemDefault()))).append("</td><td>").append(Text.millis(spike.millis()))
                .append("</td><td>").append(escape(spike.describe())).append("</td></tr>\n"));
        out.append("</tbody>\n</table>\n</section>\n");
    }

    /**
     * Escapes text, then turns `code` and links into HTML.
     */
    private static String rich(String text) {
        String html = CODE.matcher(escape(text)).replaceAll("<code>$1</code>");
        return LINK.matcher(html).replaceAll("<a href=\"$1\">$1</a>");
    }

    static String escape(String text) {
        return Redactor.clean(text).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = HtmlReport.class.getResourceAsStream("/" + name)) {
            if (in == null) {
                throw new IOException(name + " is missing from the jar");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
