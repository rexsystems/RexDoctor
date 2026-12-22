package me.rexsystems.rexDoctor.log;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.plugins.PluginAnalyzer;

import java.util.List;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A log message with a known meaning. The first issue that matches an entry explains it.
 *
 * @param anyLevel true when the message is logged as plain info, false when only warnings and errors are checked
 */
record KnownIssue(Pattern pattern, boolean anyLevel, BiFunction<Matcher, Trace, Finding.Builder> explain) {

    private static KnownIssue problem(String regex, BiFunction<Matcher, Trace, Finding.Builder> explain) {
        return new KnownIssue(Pattern.compile(regex), false, explain);
    }

    private static final Pattern VERSION = Pattern.compile("(?:\\s+v?\\d\\S*)?(?: \\(Is it up to date\\?\\))?$");

    /**
     * Turns "Essentials v2.21.0" into "Essentials".
     */
    static String pluginName(String text) {
        return VERSION.matcher(text.strip()).replaceAll("").strip();
    }

    private static String fileToName(String file) {
        String name = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1);
        return name.endsWith(".jar") ? name.substring(0, name.length() - 4) : name;
    }

    private static String owner(Trace trace) {
        return trace.plugin() == null ? "A plugin" : trace.plugin();
    }

    static final List<KnownIssue> ALL = List.of(
            // Startup
            problem("FAILED TO BIND TO PORT", (match, trace) ->
                    Finding.of("port-in-use", Severity.CRITICAL, Category.ERRORS, "The server port is already taken")
                            .because("Another program uses the port, most often a copy of this server that never fully stopped. It also happens when `server-ip` in `server.properties` holds an address this machine does not have.")
                            .step("Stop the old server process, then start again.")
                            .step("Leave `server-ip` empty in `server.properties` unless your host told you otherwise.")),
            problem("session\\.lock|(?:LevelStorageException|DirectoryLock)\\S*.*already locked", (match, trace) ->
                    Finding.of("world-locked", Severity.CRITICAL, Category.ERRORS, "The world is in use by another server")
                            .because("A second server process has the same world open. Two servers writing to one world would destroy it, so this one refuses.")
                            .step("Find the other Java process and stop it. After a crash it can still be running in the background.")),
            problem("Unknown/missing dependency plugins: \\[([^\\]]+)].*?to run '([^']+)'", (match, trace) ->
                    PluginAnalyzer.missingDependency(match.group(2), match.group(1))),
            problem("(?s)(?:Could not load(?: plugin)? '([^']+)'.*)?UnsupportedClassVersionError.*?class file version (\\d+)\\.", (match, trace) ->
                    PluginAnalyzer.needsNewerJava(match.group(1) == null ? owner(trace) : fileToName(match.group(1)),
                            Integer.parseInt(match.group(2)) - 44, 0)),
            problem("(?s)Could not load(?: plugin)? '([^']+)'.*Unsupported API version ([\\w.]+)", (match, trace) ->
                    Finding.of("server-too-old", Severity.WARNING, Category.PLUGINS, fileToName(match.group(1)) + " is made for a newer server")
                            .because("The plugin asks for server version " + match.group(2) + ", which is newer than this one.")
                            .step("Update the server, or download an older version of the plugin.")
                            .plugin(fileToName(match.group(1)))),
            problem("Ambiguous plugin name [`']([^']+)' for files [`']([^']+)' and [`']([^']+)'", (match, trace) ->
                    Finding.of("duplicate-plugin", Severity.WARNING, Category.PLUGINS, match.group(1) + " is installed twice")
                            .because("Two jars contain the same plugin. Only one of them is loaded, and it may be the old one.")
                            .step("Keep the newest jar and delete the other one, then restart.")
                            .evidence(match.group(2)).evidence(match.group(3))
                            .plugin(match.group(1))),
            problem("(?s)Could not load(?: plugin)? '([^']+)'(.*)", (match, trace) ->
                    Finding.of("load-failed", Severity.WARNING, Category.PLUGINS, fileToName(match.group(1)) + " could not be loaded")
                            .because("The server found the jar but could not read it as a plugin" + (trace.message().isEmpty() ? "." : ": " + trace.message()))
                            .step("Download it again from the official page, and check that the version is made for your server.")
                            .plugin(fileToName(match.group(1)))),

            // The Java runtime
            problem("OutOfMemoryError: (?:unable to create (?:new )?native thread|Unable to create)", (match, trace) ->
                    Finding.of("thread-limit", Severity.CRITICAL, Category.HARDWARE, "The server hit the thread limit")
                            .because("The system refused to start another thread. Either a plugin keeps creating threads, or the host allows very few.")
                            .step("Ask your host about the process limit (`pids` or `ulimit -u`).")
                            .step("If it takes hours to appear, a plugin leaks threads. Remove plugins one at a time to find it.")
                            .plugin(trace.plugin())),
            problem("OutOfMemoryError", (match, trace) ->
                    Finding.of("out-of-memory", Severity.CRITICAL, Category.HARDWARE, "The server ran out of memory")
                            .because("Java had no memory left. After this error anything can break, including world saves.")
                            .step("Raise -Xmx in the startup command if the machine has memory to spare.")
                            .step("Lower `view-distance` in `server.properties`. Loaded chunks use most of the memory.")
                            .step("If it always happens after a few hours no matter how much memory you give it, a plugin leaks. Run `/spark heapsummary` to see what fills it.")
                            .plugin(trace.plugin())),
            problem("No space left on device|There is not enough space on the disk|Disk quota exceeded", (match, trace) ->
                    Finding.of("disk-full", Severity.CRITICAL, Category.HARDWARE, "The disk is full")
                            .because("The server cannot save anything. Worlds and player data written now can end up empty or damaged.")
                            .step("Stop the server and free up space right away. Old backups, `logs/` and `crash-reports/` are the usual suspects.")),
            problem("Too many open files", (match, trace) ->
                    Finding.of("open-files", Severity.CRITICAL, Category.HARDWARE, "Too many files are open")
                            .because("The system does not let the server open more files, so chunks and player data can fail to save.")
                            .step("Raise the limit (`ulimit -n 65535`) or ask your host to do it.")
                            .plugin(trace.plugin())),

            // World
            problem("(?i)(?:RegionFile|region file|chunk).{0,80}(?:corrupt|invalid|truncated|malformed)|(?:corrupt|invalid|truncated).{0,60}(?:region|chunk)", (match, trace) ->
                    Finding.of("damaged-chunks", Severity.CRITICAL, Category.WORLD, "Parts of the world are damaged")
                            .because("The server found chunks on disk that it cannot read. The usual reasons are a full disk, a killed process or a copy made while the server was running.")
                            .step("Make a backup of the world as it is now.")
                            .step("Restore the region files named below from an older backup. Without one, the server generates those chunks again and builds in them are lost.")),

            // Threads
            problem("(?i)Asynchronous ([\\w /-]+?)!|may only be triggered (?:a?synchronously)", (match, trace) ->
                    Finding.of("wrong-thread", Severity.WARNING, Category.PLUGINS, owner(trace) + " touches the world from the wrong thread")
                            .because("Paper stopped it, because changing the world from another thread corrupts it or crashes the server. The action the plugin wanted to do did not happen.")
                            .step("Update the plugin. If the newest version still does it, report the stack trace to its author.")
                            .plugin(trace.plugin())),
            problem("ConcurrentModificationException", (match, trace) ->
                    Finding.of("concurrent-change", Severity.WARNING, Category.PLUGINS, owner(trace) + " changes a list while reading it")
                            .because("This is a bug in the plugin's code. Whatever it was doing stopped halfway.")
                            .step("Update the plugin, or report the stack trace to its author.")
                            .plugin(trace.plugin())),

            // Databases
            problem("Access denied for user '([^']*)'@", (match, trace) ->
                    Finding.of("database-login", Severity.CRITICAL, Category.PLUGINS, owner(trace) + " cannot log in to its database")
                            .because("MySQL refused the user name or password" + (match.group(1).isEmpty() ? "." : " of `" + match.group(1) + "`.") + " The plugin cannot load or save any data.")
                            .step("Check the database settings in the plugin's config.")
                            .step("Check that the user may connect from this server's address and may use that database.")
                            .plugin(trace.plugin())),
            problem("Communications link failure|HikariPool\\S* - Connection is not available|(?:MySQL|MariaDB|SQL).{0,80}(?:Connection refused|connect timed out)|CommunicationsException", (match, trace) ->
                    Finding.of("database-down", Severity.CRITICAL, Category.PLUGINS, owner(trace) + " cannot reach its database")
                            .because("The database did not answer. Either it is down, the address is wrong, or a firewall is in between.")
                            .step("Check that the database runs and that host and port in the plugin's config are right.")
                            .step("If it only happens after a quiet period, lower the connection's max lifetime in the plugin's config below the database's `wait_timeout`.")
                            .plugin(trace.plugin())),
            problem("Too many connections", (match, trace) ->
                    Finding.of("database-connections", Severity.WARNING, Category.PLUGINS, "The database has no free connections")
                            .because("Every plugin keeps its own pool of connections, and together they need more than the database allows.")
                            .step("Lower the pool size in each plugin that uses MySQL. 2 to 5 is enough for most.")
                            .step("Or raise `max_connections` on the database.")
                            .plugin(trace.plugin())),
            problem("SQLITE_BUSY|database is locked", (match, trace) ->
                    Finding.of("sqlite-locked", Severity.WARNING, Category.PLUGINS, owner(trace) + " has a locked database file")
                            .because("Two things write to the same SQLite file at once. The data of the second one is lost.")
                            .step("Close database viewers and make sure no second server uses the same folder.")
                            .step("Switch the plugin to MySQL if it offers it.")
                            .plugin(trace.plugin())),
            problem("SQLITE_CORRUPT|database disk image is malformed", (match, trace) ->
                    Finding.of("sqlite-damaged", Severity.CRITICAL, Category.PLUGINS, owner(trace) + " has a damaged database file")
                            .because("The plugin's SQLite file is broken, usually after a crash or a full disk.")
                            .step("Stop the server and restore the .db file from a backup.")
                            .step("Without a backup, `sqlite3 old.db .recover | sqlite3 new.db` saves what is still readable.")
                            .plugin(trace.plugin())),

            // Plugins
            problem("(?s)(?:InvalidConfigurationException|(?:org\\.yaml\\.snakeyaml|snakeyaml)\\S*(?:Scanner|Parser|MarkedYAML)\\S*Exception|while (?:scanning|parsing) a)(?:.*?line (\\d+), column (\\d+))?", (match, trace) ->
                    Finding.of("broken-config", Severity.WARNING, Category.PLUGINS, (trace.plugin() == null ? "A config file" : trace.plugin() + "'s config") + " has a typo")
                        .because("The file is not valid YAML, so the plugin uses its defaults or does not start. Common reasons are tabs, a missing quote or wrong indentation"
                                + (match.group(1) == null ? "." : ". The server stopped reading at line " + match.group(1) + ", column " + match.group(2) + "."))
                        .step("Fix that line. An online YAML checker shows the exact spot.")
                        .step("Always use spaces, never tabs.")
                        .plugin(trace.plugin())),
            problem("(?s)Error occurred while enabling (.+?) \\(Is it up to date\\?\\)(.*)", (match, trace) -> {
                String plugin = pluginName(match.group(1));
                boolean incompatible = isIncompatible(trace);
                return Finding.of("enable-failed", Severity.CRITICAL, Category.PLUGINS, plugin + " crashed while starting")
                        .because(incompatible
                                ? "It uses server code that does not exist in this version. The plugin is too old or too new for your server."
                                : "It stopped with " + (trace.isEmpty() ? "an error" : trace.shortException()) + (trace.message().isEmpty() ? "." : ": " + trace.message()) + " The plugin is not running.")
                        .step(incompatible ? "Download the version of " + plugin + " that lists your Minecraft version." : "Check the plugin's config for mistakes, then update it.")
                        .plugin(plugin);
            }),
            problem("(?s)Could not pass event (\\S+) to (.+?)(?:\\n.*|$)", (match, trace) -> {
                String plugin = pluginName(match.group(2));
                return isIncompatible(trace) ? incompatible(plugin, trace)
                        : Finding.of("event-error", Severity.WARNING, Category.PLUGINS, plugin + " fails when it handles " + match.group(1))
                        .because("The plugin has a bug there" + (trace.isEmpty() ? "" : " (" + trace.shortException() + ")") + ". Other plugins are not affected, but this feature of " + plugin + " does not work.")
                        .step("Update " + plugin + ". If the newest version still does it, send the stack trace to its author.")
                        .plugin(plugin);
            }),
            problem("(?s)Task #\\d+ for (.+?) generated an exception", (match, trace) -> {
                String plugin = pluginName(match.group(1));
                return isIncompatible(trace) ? incompatible(plugin, trace)
                        : Finding.of("task-error", Severity.WARNING, Category.PLUGINS, "A background task of " + plugin + " keeps failing")
                        .because("Something " + plugin + " does on a timer stops with " + (trace.isEmpty() ? "an error" : trace.shortException()) + ". The feature behind it does not work.")
                        .step("Update " + plugin + ". If the newest version still does it, send the stack trace to its author.")
                        .plugin(plugin);
            }),
            problem("NoSuchMethodError|NoSuchFieldError|NoClassDefFoundError|AbstractMethodError|IncompatibleClassChangeError", (match, trace) ->
                    incompatible(owner(trace), trace)),

            // Lag
            problem("During the run of the server, a physics stackoverflow was suppressed", (match, trace) ->
                    Finding.of("physics-loop", Severity.WARNING, Category.WORLD, "A block machine updates itself endlessly")
                            .because("Blocks triggered each other in a loop until the server cut it off. Someone may be trying to crash the server.")
                            .step("Look at the position printed right after this message in the log.")),

            // Security
            new KnownIssue(Pattern.compile("(?i)\\$\\{(?:jndi|\\$\\{)"), true, (match, trace) ->
                    Finding.of("log4shell", Severity.WARNING, Category.SECURITY, "Someone tried the Log4Shell attack")
                            .because("A message in the log contains the text of a known attack from 2021. Current Paper versions are safe against it. Very old servers are not.")
                            .step("Make sure the server is newer than 1.18.1.")
                            .step("Ban the player who sent it."))
    );

    private static boolean isIncompatible(Trace trace) {
        return trace.exception().matches(".*(?:NoSuchMethodError|NoSuchFieldError|NoClassDefFoundError|ClassNotFoundException|AbstractMethodError|IncompatibleClassChangeError)");
    }

    private static Finding.Builder incompatible(String plugin, Trace trace) {
        return Finding.of("incompatible", Severity.WARNING, Category.PLUGINS, plugin + " does not fit this server version")
                .because("It looks for server or library code that is not there" + (trace.message().isEmpty() ? "" : " (`" + trace.message() + "`)")
                        + ". Some of its features will not work.")
                .step("Download the version of " + plugin + " that lists your Minecraft version.")
                .step("If the missing part belongs to another plugin, update or install that one.")
                .plugin(plugin.equals("A plugin") ? null : plugin);
    }
}
