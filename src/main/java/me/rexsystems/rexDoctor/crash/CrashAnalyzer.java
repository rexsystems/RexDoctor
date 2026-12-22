package me.rexsystems.rexDoctor.crash;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.log.Trace;
import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.text.Text;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Explains crash reports, both Minecraft's own and the ones Java writes when it dies itself.
 */
public final class CrashAnalyzer {

    private static final Pattern NATIVE_FRAME = Pattern.compile("(?m)^# Problematic frame:\\R# (.+)$");
    private static final Pattern NATIVE_LIBRARY = Pattern.compile("\\[([^+\\]]+)\\+0x");

    private CrashAnalyzer() {
    }

    /**
     * @param fileName shown as evidence
     * @return empty when the text is not a crash report
     */
    public static Optional<Finding> analyze(String fileName, String text, PluginIndex index) {
        if (text.contains("A fatal error has been detected by the Java Runtime Environment")
                || text.contains("There is insufficient memory for the Java Runtime Environment")) {
            return Optional.of(nativeCrash(fileName, text));
        }
        return CrashReport.parse(text).map(report -> minecraftCrash(fileName, report, index));
    }

    private static Finding minecraftCrash(String fileName, CrashReport report, PluginIndex index) {
        Trace trace = Trace.parse(report.trace(), index);
        String exception = trace.shortException();
        Finding.Builder builder;
        if (exception.equals("OutOfMemoryError")) {
            builder = crash("crash-memory", "The server crashed because it ran out of memory")
                    .because("Java had no memory left and the server could not go on.")
                    .step("Raise -Xmx in the startup command if the machine has memory to spare.")
                    .step("Lower `view-distance` in `server.properties`.")
                    .step("If more memory only delays the crash, a plugin leaks. Run `/spark heapsummary` shortly before it would happen.");
        } else if (report.description().contains("Watching Server") || report.description().contains("Watchdog")) {
            builder = crash("crash-watchdog", (trace.plugin() == null ? "The server" : trace.plugin()) + " got stuck and the server was stopped")
                    .because("One tick took so long that the watchdog stopped the server." + (trace.plugin() == null ? "" : " " + trace.plugin() + " was running when it happened."))
                    .step(trace.plugin() == null ? "Look at the thread dump in the log right before the crash." : "Update " + trace.plugin() + " or remove it until its author fixes this.");
        } else if (trace.plugin() != null) {
            builder = crash("crash-plugin", trace.plugin() + " crashed the server")
                    .because("The error that stopped the server (" + exception + ") started in code from " + trace.plugin() + ".")
                    .step("Update " + trace.plugin() + ".")
                    .step("If it is up to date, remove it for now and send this crash report to its author.");
        } else {
            builder = sectionCrash(report, exception);
        }
        builder.plugin(trace.plugin())
                .evidence("File: " + fileName + (report.time().isEmpty() ? "" : " (" + report.time() + ")"))
                .evidence(report.description())
                .evidence(Text.shorten(trace.exception() + (trace.message().isEmpty() ? "" : ": " + trace.message()), 220))
                .evidence(trace.where() == null ? null : "at " + trace.where());
        report.detail("System Details", "Minecraft Version").ifPresent(version -> builder.evidence("Minecraft " + version));
        return builder.build();
    }

    /**
     * Without a plugin in the trace, the thing the server was working on is the best lead.
     */
    private static Finding.Builder sectionCrash(CrashReport report, String exception) {
        String name = exception.isEmpty() ? "an error" : exception;
        Optional<String> entity = report.detail("Entity being ticked", "Entity Type");
        if (entity.isPresent()) {
            String type = entity.get().split(" ")[0];
            Finding.Builder builder = crash("crash-entity", "A broken " + type.replace("minecraft:", "") + " crashed the server")
                    .because("The server hit " + name + " while it moved this entity. It will crash again as soon as the chunk loads, until the entity is gone.")
                    .step("Paper normally removes such entities by itself, so update Paper first.")
                    .step("Otherwise remove the entity at the position below with a tool like MCA Selector while the server is off.");
            report.detail("Entity being ticked", "Entity's Exact location").ifPresent(place -> builder.evidence("Position: " + place));
            return builder;
        }
        Optional<String> block = report.detail("Block entity being ticked", "Name");
        if (block.isPresent()) {
            String type = block.get().split(" ")[0];
            Finding.Builder builder = crash("crash-block", "A broken " + type.replace("minecraft:", "") + " crashed the server")
                    .because("The server hit " + name + " while it ran this block. It will crash again as soon as the chunk loads, until the block is gone.")
                    .step("Update Paper first.")
                    .step("Otherwise delete the chunk at the position below with a tool like MCA Selector while the server is off.");
            report.detail("Block entity being ticked", "Block location").ifPresent(place -> builder.evidence("Position: " + place));
            return builder;
        }
        return crash("crash-server", "The server crashed")
                .because("It stopped with " + name + ", and no plugin shows up in the report.")
                .step("Update Paper to the newest build of your version.")
                .step("If it happens again, start without plugins once. If the crash is gone, add them back in halves to find the one behind it.");
    }

    private static Finding nativeCrash(String fileName, String text) {
        if (text.contains("There is insufficient memory for the Java Runtime Environment")) {
            return crash("crash-native-memory", "The machine ran out of memory for Java")
                    .because("Java asked the system for memory and did not get it. -Xmx is set too high for this machine. Java also needs memory outside of -Xmx, about 1 to 2 GB for a Minecraft server.")
                    .step("Lower -Xmx so that at least 1.5 GB stay free for Java itself and the system.")
                    .evidence("File: " + fileName)
                    .build();
        }
        Matcher frame = NATIVE_FRAME.matcher(text);
        String where = frame.find() ? frame.group(1).strip() : "";
        Matcher library = NATIVE_LIBRARY.matcher(where);
        String name = library.find() ? library.group(1) : "";
        boolean java = List.of("libjvm.so", "jvm.dll", "libc.so.6", "").contains(name);
        return crash("crash-native", "Java itself crashed")
                .because(java
                        ? "This is not a normal plugin error. The usual reasons are a bug in this Java version or broken memory in the machine."
                        : "The crash happened inside `" + name + "`, a native library. A plugin or an agent in the startup command brought it along.")
                .step("Update Java to the newest release of the same version.")
                .step(java ? "If it keeps happening at random places, test the machine's memory or ask your host to move the server."
                        : "Find out which plugin uses `" + name + "` and update it.")
                .evidence("File: " + fileName)
                .evidence(where)
                .build();
    }

    private static Finding.Builder crash(String id, String title) {
        return Finding.of(id, Severity.CRITICAL, Category.CRASH, title);
    }
}
