package me.rexsystems.rexDoctor.plugins;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Maps packages to plugins by looking inside the plugin jars. Packages instead of classes keep the
 * index small enough to stay in memory all the time.
 */
public final class JarPluginIndex implements PluginIndex {

    /**
     * Libraries the server has too. A plugin that bundles one of them unrelocated would otherwise be
     * blamed for everything the server does with it.
     */
    private static final String[] SHARED = {
            "java.", "javax.", "jdk.", "sun.", "com.sun.",
            "net.minecraft.", "com.mojang.", "org.bukkit.", "io.papermc.", "com.destroystokyo.", "org.spigotmc.",
            "ca.spottedleaf.", "net.kyori.", "io.netty.", "it.unimi.dsi.", "com.google.", "org.apache.", "org.slf4j.",
            "org.yaml.", "org.joml.", "org.jetbrains.", "org.intellij.", "joptsimple.", "kotlin.", "kotlinx.",
            "org.sqlite.", "com.mysql.", "org.json.", "org.objectweb.asm.", "co.aikar.timings.", "net.md_5."
    };

    private final Map<String, String> byPackage = new HashMap<>();
    private final Map<String, String> byJar = new HashMap<>();

    public JarPluginIndex(Collection<PluginJar> jars) {
        Set<String> ambiguous = new HashSet<>();
        for (PluginJar jar : jars) {
            if (jar.name() == null) {
                continue;
            }
            byJar.put(jar.fileName(), jar.name());
            for (String name : jar.packages()) {
                if (isShared(name + ".")) {
                    continue;
                }
                String other = byPackage.putIfAbsent(name, jar.name());
                if (other != null && !other.equals(jar.name())) {
                    ambiguous.add(name);
                }
            }
        }
        ambiguous.forEach(byPackage::remove);
    }

    @Override
    public String pluginOf(String className) {
        int dot = className.lastIndexOf('.');
        return dot < 0 ? null : byPackage.get(className.substring(0, dot));
    }

    @Override
    public String pluginOfJar(String jarName) {
        return byJar.get(jarName);
    }

    static boolean isShared(String name) {
        for (String prefix : SHARED) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
