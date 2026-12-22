package me.rexsystems.rexDoctor.log;

import me.rexsystems.rexDoctor.TestIndex;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogAnalyzerTest {

    private static List<Finding> read(String log) {
        return new LogAnalyzer(new TestIndex()).analyze(LogParser.parse(log));
    }

    private static Finding only(String log) {
        List<Finding> findings = read(log);
        assertEquals(1, findings.size(), findings.toString());
        return findings.getFirst();
    }

    @Test
    void readsBothLogFormats() {
        List<LogEntry> entries = LogParser.parse("""
                [12:00:01] [Server thread/WARN]: from the file
                  second line
                [12:00:02 ERROR]: from the console
                """);
        assertEquals(2, entries.size());
        assertEquals("from the file", entries.get(0).message());
        assertEquals(List.of("  second line"), entries.get(0).details());
        assertEquals(LogEntry.Level.ERROR, entries.get(1).level());
    }

    @Test
    void countsTheSameErrorOnce() {
        String error = """
                [12:00:0%d] [Server thread/ERROR]: Could not pass event PlayerJoinEvent to ExampleShop v2.4
                java.lang.NullPointerException: name is null
                \tat ExampleShop-2.4.jar/com.shopking.Main.join(Main.java:7) ~[ExampleShop-2.4.jar:?]
                """;
        Finding finding = only(error.formatted(1) + error.formatted(2) + error.formatted(3));
        assertEquals("event-error", finding.id());
        assertEquals("ExampleShop", finding.plugin());
        assertTrue(finding.evidence().contains("Seen 3 times between 12:00:01 and 12:00:03"));
        assertTrue(finding.evidence().contains("at com.shopking.Main.join"));
    }

    @Test
    void namesTheMissingDependency() {
        Finding finding = only("""
                [12:00:01] [Server thread/ERROR]: [ModernPluginLoadingStrategy] Could not load 'plugins/Shop.jar' in folder 'plugins'
                org.bukkit.plugin.UnknownDependencyException: Unknown/missing dependency plugins: [Vault]. Please download and install these plugins to run 'ExampleShop'.
                \tat io.papermc.paper.plugin.Foo.bar(Foo.java:1) ~[paper.jar:?]
                """);
        assertEquals("ExampleShop is missing Vault", finding.title());
    }

    @Test
    void translatesClassFileVersionsToJavaVersions() {
        Finding finding = only("""
                [12:00:01] [Server thread/ERROR]: Could not load plugin 'Future-3.jar' in folder 'plugins'
                java.lang.UnsupportedClassVersionError: x/F has been compiled by a more recent version of the Java Runtime (class file version 69.0), this version only recognizes class file versions up to 65.0
                """);
        assertEquals("Future-3 needs Java 25", finding.title());
    }

    @Test
    void blamesTheDeepestCause() {
        Finding finding = only("""
                [12:00:01] [Shop-Pool/ERROR]: [ExampleShop] Could not save
                java.lang.RuntimeException: save failed
                \tat ExampleShop-2.4.jar/com.shopking.Storage.save(Storage.java:9) ~[ExampleShop-2.4.jar:?]
                Caused by: java.sql.SQLException: Access denied for user 'shop'@'1.2.3.4' (using password: YES)
                \tat com.mysql.cj.X.y(X.java:1) ~[mysql.jar:?]
                """);
        assertEquals("database-login", finding.id());
        assertEquals("ExampleShop", finding.plugin());
        assertEquals(Severity.CRITICAL, finding.severity());
    }

    @Test
    void readsTheWatchdogDump() {
        String prefix = "[12:30:00] [Paper Watchdog Thread/ERROR]: ";
        Finding finding = only(String.join("\n",
                prefix + "The server has not responded for 15 seconds! Creating thread dump",
                prefix + "Server thread dump (Look for plugins here before reporting to Paper!):",
                prefix + "------------------------------",
                prefix + "Current Thread: Server thread",
                prefix + "\tStack:",
                prefix + "\t\tjava.base@21.0.5/java.net.Socket$SocketInputStream.read(Socket.java:1099)",
                prefix + "\t\tExampleShop-2.4.jar//com.shopking.Update.check(Update.java:31)",
                prefix + "\t\tnet.minecraft.server.MinecraftServer.tick(MinecraftServer.java:1)",
                prefix + "------------------------------"));
        assertEquals("ExampleShop froze the whole server", finding.title());
        assertTrue(finding.explanation().contains("waiting for the internet"), finding.explanation());
        assertTrue(finding.evidence().contains("Longest freeze in this log: 15 seconds"));
    }

    @Test
    void doesNotBelieveChatMessages() {
        assertEquals(List.of(), read("[12:00:01] [Async Chat Thread - #1/INFO]: <Bob> java.lang.OutOfMemoryError: Java heap space"));
    }

    @Test
    void findsTheLineOfABrokenConfig() {
        Finding finding = only("""
                [12:00:01] [Server thread/ERROR]: Cannot load plugins/Shop/config.yml
                org.bukkit.configuration.InvalidConfigurationException: while scanning a simple key
                 in 'string', line 12, column 3:
                """);
        assertEquals("broken-config", finding.id());
        assertTrue(finding.explanation().contains("line 12, column 3"), finding.explanation());
    }

    @Test
    void groupsUnknownErrorsByPlace() {
        String error = """
                [12:00:01] [Server thread/WARN]: oops
                java.lang.IllegalStateException: number %d
                \tat com.arena.Wave.tick(Wave.java:4) ~[?:?]
                """;
        Finding finding = only(error.formatted(1) + error.formatted(2));
        assertEquals("ExampleArena throws IllegalStateException", finding.title());
    }
}
