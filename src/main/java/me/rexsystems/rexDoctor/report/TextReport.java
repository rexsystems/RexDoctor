package me.rexsystems.rexDoctor.report;

import me.rexsystems.rexDoctor.diagnosis.Diagnosis;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.text.Redactor;

import java.util.Locale;

/**
 * Writes a diagnosis for a terminal.
 */
public final class TextReport {

    private static final int WIDTH = 96;

    private final boolean color;

    public TextReport(boolean color) {
        this.color = color;
    }

    public String render(Diagnosis diagnosis) {
        StringBuilder out = new StringBuilder();
        out.append('\n').append(paint("1", diagnosis.verdict() + ", " + diagnosis.score() + " of 100")).append("  ").append(diagnosis.subject()).append("\n\n");
        if (diagnosis.findings().isEmpty()) {
            out.append("The doctor found nothing wrong.\n");
        }
        for (Finding finding : diagnosis.findings()) {
            out.append(paint(code(finding.severity()), finding.severity().label().toUpperCase(Locale.ROOT))).append("  ")
                    .append(paint("1", Redactor.clean(finding.title()))).append('\n');
            wrap(out, "  ", "  ", finding.explanation());
            for (String step : finding.steps()) {
                wrap(out, "  > ", "    ", step);
            }
            for (String line : finding.evidence()) {
                out.append(paint("2", "    " + Redactor.clean(line))).append('\n');
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static void wrap(StringBuilder out, String first, String rest, String text) {
        StringBuilder line = new StringBuilder(first);
        boolean empty = true;
        for (String word : Redactor.clean(text).replace("`", "").split(" ")) {
            if (!empty && line.length() + word.length() + 1 > WIDTH) {
                out.append(line).append('\n');
                line = new StringBuilder(rest);
                empty = true;
            }
            line.append(empty ? "" : " ").append(word);
            empty = false;
        }
        out.append(line).append('\n');
    }

    private static String code(Severity severity) {
        return switch (severity) {
            case CRITICAL -> "1;31";
            case WARNING -> "1;33";
            case TIP -> "1;36";
            case INFO -> "1;37";
        };
    }

    private String paint(String code, String text) {
        return color ? "\u001B[" + code + "m" + text + "\u001B[0m" : text;
    }
}
