package me.rexsystems.rexDoctor;

import me.rexsystems.rexDoctor.plugins.PluginIndex;

/**
 * Two made-up plugins: ExampleShop in com.shopking and ExampleArena in com.arena.
 */
public final class TestIndex implements PluginIndex {

    @Override
    public String pluginOf(String className) {
        if (className.startsWith("com.shopking.")) {
            return "ExampleShop";
        }
        return className.startsWith("com.arena.") ? "ExampleArena" : null;
    }

    @Override
    public String pluginOfJar(String jarName) {
        return jarName.startsWith("ExampleShop") ? "ExampleShop" : null;
    }
}
