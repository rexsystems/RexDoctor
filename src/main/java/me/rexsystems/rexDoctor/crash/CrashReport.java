package me.rexsystems.rexDoctor.crash;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A file from the crash-reports folder.
 *
 * @param sections "Entity being ticked" and so on, each with its details
 */
public record CrashReport(String time, String description, List<String> trace, Map<String, Map<String, String>> sections) {

    private static final Pattern SECTION = Pattern.compile("^-- (.+) --$");
    private static final Pattern DETAIL = Pattern.compile("^\\t([^\\t:][^:]*): ?(.*)$");

    public static Optional<CrashReport> parse(String text) {
        if (!text.contains("---- Minecraft Crash Report ----")) {
            return Optional.empty();
        }
        String time = "";
        String description = "";
        List<String> trace = new ArrayList<>();
        Map<String, Map<String, String>> sections = new LinkedHashMap<>();
        Map<String, String> section = null;
        for (String line : text.split("\\R")) {
            Matcher header = SECTION.matcher(line.strip());
            if (header.matches()) {
                section = sections.computeIfAbsent(header.group(1), key -> new LinkedHashMap<>());
            } else if (section != null) {
                Matcher detail = DETAIL.matcher(line);
                if (detail.matches()) {
                    section.putIfAbsent(detail.group(1).strip(), detail.group(2).strip());
                }
            } else if (line.startsWith("Time: ")) {
                time = line.substring(6).strip();
            } else if (line.startsWith("Description: ")) {
                description = line.substring(13).strip();
            } else if (line.startsWith("A detailed walkthrough")) {
                section = new LinkedHashMap<>();
            } else if (!description.isEmpty() && !line.isBlank()) {
                trace.add(line);
            }
        }
        return Optional.of(new CrashReport(time, description, trace, sections));
    }

    public Optional<String> detail(String section, String key) {
        return Optional.ofNullable(sections.getOrDefault(section, Map.of()).get(key)).filter(value -> !value.isBlank());
    }
}
