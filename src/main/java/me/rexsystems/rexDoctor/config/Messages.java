package me.rexsystems.rexDoctor.config;

import me.rexsystems.rexDoctor.text.Redactor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the templates in config.yml into chat messages. Templates may use MiniMessage, legacy color
 * codes and hex colors. Inserted values are always shown as plain text.
 */
public final class Messages {

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Pattern HEX = Pattern.compile("&?(?<![<:/])#([A-Fa-f0-9]{6})");
    private static final Pattern LEGACY = Pattern.compile("[&§]([0-9a-fk-orA-FK-OR])");
    private static final Pattern CODE = Pattern.compile("`([^`]+)`");
    private static final String LEGACY_CODES = "0123456789abcdefklmnor";
    private static final String[] LEGACY_TAGS = {
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray", "dark_gray", "blue",
            "green", "aqua", "red", "light_purple", "yellow", "white",
            "obfuscated", "bold", "strikethrough", "underlined", "italic", "reset"};

    private final ConfigManager config;

    public Messages(ConfigManager config) {
        this.config = config;
    }

    public void send(CommandSender sender, String path, String... values) {
        String template = config.message(path);
        if (!template.isBlank()) {
            sender.sendMessage(render(template, values));
        }
    }

    public Component line(String path, String... values) {
        return render(config.message(path), values);
    }

    public void sendLines(CommandSender sender, String path) {
        for (String line : config.messageLines(path)) {
            sender.sendMessage(render(line));
        }
    }

    public void broadcast(String permission, String path, String... values) {
        String template = config.message(path);
        if (template.isBlank()) {
            return;
        }
        Component message = render(template, values);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission(permission)) {
                player.sendMessage(message);
            }
        }
    }

    /**
     * @param values placeholder names and their values, in turns
     */
    static Component render(String template, String... values) {
        String text = normalize(template);
        for (int i = 0; i + 1 < values.length; i += 2) {
            text = text.replace("{" + values[i] + "}", value(values[i + 1]));
        }
        return MINI.deserialize(text);
    }

    /**
     * Makes a value safe to insert, and shows `code` in white so settings stand out.
     */
    private static String value(String raw) {
        String safe = MINI.escapeTags(Redactor.clean(raw).replace('§', ' '));
        return CODE.matcher(safe).replaceAll("<white>$1</white>");
    }

    static String normalize(String template) {
        String text = HEX.matcher(template).replaceAll("<#$1>");
        Matcher legacy = LEGACY.matcher(text);
        StringBuilder out = new StringBuilder();
        while (legacy.find()) {
            int code = LEGACY_CODES.indexOf(Character.toLowerCase(legacy.group(1).charAt(0)));
            legacy.appendReplacement(out, "<" + LEGACY_TAGS[code] + ">");
        }
        return legacy.appendTail(out).toString();
    }
}
