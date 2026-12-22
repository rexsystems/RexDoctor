package me.rexsystems.rexDoctor.files;

import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsAnalyzerTest {

    @TempDir
    Path folder;

    private void write(String file, String text) throws IOException {
        Path path = folder.resolve(file);
        Files.createDirectories(path.getParent());
        Files.writeString(path, text);
    }

    private Optional<Finding> find(String id, boolean login) {
        List<Finding> findings = SettingsAnalyzer.analyze(new ServerFiles(folder), login);
        return findings.stream().filter(finding -> finding.id().equals(id)).findFirst();
    }

    @Test
    void namesTheFileThatReallyDecides() throws IOException {
        write("server.properties", "simulation-distance=5\n");
        write("spigot.yml", "world-settings:\n  default:\n    simulation-distance: 12\n");
        assertTrue(find("simulation-distance", false).orElseThrow().steps().getFirst().contains("spigot.yml"));

        write("config/paper-world-defaults.yml", "chunks:\n  simulation-distance: default\n");
        assertEquals(Optional.empty(), find("simulation-distance", false));
    }

    @Test
    void offlineModeDependsOnALoginPlugin() throws IOException {
        write("server.properties", "online-mode=false\n");
        assertEquals(Severity.CRITICAL, find("offline-mode", false).orElseThrow().severity());
        assertEquals(Severity.INFO, find("offline-mode", true).orElseThrow().severity());
    }

    @Test
    void acceptsAServerBehindVelocity() throws IOException {
        write("server.properties", "online-mode=false\n");
        write("config/paper-global.yml", "proxies:\n  velocity:\n    enabled: true\n    secret: abc\n");
        assertEquals(List.of(), SettingsAnalyzer.analyze(new ServerFiles(folder), false));
    }

    @Test
    void findsWeakRemoteConsole() throws IOException {
        write("server.properties", "online-mode=true\nenable-rcon=true\nrcon.password=admin\n");
        assertEquals(Severity.CRITICAL, find("rcon-password", false).orElseThrow().severity());
    }
}
