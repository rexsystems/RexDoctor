package me.rexsystems.rexDoctor.command;

import me.rexsystems.rexDoctor.RexDoctor;
import me.rexsystems.rexDoctor.config.Messages;
import me.rexsystems.rexDoctor.diagnosis.Diagnosis;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.monitor.SpikeWatcher;
import me.rexsystems.rexDoctor.profile.LagProfile;
import me.rexsystems.rexDoctor.profile.ServerWork;
import me.rexsystems.rexDoctor.profile.Spike;
import me.rexsystems.rexDoctor.spark.SparkLink;
import me.rexsystems.rexDoctor.text.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class DoctorCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("checkup", "lag", "spikes", "logs", "crash", "spark", "list", "show", "help", "reload");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
    private static final int LAG_LINES = 8;
    private static final int SPIKE_LINES = 10;

    private final RexDoctor plugin;
    private volatile Diagnosis last;

    public DoctorCommand(RexDoctor plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(RexDoctor.USE)) {
            messages().send(sender, "no-permission");
            return true;
        }
        String sub = args.length == 0 ? "checkup" : args[0].toLowerCase(Locale.ROOT);
        String argument = args.length < 2 ? "" : args[1];
        switch (sub) {
            case "checkup" -> checkup(sender);
            case "lag" -> lag(sender, argument);
            case "spikes" -> spikes(sender);
            case "logs" -> examine(sender, "reading-logs", () -> present(sender, plugin.getDoctor().logs(), false));
            case "crash" -> examine(sender, "reading-crashes", () -> present(sender, plugin.getDoctor().crashes(), false));
            case "spark" -> spark(sender, argument);
            case "list" -> list(sender, number(argument, 1));
            case "show" -> show(sender, number(argument, 1));
            case "reload" -> reload(sender);
            default -> messages().sendLines(sender, "help");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(RexDoctor.USE)) {
            return List.of();
        }
        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            return SUBCOMMANDS.stream()
                    .filter(name -> name.startsWith(typed))
                    .filter(name -> !name.equals("reload") || sender.hasPermission(RexDoctor.RELOAD))
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("lag")) {
            return List.of("10", "30", "60");
        }
        return List.of();
    }

    private Messages messages() {
        return plugin.getMessages();
    }

    private void examine(CommandSender sender, String startMessage, RexDoctor.Examination examination, String... values) {
        // The start message has to come first, and it must not appear when the doctor is busy.
        boolean started = plugin.examine(() -> {
            messages().send(sender, startMessage, values);
            try {
                examination.run();
            } catch (InterruptedException ex) {
                throw ex;
            } catch (Exception ex) {
                messages().send(sender, "failed", "reason", ex.getMessage() == null ? ex.toString() : ex.getMessage());
                if (!(ex instanceof IOException)) {
                    throw ex;
                }
            }
        });
        if (!started) {
            messages().send(sender, "busy");
        }
    }

    private void checkup(CommandSender sender) {
        examine(sender, "checkup-start",
                () -> present(sender, plugin.getDoctor().full(plugin.getTicks(), plugin.getSpikes()), true),
                "seconds", String.valueOf(plugin.getConfigManager().profileSeconds()));
    }

    private void spark(CommandSender sender, String link) {
        Optional<String> code = SparkLink.code(link);
        if (code.isEmpty()) {
            messages().send(sender, "spark-usage");
            return;
        }
        examine(sender, "spark-start", () -> {
            Diagnosis diagnosis = plugin.getDoctor().spark(SparkLink.download(code.get()));
            sendProfile(sender, diagnosis.profile());
            present(sender, diagnosis, true);
        });
    }

    private void lag(CommandSender sender, String argument) {
        int seconds = Math.clamp(number(argument, 10), 5, 120);
        examine(sender, "lag-start", () -> sendProfile(sender, plugin.getDoctor().profile(seconds, plugin.getTicks())),
                "seconds", String.valueOf(seconds));
    }

    private void sendProfile(CommandSender sender, LagProfile profile) {
        if (profile.isEmpty()) {
            messages().send(sender, "lag-idle");
            return;
        }
        messages().send(sender, "lag-header", "load", Text.percent(profile.load()));
        record Line(String key, String name, String detail, double weight) {
        }
        List<Line> lines = new ArrayList<>();
        profile.plugins().forEach(entry -> lines.add(new Line("lag-plugin", entry.name(), entry.mainCause().label(), entry.weight())));
        for (Map.Entry<ServerWork, Double> entry : profile.serverWork()) {
            lines.add(new Line("lag-server", entry.getKey().label(), entry.getKey().explanation(), entry.getValue()));
        }
        lines.sort(Comparator.comparingDouble(Line::weight).reversed());
        for (Line line : lines.subList(0, Math.min(LAG_LINES, lines.size()))) {
            double millis = profile.millis(line.weight());
            messages().send(sender, line.key(),
                    "name", line.name(),
                    "detail", line.detail(),
                    "share", Text.percent(profile.share(line.weight())),
                    "millis", millis < 0 ? "?" : Text.millis(millis));
        }
    }

    private void spikes(CommandSender sender) {
        SpikeWatcher watcher = plugin.getSpikes();
        if (watcher == null) {
            messages().send(sender, "spikes-off");
            return;
        }
        List<Spike> spikes = watcher.spikes();
        if (spikes.isEmpty()) {
            messages().send(sender, "spikes-none", "millis", String.valueOf(plugin.getConfigManager().spikeMillis()));
            return;
        }
        messages().send(sender, "spikes-header", "amount", String.valueOf(spikes.size()));
        for (Spike spike : spikes.subList(0, Math.min(SPIKE_LINES, spikes.size()))) {
            messages().send(sender, "spikes-line",
                    "time", TIME.format(spike.time().atZone(ZoneId.systemDefault())),
                    "length", Text.millis(spike.millis()),
                    "reason", spike.describe());
        }
    }

    private void present(CommandSender sender, Diagnosis diagnosis, boolean withReport) {
        last = diagnosis;
        if (withReport) {
            messages().send(sender, "result",
                    "verdict", diagnosis.verdict(),
                    "score", String.valueOf(diagnosis.score()),
                    "critical", String.valueOf(diagnosis.count(Severity.CRITICAL)),
                    "warnings", String.valueOf(diagnosis.count(Severity.WARNING)),
                    "tips", String.valueOf(diagnosis.count(Severity.TIP)));
        }
        list(sender, 1);
        if (withReport && plugin.getConfigManager().reportsEnabled()) {
            try {
                messages().send(sender, "report", "file", plugin.getDoctor().saveReport(diagnosis));
            } catch (IOException ex) {
                messages().send(sender, "failed", "reason", "The report could not be saved: " + ex.getMessage());
            }
        }
    }

    private void list(CommandSender sender, int page) {
        Diagnosis diagnosis = last;
        if (diagnosis == null) {
            messages().send(sender, "no-checkup");
            return;
        }
        List<Finding> findings = diagnosis.findings();
        if (findings.isEmpty()) {
            messages().send(sender, "nothing-found");
            return;
        }
        int size = plugin.getConfigManager().findingsPerPage();
        int pages = (findings.size() + size - 1) / size;
        int shown = Math.clamp(page, 1, pages);
        int from = (shown - 1) * size;
        for (int i = from; i < Math.min(findings.size(), from + size); i++) {
            Finding finding = findings.get(i);
            Component line = messages().line("finding-" + finding.severity().key(),
                    "number", String.valueOf(i + 1), "title", finding.title(), "category", finding.category().label());
            sender.sendMessage(line
                    .hoverEvent(HoverEvent.showText(messages().line("finding-hover", "explanation", finding.explanation())))
                    .clickEvent(ClickEvent.runCommand("/rexdoctor show " + (i + 1))));
        }
        if (shown < pages) {
            sender.sendMessage(messages().line("next-page", "page", String.valueOf(shown), "pages", String.valueOf(pages), "next", String.valueOf(shown + 1))
                    .clickEvent(ClickEvent.runCommand("/rexdoctor list " + (shown + 1))));
        }
    }

    private void show(CommandSender sender, int number) {
        Diagnosis diagnosis = last;
        if (diagnosis == null) {
            messages().send(sender, "no-checkup");
            return;
        }
        if (number < 1 || number > diagnosis.findings().size()) {
            messages().send(sender, "no-such-finding", "number", String.valueOf(number));
            return;
        }
        Finding finding = diagnosis.findings().get(number - 1);
        messages().send(sender, "finding-" + finding.severity().key(),
                "number", String.valueOf(number), "title", finding.title(), "category", finding.category().label());
        messages().send(sender, "show-explanation", "text", finding.explanation());
        for (String step : finding.steps()) {
            messages().send(sender, "show-step", "text", step);
        }
        for (String line : finding.evidence()) {
            messages().send(sender, "show-evidence", "text", line);
        }
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission(RexDoctor.RELOAD)) {
            messages().send(sender, "no-permission");
            return;
        }
        plugin.reloadPlugin();
        messages().send(sender, "reloaded");
    }

    private static int number(String text, int fallback) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
