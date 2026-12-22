package me.rexsystems.rexDoctor.log;

import java.util.List;

/**
 * One log message with the lines that belong to it, such as a stack trace.
 */
public record LogEntry(String time, String thread, Level level, String message, List<String> details) {

    public enum Level {
        INFO, WARN, ERROR;

        static Level of(String name) {
            return switch (name) {
                case "WARN", "WARNING" -> WARN;
                case "ERROR", "FATAL", "SEVERE" -> ERROR;
                default -> INFO;
            };
        }
    }

    public boolean isProblem() {
        return level != Level.INFO;
    }

    /**
     * The message and the start of its details. Traces can be thousands of lines long, and what matters is near the top.
     */
    public String text() {
        if (details.isEmpty()) {
            return message;
        }
        return message + "\n" + String.join("\n", details.subList(0, Math.min(80, details.size())));
    }
}
