package me.rexsystems.rexDoctor.log;

import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.profile.Frame;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A stack trace read back from text.
 *
 * @param exception the last "Caused by", because that is where the real problem is
 * @param message   the text after the exception, may be empty
 * @param plugin    the plugin closest to the problem, or null
 * @param where     the plugin method closest to the problem, or null
 */
public record Trace(String exception, String message, List<Frame> frames, String plugin, String where) {

    // at Foo-1.0.jar//me.foo.Bar.baz(Bar.java:12) ~[Foo-1.0.jar:?]
    private static final Pattern FRAME = Pattern.compile(
            "^\\s*(?:at\\s+)?(?:([^\\s/]+\\.jar)//?|(?:[\\w.]+(?:@[\\w.+-]+)?/)|app//)?([\\w$.<>/]+)\\.([\\w$<>]+)\\(([^)]*)\\)(?:\\s+~?\\[([^\\]:]+)[^\\]]*])?.*$");
    private static final Pattern EXCEPTION = Pattern.compile(
            "^\\s*(?:Caused by: |Exception in thread \"[^\"]*\" )?((?:[a-zA-Z_$][\\w$]*\\.)+[A-Z][\\w$]*(?:Exception|Error|Throwable|Failure|Death)[\\w$]*)(?:: ?(.*))?$");

    static final Trace NONE = new Trace("", "", List.of(), null, null);

    public boolean isEmpty() {
        return exception.isEmpty() && frames.isEmpty();
    }

    public String shortException() {
        return exception.substring(exception.lastIndexOf('.') + 1);
    }

    public static Trace parse(List<String> lines, PluginIndex index) {
        String exception = "";
        String message = "";
        List<Frame> frames = new ArrayList<>();
        String plugin = null;
        String where = null;
        for (String line : lines) {
            Matcher thrown = EXCEPTION.matcher(line);
            if (thrown.matches()) {
                exception = thrown.group(1);
                message = thrown.group(2) == null ? "" : thrown.group(2).strip();
                if (line.stripLeading().startsWith("Caused by:")) {
                    // Start over at the deeper cause, but keep the plugin found so far in case the cause has none.
                    frames = new ArrayList<>();
                    String deeper = firstPlugin(lines.subList(lines.indexOf(line) + 1, lines.size()), index);
                    if (deeper != null) {
                        plugin = null;
                        where = null;
                    }
                }
                continue;
            }
            Matcher frame = FRAME.matcher(line);
            if (!frame.matches()) {
                continue;
            }
            Frame parsed = new Frame(frame.group(2), frame.group(3));
            frames.add(parsed);
            if (plugin == null) {
                plugin = pluginOf(frame, index);
                where = plugin == null ? null : parsed.toString();
            }
        }
        return new Trace(exception, message, frames, plugin, where);
    }

    private static String firstPlugin(List<String> lines, PluginIndex index) {
        for (String line : lines) {
            Matcher frame = FRAME.matcher(line);
            if (frame.matches()) {
                String plugin = pluginOf(frame, index);
                if (plugin != null) {
                    return plugin;
                }
            }
        }
        return null;
    }

    private static String pluginOf(Matcher frame, PluginIndex index) {
        for (int group : new int[]{1, 5}) {
            if (frame.group(group) != null) {
                String plugin = index.pluginOfJar(frame.group(group));
                if (plugin != null) {
                    return plugin;
                }
            }
        }
        return index.pluginOf(frame.group(2));
    }
}
