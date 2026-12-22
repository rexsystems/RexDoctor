package me.rexsystems.rexDoctor.profile;

import java.util.List;
import java.util.function.Predicate;

/**
 * What a plugin was doing while it held up the server. The first matching cause from the top of the stack wins.
 */
public enum Cause {
    DATABASE("waiting for a database", true,
            "Database work belongs on another thread. While it runs on the main thread, every player waits for the database too.",
            "If the plugin can store data in SQLite and MySQL, use the one closest to the server. A MySQL server in another datacenter makes this much worse."),
    NETWORK("waiting for the internet", true,
            "It makes a web request on the main thread. The whole server stands still until the other side answers.",
            "Turn off update checks, Discord messages or web features in its config if you can, until the author moves them to another thread."),
    SLEEP("sleeping on purpose", true,
            "It tells the main thread to sleep. The whole server freezes for exactly that long.",
            "This is a bug in the plugin. There is no setting that makes it safe."),
    CHUNKS("loading chunks and waiting for them", true,
            "It asks for a chunk that is not loaded and makes the server wait until the disk or the world generator delivers it.",
            "Pregenerate the world with Chunky, so chunks at least come from disk instead of being generated on the spot."),
    LOCK("waiting for another thread", true,
            "It waits on the main thread for work that runs somewhere else, so the server gains nothing from the other thread.",
            "Often this is hidden database or web work. Check the plugin's storage settings."),
    CONFIG("reading or saving its config files", true,
            "It turns data into YAML on the main thread. That gets slower as the file grows.",
            "Switch the plugin to a database if it offers one, or raise its save interval."),
    DISK("reading or writing files", true,
            "It touches the disk on the main thread, so a slow disk becomes server lag.",
            "Switch the plugin to a database if it offers one, or raise its save interval."),
    PATHFINDING("calculating mob paths", false,
            "It makes mobs or NPCs look for a way to walk, which is one of the more expensive things a server does.",
            "Lower the number of moving NPCs or pets it manages, or their update rate."),
    COMPUTE("running its own code", false,
            "Nothing is blocking it. It simply does a lot of work each tick.",
            "Look for an interval, radius or update rate in its config and make it less frequent.");

    private static final List<String> DATABASE_MARKS = List.of("java.sql.", "com.mysql.", "org.mariadb.", "org.postgresql.",
            "org.sqlite.", "org.h2.", "com.zaxxer.hikari.", ".hikari.", "com.mongodb.", "redis.clients.jedis.", "io.lettuce.");
    private static final List<String> NETWORK_MARKS = List.of("java.net.", "javax.net.", "sun.net.www.", "jdk.internal.net.http.",
            "sun.nio.ch.Net", "sun.nio.ch.Socket", "sun.nio.ch.NioSocketImpl", "okhttp3.", "org.apache.http.");
    private static final List<String> DISK_MARKS = List.of("java.io.File", "java.io.RandomAccessFile", "java.io.UnixFileSystem",
            "java.io.WinNTFileSystem", "java.nio.file.", "sun.nio.fs.", "sun.nio.ch.FileChannelImpl", "sun.nio.ch.FileDispatcherImpl",
            "sun.nio.ch.UnixFileDispatcherImpl", "java.util.zip.ZipFile");

    private final String label;
    private final boolean blocking;
    private final String explanation;
    private final String advice;

    Cause(String label, boolean blocking, String explanation, String advice) {
        this.label = label;
        this.blocking = blocking;
        this.explanation = explanation;
        this.advice = advice;
    }

    public String label() {
        return label;
    }

    /**
     * True when the main thread waits or does work that never belongs on it.
     */
    public boolean blocking() {
        return blocking;
    }

    public String explanation() {
        return explanation;
    }

    public String advice() {
        return advice;
    }

    /**
     * @param above the frames from the top of the stack down to the plugin, plugin frame included
     */
    static Cause of(List<Frame> above) {
        // A JDBC driver uses sockets and locks, so the more specific causes are checked over the whole stack first.
        if (any(above, frame -> matches(frame, DATABASE_MARKS))) {
            return DATABASE;
        }
        if (any(above, Cause::waitsForChunk)) {
            return CHUNKS;
        }
        if (any(above, frame -> matches(frame, NETWORK_MARKS) && !isClassLoading(frame))) {
            return NETWORK;
        }
        if (any(above, frame -> frame.className().equals("java.lang.Thread") && frame.methodName().startsWith("sleep"))) {
            return SLEEP;
        }
        if (any(above, frame -> frame.className().contains("org.yaml.snakeyaml.")
                || frame.className().startsWith("org.bukkit.configuration.file."))) {
            return CONFIG;
        }
        if (any(above, frame -> matches(frame, DISK_MARKS))) {
            return DISK;
        }
        if (!above.isEmpty() && isParked(above.getFirst())) {
            return LOCK;
        }
        if (any(above, frame -> frame.className().startsWith("net.minecraft.world.level.pathfinder."))) {
            return PATHFINDING;
        }
        return COMPUTE;
    }

    static boolean isParked(Frame frame) {
        String method = frame.methodName();
        return (method.equals("park") && frame.className().endsWith("Unsafe"))
                || (method.startsWith("wait") && frame.className().equals("java.lang.Object"))
                || (frame.className().equals("java.lang.Thread") && (method.startsWith("sleep") || method.startsWith("yield") || method.equals("onSpinWait")));
    }

    static boolean waitsForChunk(Frame frame) {
        return frame.className().equals("net.minecraft.server.level.ServerChunkCache")
                && (frame.methodName().equals("syncLoad") || frame.methodName().equals("getChunkFallback"));
    }

    private static boolean isClassLoading(Frame frame) {
        return frame.className().equals("java.net.URLClassLoader") || frame.className().startsWith("java.net.URI")
                || frame.className().startsWith("java.net.URLDecoder") || frame.className().startsWith("java.net.URLEncoder");
    }

    private static boolean matches(Frame frame, List<String> marks) {
        String name = frame.className();
        for (String mark : marks) {
            // Shaded libraries sit in a plugin's own package, for example me.foo.libs.org.sqlite.
            boolean canBeShaded = !mark.startsWith("java") && !mark.startsWith("sun.") && !mark.startsWith("jdk.");
            if (name.startsWith(mark) || (canBeShaded && name.contains(mark.startsWith(".") ? mark : "." + mark))) {
                return true;
            }
        }
        return false;
    }

    private static boolean any(List<Frame> frames, Predicate<Frame> test) {
        return frames.stream().anyMatch(test);
    }
}
