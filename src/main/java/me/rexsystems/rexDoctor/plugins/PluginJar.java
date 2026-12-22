package me.rexsystems.rexDoctor.plugins;

import me.rexsystems.rexDoctor.files.MiniYaml;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What a jar in the plugins folder says about itself.
 *
 * @param name     null when this is not a plugin for this server
 * @param login    true when the plugin has commands to register and log in
 * @param platform what the jar was made for when it is not a server plugin, otherwise null
 * @param javaVersion the Java version the main class needs, or 0 when unknown
 * @param broken   true when the file could not be opened at all
 */
public record PluginJar(String fileName,
                        String name,
                        String version,
                        String apiVersion,
                        boolean paperPlugin,
                        boolean foliaSupported,
                        List<String> depends,
                        List<String> provides,
                        Set<String> packages,
                        int javaVersion,
                        boolean login,
                        String platform,
                        boolean broken) {

    private static final String[][] OTHER_PLATFORMS = {
            {"velocity-plugin.json", "a Velocity proxy plugin"},
            {"bungee.yml", "a BungeeCord proxy plugin"},
            {"fabric.mod.json", "a Fabric mod"},
            {"META-INF/neoforge.mods.toml", "a NeoForge mod"},
            {"META-INF/mods.toml", "a Forge mod"},
            {"pack.mcmeta", "a datapack or resource pack"},
    };

    public static List<PluginJar> scan(Path folder) {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        List<Path> files;
        try (Stream<Path> stream = Files.list(folder)) {
            files = stream.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .sorted(Comparator.comparing(file -> file.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .toList();
        } catch (IOException ex) {
            return List.of();
        }
        List<PluginJar> jars = new ArrayList<>();
        for (Path file : files) {
            jars.add(read(file));
        }
        return jars;
    }

    public static PluginJar read(Path file) {
        String fileName = file.getFileName().toString();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Set<String> packages = new HashSet<>();
            zip.stream().map(ZipEntry::getName)
                    .filter(entry -> entry.endsWith(".class") && !entry.startsWith("META-INF/") && entry.contains("/"))
                    .forEach(entry -> packages.add(entry.substring(0, entry.lastIndexOf('/')).replace('/', '.')));

            boolean paper = zip.getEntry("paper-plugin.yml") != null;
            ZipEntry descriptor = zip.getEntry(paper ? "paper-plugin.yml" : "plugin.yml");
            if (descriptor == null) {
                return new PluginJar(fileName, null, null, null, false, false, List.of(), List.of(), packages, 0, false,
                        otherPlatform(zip), false);
            }
            MiniYaml yaml = MiniYaml.parse(text(zip, descriptor));
            return new PluginJar(fileName,
                    yaml.get("name").orElse(fileName),
                    yaml.get("version").orElse("?"),
                    yaml.get("api-version").orElse(null),
                    paper,
                    yaml.get("folia-supported").map(Boolean::parseBoolean).orElse(false),
                    paper ? paperDependencies(yaml) : yaml.list("depend"),
                    yaml.list("provides"),
                    packages,
                    yaml.get("main").map(main -> javaVersion(zip, main)).orElse(0),
                    yaml.children("commands").containsAll(List.of("login", "register")),
                    null,
                    false);
        } catch (IOException | IllegalArgumentException ex) {
            return new PluginJar(fileName, null, null, null, false, false, List.of(), List.of(), Set.of(), 0, false, null, true);
        }
    }

    private static List<String> paperDependencies(MiniYaml yaml) {
        List<String> required = new ArrayList<>();
        for (String name : yaml.children("dependencies.server")) {
            if (yaml.get("dependencies.server." + name + ".required").map(Boolean::parseBoolean).orElse(true)) {
                required.add(name);
            }
        }
        return required;
    }

    private static String otherPlatform(ZipFile zip) {
        for (String[] platform : OTHER_PLATFORMS) {
            if (zip.getEntry(platform[0]) != null) {
                return platform[1];
            }
        }
        return "not a plugin at all";
    }

    private static String text(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return new String(in.readNBytes(1 << 20), StandardCharsets.UTF_8);
        }
    }

    private static int javaVersion(ZipFile zip, String main) {
        ZipEntry entry = zip.getEntry(main.replace('.', '/') + ".class");
        if (entry == null) {
            return 0;
        }
        try (DataInputStream in = new DataInputStream(zip.getInputStream(entry))) {
            if (in.readInt() != 0xCAFEBABE) {
                return 0;
            }
            in.readUnsignedShort();
            return in.readUnsignedShort() - 44;
        } catch (IOException ex) {
            return 0;
        }
    }
}
