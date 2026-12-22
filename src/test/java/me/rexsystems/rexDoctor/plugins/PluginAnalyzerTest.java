package me.rexsystems.rexDoctor.plugins;

import me.rexsystems.rexDoctor.diagnosis.Finding;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginAnalyzerTest {

    @TempDir
    Path folder;

    private void jar(String file, String descriptor, String text, String... classes) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(folder.resolve(file)))) {
            out.putNextEntry(new ZipEntry(descriptor));
            out.write(text.getBytes(StandardCharsets.UTF_8));
            for (String name : classes) {
                out.putNextEntry(new ZipEntry(name.replace('.', '/') + ".class"));
                out.write(ByteBuffer.allocate(8).putInt(0xCAFEBABE).putShort((short) 0).putShort((short) 69).array());
            }
        }
    }

    private List<String> titles(int java) {
        return PluginAnalyzer.analyze(PluginJar.scan(folder), java, false).stream().map(Finding::title).toList();
    }

    @Test
    void findsPluginsThatCannotWork() throws IOException {
        jar("a.jar", "plugin.yml", "name: Shop\nmain: s.Main\napi-version: 1.21\ndepend: [Vault, Core]\n", "s.Main");
        jar("b.jar", "plugin.yml", "name: Core\nmain: c.Main\napi-version: 1.21\n");
        jar("c.jar", "velocity-plugin.json", "{}");
        Files.writeString(folder.resolve("d.jar"), "<html>");
        assertEquals(List.of("Shop is missing Vault", "Shop needs Java 25", "c.jar does not belong here", "d.jar is damaged"), titles(21));
        assertEquals(List.of("Shop is missing Vault", "c.jar does not belong here", "d.jar is damaged"), titles(25));
    }

    @Test
    void acceptsProvidedAndOptionalDependencies() throws IOException {
        jar("a.jar", "paper-plugin.yml", """
                name: Shop
                main: s.Main
                api-version: '1.21'
                dependencies:
                  server:
                    Vault:
                      load: BEFORE
                      required: true
                    PlaceholderAPI:
                      required: false
                """);
        jar("b.jar", "plugin.yml", "name: VaultUnlocked\nprovides: [Vault]\napi-version: 1.21\n");
        assertEquals(List.of(), titles(21));
    }

    @Test
    void recognizesLoginPlugins() throws IOException {
        jar("a.jar", "plugin.yml", "name: Auth\ncommands:\n  login:\n    description: x\n  register:\n    description: y\n");
        assertTrue(PluginJar.scan(folder).getFirst().login());
    }

    @Test
    void neverBlamesPluginsForSharedLibraries() throws IOException {
        jar("a.jar", "plugin.yml", "name: One\n", "one.Main", "com.google.gson.Gson", "shaded.Thing");
        jar("b.jar", "plugin.yml", "name: Two\n", "two.Main", "shaded.Thing");
        PluginIndex index = new JarPluginIndex(PluginJar.scan(folder));
        assertEquals("One", index.pluginOf("one.Main$Inner"));
        assertEquals("Two", index.pluginOfJar("b.jar"));
        assertNull(index.pluginOf("com.google.gson.Gson"));
        assertNull(index.pluginOf("shaded.Thing"));
    }
}
