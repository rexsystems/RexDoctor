package me.rexsystems.rexDoctor.files;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/**
 * Read-only access to a server folder. The doctor never writes to any of these files.
 */
public final class ServerFiles {

    public static final String GLOBAL = "config/paper-global.yml";
    public static final String WORLD = "config/paper-world-defaults.yml";

    private final Path root;
    private final Path pluginsFolder;
    private final Map<String, MiniYaml> yamls = new HashMap<>();
    private Properties properties;

    public ServerFiles(Path root) {
        this(root, root.resolve("plugins"));
    }

    public ServerFiles(Path root, Path pluginsFolder) {
        this.root = root;
        this.pluginsFolder = pluginsFolder;
    }

    /**
     * A setting together with the place it was found, so advice can name the right file.
     */
    public record Setting(String file, String path, String value) {

        public int asInt(int fallback) {
            try {
                return (int) Double.parseDouble(value);
            } catch (NumberFormatException ex) {
                return fallback;
            }
        }

        public boolean isTrue() {
            return value.equalsIgnoreCase("true");
        }

        public String where() {
            return "`" + path + "` in `" + file + "`";
        }
    }

    public Path root() {
        return root;
    }

    public Path pluginsFolder() {
        return pluginsFolder;
    }

    public boolean looksLikeServer() {
        return Files.exists(root.resolve("server.properties"))
                || Files.isDirectory(root.resolve("logs"))
                || Files.isDirectory(pluginsFolder);
    }

    public Optional<Setting> property(String key) {
        if (properties == null) {
            properties = new Properties();
            try {
                properties.load(new StringReader(Files.readString(root.resolve("server.properties"))));
            } catch (IOException | IllegalArgumentException ignored) {
                // A missing file means there is nothing to give advice about.
            }
        }
        String value = properties.getProperty(key);
        return value == null ? Optional.empty() : Optional.of(new Setting("server.properties", key, value.strip()));
    }

    public Optional<Setting> yaml(String file, String path) {
        return yamls.computeIfAbsent(file, this::loadYaml).get(path)
                .map(value -> new Setting(file, path, value));
    }

    /**
     * Newer Paper versions moved most of spigot.yml and bukkit.yml into its own files. The new place wins when it exists.
     */
    public Optional<Setting> moved(String newFile, String newPath, String oldFile, String oldPath) {
        return yaml(newFile, newPath).or(() -> yaml(oldFile, oldPath));
    }

    private MiniYaml loadYaml(String file) {
        try {
            return MiniYaml.parse(Files.readString(root.resolve(file)));
        } catch (IOException ex) {
            return MiniYaml.empty();
        }
    }

    /**
     * Log files, newest first. Includes latest.log and archived .log.gz files.
     */
    public List<Path> logs(int limit) {
        return newest(root.resolve("logs"), limit, name -> name.endsWith(".log") || name.endsWith(".log.gz"));
    }

    public List<Path> crashReports(int limit) {
        return newest(root.resolve("crash-reports"), limit, name -> name.endsWith(".txt"));
    }

    /**
     * Files the Java runtime itself leaves behind when it dies.
     */
    public List<Path> jvmCrashes(int limit) {
        return newest(root, limit, name -> name.startsWith("hs_err_pid") && name.endsWith(".log"));
    }

    private static List<Path> newest(Path folder, int limit, Predicate<String> wanted) {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            List<Path> found = new ArrayList<>(files
                    .filter(Files::isRegularFile)
                    .filter(file -> wanted.test(file.getFileName().toString()))
                    .toList());
            found.sort(Comparator.comparing(ServerFiles::modified).reversed());
            return List.copyOf(found.subList(0, Math.min(limit, found.size())));
        } catch (IOException ex) {
            return List.of();
        }
    }

    public static FileTime modified(Path file) {
        try {
            return Files.getLastModifiedTime(file);
        } catch (IOException ex) {
            return FileTime.fromMillis(0);
        }
    }

    /**
     * Reads at most the last maxBytes of a text file. Archives are read from the start instead,
     * because the end of a .gz can only be reached by unpacking all of it.
     */
    public static String readTail(Path file, int maxBytes) throws IOException {
        if (file.toString().endsWith(".gz")) {
            try (InputStream in = new GZIPInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                return new String(in.readNBytes(maxBytes), StandardCharsets.UTF_8);
            }
        }
        try (RandomAccessFile access = new RandomAccessFile(file.toFile(), "r")) {
            long length = access.length();
            long start = Math.max(0, length - maxBytes);
            access.seek(start);
            byte[] bytes = new byte[(int) Math.min(maxBytes, length - start)];
            int read = 0;
            while (read < bytes.length) {
                int count = access.read(bytes, read, bytes.length - read);
                if (count < 0) {
                    break;
                }
                read += count;
            }
            String text = new String(bytes, 0, read, StandardCharsets.UTF_8);
            int firstLine = text.indexOf('\n');
            return start > 0 && firstLine >= 0 ? text.substring(firstLine + 1) : text;
        }
    }
}
