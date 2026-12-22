package me.rexsystems.rexDoctor.log;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits log text into entries. Understands the log file format and the shorter one people copy from the console.
 */
public final class LogParser {

    private static final Pattern FILE = Pattern.compile("^\\[(\\d{2}:\\d{2}:\\d{2})] \\[(.+?)/([A-Z]+)]: ?(.*)$");
    private static final Pattern CONSOLE = Pattern.compile("^\\[(\\d{2}:\\d{2}:\\d{2}) ([A-Z]+)]: ?(.*)$");
    private static final Pattern COLOR = Pattern.compile("\u001B\\[[0-9;]*[A-Za-z]|§[0-9a-fk-orxA-FK-ORX]");
    private static final int MAX_DETAILS = 400;

    private LogParser() {
    }

    public static List<LogEntry> parse(String text) {
        List<LogEntry> entries = new ArrayList<>();
        List<String> details = null;
        for (String raw : text.split("\\R")) {
            String line = raw.indexOf('\u001B') >= 0 || raw.indexOf('§') >= 0 ? COLOR.matcher(raw).replaceAll("") : raw;
            Matcher file = FILE.matcher(line);
            if (file.matches()) {
                details = new ArrayList<>();
                entries.add(new LogEntry(file.group(1), file.group(2), LogEntry.Level.of(file.group(3)), file.group(4), details));
                continue;
            }
            Matcher console = CONSOLE.matcher(line);
            if (console.matches()) {
                details = new ArrayList<>();
                entries.add(new LogEntry(console.group(1), "", LogEntry.Level.of(console.group(2)), console.group(3), details));
                continue;
            }
            if (details != null && details.size() < MAX_DETAILS && !line.isBlank()) {
                details.add(line);
            }
        }
        return entries;
    }
}
