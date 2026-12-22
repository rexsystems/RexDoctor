package me.rexsystems.rexDoctor.profile;

import me.rexsystems.rexDoctor.plugins.PluginIndex;

import java.util.List;

/**
 * Who a single stack trace points at.
 *
 * @param plugin null when the server itself was working
 * @param where  the plugin method that was running, or null
 * @param cause  what the plugin was doing, or null
 * @param work   what the server was doing, or null when a plugin is to blame
 */
public record Blame(String plugin, String where, Cause cause, ServerWork work) {

    /**
     * @param stack top of the stack first
     * @return null when the thread was idle
     */
    public static Blame of(List<Frame> stack, PluginIndex index) {
        if (stack.isEmpty()) {
            return null;
        }
        for (int i = 0; i < stack.size(); i++) {
            String plugin = index.pluginOf(stack.get(i).className());
            if (plugin != null) {
                int own = ownFrame(stack, i, plugin, index);
                return new Blame(plugin, describe(stack.get(own)), Cause.of(stack.subList(0, own + 1)), null);
            }
        }
        if (Cause.isParked(stack.getFirst()) && stack.stream().noneMatch(Cause::waitsForChunk)) {
            return null;
        }
        return new Blame(null, null, null, ServerWork.of(stack));
    }

    /**
     * The closest frame may be a library inside the plugin's jar. The plugin's own code below it says more.
     */
    private static int ownFrame(List<Frame> stack, int first, String plugin, PluginIndex index) {
        for (int i = first; i < stack.size(); i++) {
            String className = stack.get(i).className();
            if (!plugin.equals(index.pluginOf(className))) {
                continue;
            }
            if (!isBundledLibrary(className)) {
                return i;
            }
        }
        return first;
    }

    private static boolean isBundledLibrary(String className) {
        for (String mark : List.of(".lib.", ".libs.", ".shaded.", ".shade.", ".relocated.", ".libraries.", ".dependencies.")) {
            if (className.contains(mark)) {
                return true;
            }
        }
        return false;
    }

    private static String describe(Frame frame) {
        String method = frame.methodName();
        String className = frame.className();
        // lambda$save$3 means the code sits in save().
        if (method.startsWith("lambda$")) {
            String[] parts = method.split("\\$");
            method = parts.length > 1 && !parts[1].isEmpty() ? parts[1] : method;
        }
        return className + "." + method;
    }
}
