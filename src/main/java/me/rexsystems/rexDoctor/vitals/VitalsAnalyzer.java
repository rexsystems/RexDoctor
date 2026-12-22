package me.rexsystems.rexDoctor.vitals;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * Judges tick times, memory, CPU, disk and startup flags.
 */
public final class VitalsAnalyzer {

    private static final long GB = 1L << 30;
    private static final String FLAGS_GENERATOR = "Paper has a generator: https://docs.papermc.io/misc/tools/start-script-gen";

    private VitalsAnalyzer() {
    }

    public static List<Finding> analyze(Vitals vitals) {
        List<Finding> findings = new ArrayList<>();
        ticks(vitals, findings);
        memory(vitals, findings);
        flags(vitals.jvmArguments(), findings);
        machine(vitals, findings);
        return findings;
    }

    private static void ticks(Vitals vitals, List<Finding> findings) {
        double mspt = vitals.msptAverage();
        if (mspt >= 50) {
            findings.add(Finding.of("tps-low", Severity.CRITICAL, Category.LAG, "The server cannot keep 20 TPS")
                    .because("An average tick takes " + Text.millis(mspt) + ", but there are only 50ms for each. Everything in the game runs in slow motion.")
                    .step("Work through the other lag findings from top to bottom. They show where the time goes.")
                    .build());
        } else if (mspt >= 40) {
            findings.add(Finding.of("tps-close", Severity.WARNING, Category.LAG, "The server is close to its limit")
                    .because("An average tick takes " + Text.millis(mspt) + " of the 50ms it may use. A few more players or one big farm will drop the TPS.")
                    .step("Work through the other lag findings before the server gets fuller.")
                    .build());
        } else if (mspt >= 0 && vitals.msptHigh() >= 50) {
            findings.add(Finding.of("tps-uneven", Severity.TIP, Category.LAG, "Some ticks take too long")
                    .because("The average of " + Text.millis(mspt) + " is fine, but one in twenty ticks needs " + Text.millis(vitals.msptHigh()) + " or more. Players notice it as short stutters.")
                    .step("Look at `/doctor spikes`. It records what was running during the worst ones.")
                    .build());
        }
    }

    private static void memory(Vitals vitals, List<Finding> findings) {
        double live = vitals.heapLive() < 0 ? 0 : (double) vitals.heapLive() / vitals.heapMax();
        if (live >= 0.85) {
            findings.add(Finding.of("memory-full", live >= 0.95 ? Severity.CRITICAL : Severity.WARNING, Category.HARDWARE, "Memory is almost full")
                    .because("Even right after a cleanup, " + Text.percent(live) + " of the " + Text.bytes(vitals.heapMax()) + " are in use. Java has to clean up all the time, and the next step is a crash.")
                    .step("Raise -Xmx if the machine has memory to spare.")
                    .step("Lower `view-distance` in `server.properties`. Loaded chunks use most of the memory.")
                    .step("If memory climbs for hours without more players, a plugin leaks. Run `/spark heapsummary` to see what fills it.")
                    .build());
        } else if (vitals.heapMax() < 2 * GB) {
            findings.add(Finding.of("memory-small", Severity.TIP, Category.HARDWARE, "The server has only " + Text.bytes(vitals.heapMax()) + " of memory")
                    .because("That is enough for a few players on a small world. With plugins or exploring players it runs out quickly.")
                    .step("Give a survival server 4 GB or more with -Xms and -Xmx.")
                    .build());
        }
        if (vitals.gcPauseShare() >= 0.05) {
            findings.add(Finding.of("gc-pauses", Severity.WARNING, Category.HARDWARE, "Java spends " + Text.percent(vitals.gcPauseShare()) + " of the time cleaning up memory")
                    .because("The server stands still during these cleanups. Below 1% would be normal.")
                    .step("Use Aikar's flags or ZGC in the startup command. " + FLAGS_GENERATOR)
                    .step("Raise -Xmx if the machine has memory to spare.")
                    .build());
        }
        long total = vitals.memoryTotal();
        if (total > 0 && vitals.heapMax() > total * 0.9) {
            findings.add(Finding.of("memory-overcommitted", Severity.WARNING, Category.HARDWARE, "-Xmx leaves no memory for the rest")
                    .because("Java may use " + Text.bytes(vitals.heapMax()) + " for the game, but the machine has " + Text.bytes(total)
                            + ". Java needs memory on top of -Xmx. When it runs out, the system kills the server without any crash report.")
                    .step("Set -Xmx at least 1.5 GB below what the machine or your hosting plan offers.")
                    .build());
        }
    }

    private static void flags(List<String> arguments, List<Finding> findings) {
        if (arguments.isEmpty()) {
            return;
        }
        String max = last(arguments, "-Xmx");
        String min = last(arguments, "-Xms");
        boolean percentage = arguments.stream().anyMatch(flag -> flag.startsWith("-XX:MaxRAMPercentage"));
        if (max == null && !percentage) {
            findings.add(Finding.of("no-xmx", Severity.WARNING, Category.HARDWARE, "The server starts without a memory setting")
                    .because("There is no -Xmx in the startup command, so Java takes a quarter of the machine's memory and never more.")
                    .step("Add -Xms and -Xmx with the same value, for example `-Xms6G -Xmx6G`.")
                    .build());
            return;
        }
        boolean zgc = arguments.contains("-XX:+UseZGC");
        boolean shenandoah = arguments.contains("-XX:+UseShenandoahGC");
        boolean tuned = arguments.stream().anyMatch(flag -> flag.startsWith("-XX:G1NewSizePercent"));
        if (!zgc && !shenandoah && !tuned) {
            findings.add(Finding.of("default-flags", Severity.TIP, Category.HARDWARE, "The startup flags are Java's defaults")
                    .because("Java's defaults are not made for Minecraft, which creates a lot of short-lived objects. Tuned flags make memory cleanups shorter.")
                    .step("Add Aikar's flags to the startup command. " + FLAGS_GENERATOR)
                    .build());
        } else if (min != null && max != null && !min.substring(4).equalsIgnoreCase(max.substring(4))) {
            findings.add(Finding.of("xms-differs", Severity.TIP, Category.HARDWARE, "-Xms and -Xmx are different")
                    .because("The memory grows while people play, and every growth step costs a pause. Tuned flags expect both values to be equal.")
                    .step("Set both to the same value.")
                    .evidence(min + " " + max)
                    .build());
        }
    }

    private static void machine(Vitals vitals, List<Finding> findings) {
        if (vitals.diskFree() >= 0) {
            double free = vitals.diskTotal() <= 0 ? 1 : (double) vitals.diskFree() / vitals.diskTotal();
            if (vitals.diskFree() < GB) {
                findings.add(Finding.of("disk-almost-full", Severity.CRITICAL, Category.HARDWARE, "Only " + Text.bytes(vitals.diskFree()) + " of disk space left")
                        .because("When the disk is full, the server cannot save. Worlds and player data get damaged.")
                        .step("Free up space now. Old backups and `logs/` are the usual suspects.")
                        .build());
            } else if (vitals.diskFree() < 5 * GB && free < 0.1) {
                findings.add(Finding.of("disk-low", Severity.WARNING, Category.HARDWARE, "Disk space is running low")
                        .because("There are " + Text.bytes(vitals.diskFree()) + " left. Worlds only ever grow, and a full disk damages them.")
                        .step("Delete old backups and logs, or get more space.")
                        .build());
            }
        }
        if (vitals.systemCpu() >= 0.9 && vitals.processCpu() >= 0 && vitals.processCpu() < 0.5) {
            findings.add(Finding.of("noisy-machine", Severity.WARNING, Category.HARDWARE, "Something else uses the CPU")
                    .because("The machine is " + Text.percent(vitals.systemCpu()) + " busy, but this server only uses " + Text.percent(vitals.processCpu()) + " of it.")
                    .step("Check what else runs there. On shared hosting, other customers may take your share, so ask your host.")
                    .build());
        }
        if (vitals.cores() == 1) {
            findings.add(Finding.of("one-core", Severity.TIP, Category.HARDWARE, "The server has a single CPU core")
                    .because("Chunk loading, networking and memory cleanup normally run next to the game. With one core they all take time away from it.")
                    .step("Two cores are a big step up, more than four rarely matter.")
                    .build());
        }
    }

    /** Java uses the last one when a flag appears twice. */
    private static String last(List<String> arguments, String prefix) {
        String found = null;
        for (String argument : arguments) {
            if (argument.startsWith(prefix)) {
                found = argument;
            }
        }
        return found;
    }
}
