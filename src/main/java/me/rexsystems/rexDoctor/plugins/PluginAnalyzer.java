package me.rexsystems.rexDoctor.plugins;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Finds plugins that cannot work before anyone has to read a stack trace about it.
 */
public final class PluginAnalyzer {

    private PluginAnalyzer() {
    }

    /**
     * @param javaVersion the Java version the server runs on, or 0 when unknown
     * @param folia       whether the server is Folia, where plugins must opt in
     */
    public static List<Finding> analyze(List<PluginJar> jars, int javaVersion, boolean folia) {
        List<Finding> findings = new ArrayList<>();
        Set<String> available = new HashSet<>();
        Map<String, PluginJar> seen = new HashMap<>();
        for (PluginJar jar : jars) {
            if (jar.name() != null) {
                available.add(key(jar.name()));
                jar.provides().forEach(name -> available.add(key(name)));
            }
        }

        List<String> legacy = new ArrayList<>();
        for (PluginJar jar : jars) {
            if (jar.broken()) {
                findings.add(Finding.of("broken-jar", Severity.WARNING, Category.PLUGINS, jar.fileName() + " is damaged")
                        .because("The file is not a readable jar. This is usually a download that stopped halfway, or a web page saved with a .jar name.")
                        .step("Delete `plugins/" + jar.fileName() + "` and download it again from the official page.")
                        .build());
                continue;
            }
            if (jar.name() == null) {
                findings.add(Finding.of("wrong-platform", Severity.WARNING, Category.PLUGINS, jar.fileName() + " does not belong here")
                        .because("This jar is " + jar.platform() + ". The server cannot load it from the plugins folder.")
                        .step("Remove it, or download the Paper version if the author makes one.")
                        .build());
                continue;
            }
            PluginJar twin = seen.putIfAbsent(key(jar.name()), jar);
            if (twin != null) {
                findings.add(Finding.of("duplicate-plugin", Severity.WARNING, Category.PLUGINS, jar.name() + " is installed twice")
                        .because("Two jars contain the same plugin. Only one of them is loaded, and it may be the old one.")
                        .step("Keep the newest jar and delete the other one, then restart.")
                        .evidence(twin.fileName() + " (version " + twin.version() + ")")
                        .evidence(jar.fileName() + " (version " + jar.version() + ")")
                        .plugin(jar.name())
                        .build());
            }
            List<String> missing = jar.depends().stream().filter(name -> !available.contains(key(name))).toList();
            if (!missing.isEmpty()) {
                findings.add(missingDependency(jar.name(), String.join(", ", missing)).build());
            }
            if (javaVersion > 0 && jar.javaVersion() > javaVersion) {
                findings.add(needsNewerJava(jar.name(), jar.javaVersion(), javaVersion).build());
            }
            if (folia && !jar.foliaSupported()) {
                findings.add(Finding.of("no-folia", Severity.WARNING, Category.PLUGINS, jar.name() + " does not support Folia")
                        .because("Folia only loads plugins that say they support it, because regular plugins break when the world runs on several threads.")
                        .step("Look for a Folia build of " + jar.name() + " or a replacement.")
                        .plugin(jar.name())
                        .build());
            }
            if (jar.apiVersion() == null && !jar.paperPlugin()) {
                legacy.add(jar.name());
            }
        }
        if (!legacy.isEmpty()) {
            findings.add(Finding.of("legacy-plugins", Severity.TIP, Category.PLUGINS,
                            legacy.size() == 1 ? legacy.getFirst() + " was made for 1.12 or older" : legacy.size() + " plugins were made for 1.12 or older")
                    .because("Without an api-version in plugin.yml, the server turns on a compatibility layer. It slows down startup and every material lookup of old plugins.")
                    .step("Look for an update, or for a replacement that is still maintained.")
                    .evidence(String.join(", ", legacy))
                    .plugin(legacy.size() == 1 ? legacy.getFirst() : null)
                    .build());
        }
        return findings;
    }

    public static Finding.Builder missingDependency(String plugin, String missing) {
        return Finding.of("missing-dependency", Severity.WARNING, Category.PLUGINS, plugin + " is missing " + missing)
                .because(plugin + " needs " + missing + " to run, and it is not in the plugins folder. The server skips " + plugin + " completely.")
                .step("Install " + missing + " and restart.")
                .step("If it is installed, check that it starts without errors itself.")
                .plugin(plugin);
    }

    public static Finding.Builder needsNewerJava(String plugin, int needed, int current) {
        return Finding.of("needs-newer-java", Severity.WARNING, Category.PLUGINS, plugin + " needs Java " + needed)
                .because("The plugin was built for Java " + needed + (current > 0 ? ", but the server runs on Java " + current : "") + ", so it cannot start.")
                .step("Run the server with Java " + needed + " or newer. On a hosting panel this is usually the Docker image or Java version setting.")
                .plugin(plugin);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT).replace(' ', '_');
    }
}
