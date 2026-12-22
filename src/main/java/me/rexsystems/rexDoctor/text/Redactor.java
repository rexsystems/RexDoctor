package me.rexsystems.rexDoctor.text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Takes private data out of log lines, so a report can be shown to someone else.
 */
public final class Redactor {

    private static final Pattern IPV4 = Pattern.compile("(?<![\\w.])(?:\\d{1,3}\\.){3}\\d{1,3}(?![\\w.]|-)");
    private static final Pattern IPV6 = Pattern.compile("(?<![\\w:.])(?:[0-9a-fA-F]{1,4}:){4,7}[0-9a-fA-F]{1,4}(?![\\w:])");
    private static final Pattern WEBHOOK = Pattern.compile("(discord(?:app)?\\.com/api/webhooks/)\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_LOGIN = Pattern.compile("(://)[^/\\s:@]+:[^/\\s@]+@");
    private static final Pattern SECRET = Pattern.compile(
            "((?:password|passwd|pwd|secret|token|api[-_]?key)[\"']?\\s*[=:]\\s*[\"']?)(?!(?:YES|NO)\\b)[^\\s\"',;&]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOGIN_COMMAND = Pattern.compile(
            "(command: /(?:login|l|register|reg|changepassword|changepw|unregister|premium|2fa|email)\\s).+", Pattern.CASE_INSENSITIVE);

    private Redactor() {
    }

    public static String clean(String line) {
        if (line == null || line.isEmpty()) {
            return "";
        }
        String text = LOGIN_COMMAND.matcher(line).replaceAll("$1<hidden>");
        text = WEBHOOK.matcher(text).replaceAll("$1<hidden>");
        text = URL_LOGIN.matcher(text).replaceAll("$1<hidden>@");
        text = SECRET.matcher(text).replaceAll("$1<hidden>");
        text = IPV6.matcher(text).replaceAll("<ip>");
        Matcher matcher = IPV4.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String found = matcher.group();
            boolean harmless = found.startsWith("127.") || found.equals("0.0.0.0");
            matcher.appendReplacement(out, harmless ? found : "<ip>");
        }
        return matcher.appendTail(out).toString();
    }
}
