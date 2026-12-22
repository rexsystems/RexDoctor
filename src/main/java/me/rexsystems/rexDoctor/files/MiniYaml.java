package me.rexsystems.rexDoctor.files;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads the simple YAML used by server settings and plugin.yml into dotted paths. It is not a full
 * YAML parser. It exists so the doctor also works from a terminal, where the server's libraries are missing.
 */
public final class MiniYaml {

    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, List<String>> lists = new LinkedHashMap<>();
    private final Set<String> sections = new LinkedHashSet<>();

    private MiniYaml() {
    }

    private record Level(int indent, String path) {
    }

    public static MiniYaml empty() {
        return new MiniYaml();
    }

    public static MiniYaml parse(String source) {
        MiniYaml yaml = new MiniYaml();
        Deque<Level> levels = new ArrayDeque<>();
        int blockIndent = -1;
        for (String raw : source.replace("\uFEFF", "").split("\\R")) {
            String line = stripComment(raw);
            if (line.isBlank()) {
                continue;
            }
            int indent = indentOf(line);
            if (blockIndent >= 0) {
                if (indent > blockIndent) {
                    continue;
                }
                blockIndent = -1;
            }
            String text = line.strip();
            if (text.equals("---") || text.equals("...")) {
                continue;
            }
            if (text.startsWith("- ") || text.equals("-")) {
                // A list may sit at the same indent as its key.
                while (!levels.isEmpty() && levels.peek().indent() > indent) {
                    levels.pop();
                }
                String owner = levels.isEmpty() ? "" : levels.peek().path();
                yaml.lists.computeIfAbsent(owner, key -> new ArrayList<>()).add(unquote(text.substring(1).strip()));
                continue;
            }
            int colon = keyEnd(text);
            if (colon < 0) {
                continue;
            }
            while (!levels.isEmpty() && levels.peek().indent() >= indent) {
                levels.pop();
            }
            String key = unquote(text.substring(0, colon).strip());
            String path = levels.isEmpty() ? key : levels.peek().path() + "." + key;
            String value = text.substring(colon + 1).strip();
            if (value.isEmpty()) {
                levels.push(new Level(indent, path));
                yaml.sections.add(path);
            } else if (value.startsWith("|") || value.startsWith(">")) {
                blockIndent = indent;
            } else if (value.startsWith("[") && value.endsWith("]")) {
                yaml.lists.put(path, inlineList(value));
            } else {
                yaml.values.put(path, unquote(value));
            }
        }
        return yaml;
    }

    public Optional<String> get(String path) {
        return Optional.ofNullable(values.get(path));
    }

    public List<String> list(String path) {
        List<String> list = lists.get(path);
        if (list != null) {
            return Collections.unmodifiableList(list);
        }
        // "depend: Vault" is common in hand-written plugin.yml files.
        String single = values.get(path);
        return single == null ? List.of() : List.of(single);
    }

    /**
     * The names of the direct children of a section.
     */
    public List<String> children(String section) {
        List<String> names = new ArrayList<>();
        String prefix = section + ".";
        for (Set<String> paths : List.of(sections, values.keySet(), lists.keySet())) {
            for (String path : paths) {
                if (path.startsWith(prefix)) {
                    String name = path.substring(prefix.length()).split("\\.", 2)[0];
                    if (!names.contains(name)) {
                        names.add(name);
                    }
                }
            }
        }
        return names;
    }

    private static int indentOf(String line) {
        int indent = 0;
        while (indent < line.length() && (line.charAt(indent) == ' ' || line.charAt(indent) == '\t')) {
            indent++;
        }
        return indent;
    }

    private static int keyEnd(String text) {
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if ((c == '"' || c == '\'') && i == 0) {
                quote = c;
            } else if (c == ':' && (i + 1 == text.length() || text.charAt(i + 1) == ' ')) {
                return i;
            }
        }
        return -1;
    }

    private static String stripComment(String line) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if ((c == '"' || c == '\'') && (i == 0 || " [,".indexOf(line.charAt(i - 1)) >= 0)) {
                quote = c;
            } else if (c == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static List<String> inlineList(String value) {
        List<String> items = new ArrayList<>();
        for (String item : value.substring(1, value.length() - 1).split(",")) {
            if (!item.isBlank()) {
                items.add(unquote(item.strip()));
            }
        }
        return items;
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            if ((first == '"' || first == '\'') && value.charAt(value.length() - 1) == first) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }
}
