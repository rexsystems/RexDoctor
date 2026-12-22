package me.rexsystems.rexDoctor.files;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.files.ServerFiles.Setting;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Looks for settings that cost performance or leave the door open. Settings that only change the
 * way the game plays are none of the doctor's business.
 */
public final class SettingsAnalyzer {

    private SettingsAnalyzer() {
    }

    /**
     * @param hasLogin whether a plugin with /register and /login is installed
     */
    public static List<Finding> analyze(ServerFiles files, boolean hasLogin) {
        List<Finding> findings = new ArrayList<>();
        distances(files, findings);
        spawning(files, findings);
        world(files, findings);
        logins(files, hasLogin, findings);
        remoteConsole(files, findings);
        restart(files, findings);
        return findings;
    }

    private static void distances(ServerFiles files, List<Finding> findings) {
        // A world setting of "default" means server.properties decides.
        Setting view = number(files.moved(ServerFiles.WORLD, "chunks.view-distance", "spigot.yml", "world-settings.default.view-distance"))
                .or(() -> files.property("view-distance")).orElse(null);
        Setting simulation = number(files.moved(ServerFiles.WORLD, "chunks.simulation-distance", "spigot.yml", "world-settings.default.simulation-distance"))
                .or(() -> files.property("simulation-distance")).orElse(null);
        if (simulation != null && simulation.asInt(0) > 8) {
            int distance = simulation.asInt(0);
            findings.add(Finding.of("simulation-distance", distance > 10 ? Severity.WARNING : Severity.TIP, Category.SETTINGS, "Simulation distance is " + distance)
                    .because("The server runs mobs, crops and redstone in " + square(distance) + " chunks around every player. At 6 it would be " + square(6) + ". No other setting makes a bigger difference for lag.")
                    .step("Set " + simulation.where() + " to 6. Players still see as far as before, because that is the view distance.")
                    .build());
        }
        if (view != null && view.asInt(0) > 12) {
            int distance = view.asInt(0);
            findings.add(Finding.of("view-distance", distance > 16 ? Severity.WARNING : Severity.TIP, Category.SETTINGS, "View distance is " + distance)
                    .because("Each player keeps up to " + square(distance) + " chunks in memory. At 10 it would be " + square(10) + ".")
                    .step("Set " + view.where() + " to 10 or lower.")
                    .build());
        }
    }

    private static int square(int distance) {
        return (2 * distance + 1) * (2 * distance + 1);
    }

    private static Optional<Setting> number(Optional<Setting> setting) {
        return setting.filter(value -> value.asInt(-1) > 0);
    }

    private static void spawning(ServerFiles files, List<Finding> findings) {
        number(files.moved(ServerFiles.WORLD, "entities.spawning.spawn-limits.monster", "bukkit.yml", "spawn-limits.monsters"))
                .filter(limit -> limit.asInt(0) > 70)
                .ifPresent(limit -> findings.add(Finding.of("monster-limit", Severity.TIP, Category.SETTINGS, "The monster limit is higher than normal")
                        .because("Up to " + limit.value() + " monsters can spawn around each player. Vanilla uses 70, and many survival servers run well with 30 to 50.")
                        .step("Lower " + limit.where() + ".")
                        .build()));
        files.yaml(ServerFiles.WORLD, "entities.spawning.per-player-mob-spawns")
                .filter(setting -> setting.value().equalsIgnoreCase("false"))
                .ifPresent(setting -> findings.add(Finding.of("shared-mob-spawns", Severity.TIP, Category.SETTINGS, "Mobs are not shared fairly between players")
                        .because("One player with a big farm can use up the mob limit of the whole server. Everybody else sees empty caves.")
                        .step("Set " + setting.where() + " to `true`.")
                        .build()));
    }

    private static void world(ServerFiles files, List<Finding> findings) {
        files.yaml(ServerFiles.WORLD, "misc.redstone-implementation")
                .filter(setting -> setting.value().equalsIgnoreCase("VANILLA"))
                .ifPresent(setting -> findings.add(Finding.of("slow-redstone", Severity.TIP, Category.SETTINGS, "Redstone runs on the slow vanilla code")
                        .because("Paper includes a much faster version called Alternate Current. Almost every build works the same with it. Only machines that depend on the exact update order can behave differently.")
                        .step("Set " + setting.where() + " to `ALTERNATE_CURRENT`.")
                        .build()));
        files.moved(ServerFiles.WORLD, "collisions.max-entity-collisions", "spigot.yml", "world-settings.default.max-entity-collisions")
                .filter(setting -> setting.asInt(0) > 8)
                .ifPresent(setting -> findings.add(Finding.of("collisions", Severity.TIP, Category.SETTINGS, "Mobs may push many others at once")
                        .because("Each mob handles up to " + setting.value() + " collisions per tick. The default is 8, and 2 is enough for the game to feel normal.")
                        .step("Lower " + setting.where() + ".")
                        .build()));
    }

    private static void logins(ServerFiles files, boolean hasLogin, List<Finding> findings) {
        Setting online = files.property("online-mode").orElse(null);
        if (online == null) {
            return;
        }
        boolean velocity = files.yaml(ServerFiles.GLOBAL, "proxies.velocity.enabled").map(Setting::isTrue).orElse(false);
        boolean bungee = files.moved(ServerFiles.GLOBAL, "proxies.bungee-cord.enabled", "spigot.yml", "settings.bungeecord").map(Setting::isTrue).orElse(false);
        if (velocity || bungee) {
            if (online.isTrue()) {
                findings.add(Finding.of("proxy-online-mode", Severity.WARNING, Category.SETTINGS, "Players cannot join through the proxy")
                        .because("The proxy already checks accounts with Mojang. With online-mode on here as well, the server rejects everyone the proxy sends.")
                        .step("Set `online-mode=false` in `server.properties`. Keep it on in the proxy.")
                        .build());
                return;
            }
            boolean noSecret = velocity && files.yaml(ServerFiles.GLOBAL, "proxies.velocity.secret").map(secret -> secret.value().isBlank()).orElse(false);
            if (noSecret) {
                findings.add(Finding.of("velocity-secret", Severity.CRITICAL, Category.SECURITY, "Velocity forwarding has no secret")
                        .because("The secret proves that a player really comes from your proxy. Without it, forwarding does not work.")
                        .step("Copy the text from `forwarding.secret` on the proxy into `proxies.velocity.secret` in `" + ServerFiles.GLOBAL + "`.")
                        .build());
            }
            if (bungee && !velocity) {
                findings.add(Finding.of("bungee-open", Severity.WARNING, Category.SECURITY, "Make sure nobody can skip the proxy")
                        .because("BungeeCord forwarding has no password. Anyone who reaches this server's port directly can join under any name, including yours with operator rights.")
                        .step("Block the port in the firewall for everyone but the proxy, or set `server-ip=127.0.0.1` if both run on one machine.")
                        .step("Velocity with modern forwarding closes this hole for good.")
                        .build());
            }
            return;
        }
        if (online.isTrue()) {
            return;
        }
        if (hasLogin) {
            findings.add(Finding.of("offline-mode", Severity.INFO, Category.SECURITY, "The server runs in offline mode with a login plugin")
                    .because("Accounts are not checked by Mojang, so the login plugin is the only thing that protects names.")
                    .step("Give operator rights to as few names as possible, and use long passwords for them.")
                    .build());
        } else {
            findings.add(Finding.of("offline-mode", Severity.CRITICAL, Category.SECURITY, "Anyone can join with any name")
                    .because("The server runs in offline mode, and the doctor found no plugin with /register and /login. Somebody can simply join under an operator's name and get all their rights.")
                    .step("Set `online-mode=true` in `server.properties` if everyone owns the game.")
                    .step("Otherwise install a login plugin with /register and /login. If you already have one, you can ignore this finding.")
                    .build());
        }
    }

    private static void remoteConsole(ServerFiles files, List<Finding> findings) {
        if (!files.property("enable-rcon").map(Setting::isTrue).orElse(false)) {
            return;
        }
        int length = files.property("rcon.password").map(password -> password.value().length()).orElse(0);
        if (length < 12) {
            findings.add(Finding.of("rcon-password", Severity.CRITICAL, Category.SECURITY, "The remote console has a weak password")
                    .because("RCON gives full control over the server, sends its password unencrypted and is scanned for by bots. " + (length == 0 ? "Yours has no password." : "Yours is only " + length + " characters long."))
                    .step("Set `enable-rcon=false` in `server.properties` if you do not use it.")
                    .step("Otherwise use a random password with 20 or more characters and block the port in the firewall.")
                    .build());
        }
    }

    private static void restart(ServerFiles files, List<Finding> findings) {
        Optional<Setting> enabled = files.moved(ServerFiles.GLOBAL, "watchdog.restart-on-crash", "spigot.yml", "settings.restart-on-crash");
        Optional<Setting> script = files.moved(ServerFiles.GLOBAL, "watchdog.restart-script", "spigot.yml", "settings.restart-script");
        if (enabled.map(Setting::isTrue).orElse(false) && script.isPresent()) {
            String name = script.get().value().split(" ")[0];
            if (!name.isBlank() && !Files.exists(files.root().resolve(name).normalize())) {
                findings.add(Finding.of("restart-script", Severity.INFO, Category.SETTINGS, "/restart has no script to run")
                        .because("The server should start itself again after a freeze, but `" + name + "` does not exist. It will just stop. If your hosting panel restarts it, that is fine.")
                        .step("Create the script, or set the right name for " + script.get().where() + ".")
                        .build());
            }
        }
    }
}
