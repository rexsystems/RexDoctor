package me.rexsystems.rexDoctor.files;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MiniYamlTest {

    @Test
    void readsNestedValues() {
        MiniYaml yaml = MiniYaml.parse("""
                # comment
                a:
                  b: 1 # trailing
                  c:
                    d: "quoted # not a comment"
                e: 'x: y'
                f: http://example.com
                """);
        assertEquals(Optional.of("1"), yaml.get("a.b"));
        assertEquals(Optional.of("quoted # not a comment"), yaml.get("a.c.d"));
        assertEquals(Optional.of("x: y"), yaml.get("e"));
        assertEquals(Optional.of("http://example.com"), yaml.get("f"));
        assertEquals(Optional.empty(), yaml.get("a"));
    }

    @Test
    void readsEveryKindOfList() {
        MiniYaml yaml = MiniYaml.parse("""
                inline: [Vault, "ProtocolLib"]
                same:
                - One
                - Two
                deeper:
                  - Three
                single: Four
                after: 5
                """);
        assertEquals(List.of("Vault", "ProtocolLib"), yaml.list("inline"));
        assertEquals(List.of("One", "Two"), yaml.list("same"));
        assertEquals(List.of("Three"), yaml.list("deeper"));
        assertEquals(List.of("Four"), yaml.list("single"));
        assertEquals(Optional.of("5"), yaml.get("after"));
    }

    @Test
    void skipsTextBlocksAndListsEmptySections() {
        MiniYaml yaml = MiniYaml.parse("""
                usage: |
                  /login: <password>
                commands:
                  login:
                  register:
                    description: x
                """);
        assertEquals(Optional.empty(), yaml.get("usage./login"));
        assertEquals(List.of("login", "register"), yaml.children("commands"));
    }
}
