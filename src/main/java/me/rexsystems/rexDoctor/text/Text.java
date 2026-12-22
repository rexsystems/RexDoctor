package me.rexsystems.rexDoctor.text;

import java.util.Locale;

public final class Text {

    private Text() {
    }

    /**
     * A number without pointless decimals: 20 rather than 20.0, but 7.5 stays 7.5.
     */
    public static String number(double value) {
        String text = String.format(Locale.ROOT, "%.1f", value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    public static String percent(double share) {
        double value = share * 100;
        return value > 0 && value < 1 ? "<1%" : Math.round(value) + "%";
    }

    public static String millis(double millis) {
        return millis >= 1000 ? number(millis / 1000) + "s" : (millis < 10 ? number(millis) : String.valueOf(Math.round(millis))) + "ms";
    }

    public static String bytes(long bytes) {
        double mib = bytes / 1048576.0;
        return mib >= 1024 ? number(mib / 1024) + " GB" : Math.round(mib) + " MB";
    }

    public static String count(long amount, String singular) {
        return String.format(Locale.ROOT, "%,d %s%s", amount, singular, amount == 1 ? "" : "s");
    }

    public static String shorten(String text, int max) {
        return text.length() <= max ? text : text.substring(0, Math.max(0, max - 3)) + "...";
    }

    /**
     * The class name without its package.
     */
    public static String simpleName(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }
}
