package me.rexsystems.rexDoctor.plugins;

/**
 * Answers which plugin a piece of code belongs to.
 */
public interface PluginIndex {

    PluginIndex NONE = new PluginIndex() {
        @Override
        public String pluginOf(String className) {
            return null;
        }

        @Override
        public String pluginOfJar(String jarName) {
            return null;
        }
    };

    /**
     * @return the plugin name, or null when the class is not from a plugin or could be from several
     */
    String pluginOf(String className);

    /**
     * @return the plugin that lives in a jar file, or null
     */
    String pluginOfJar(String jarName);
}
