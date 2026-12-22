package me.rexsystems.rexDoctor.crash;

import me.rexsystems.rexDoctor.TestIndex;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrashAnalyzerTest {

    private static final String REPORT = """
            ---- Minecraft Crash Report ----
            // Oops.

            Time: 2026-12-20 18:22:11
            Description: Ticking entity

            java.lang.NullPointerException: x is null
            \tat %s(Wave.java:44) ~[?:?] {}
            \tat net.minecraft.world.entity.Mob.tick(Mob.java:100) ~[paper.jar:?]


            A detailed walkthrough of the error, its code path and all known details is as follows:
            ---------------------------------------------------------------------------------------

            -- Entity being ticked --
            Details:
            \tEntity Type: minecraft:zombie (net.minecraft.world.entity.monster.Zombie)
            \tEntity's Exact location: 100.50, 64.00, -20.10
            """;

    private static Finding explain(String text) {
        return CrashAnalyzer.analyze("crash.txt", text, new TestIndex()).orElseThrow();
    }

    @Test
    void blamesThePluginInTheTrace() {
        Finding finding = explain(REPORT.formatted("com.arena.Wave.tick"));
        assertEquals("ExampleArena crashed the server", finding.title());
    }

    @Test
    void fallsBackToTheEntity() {
        Finding finding = explain(REPORT.formatted("net.minecraft.world.entity.Mob.ai"));
        assertEquals("A broken zombie crashed the server", finding.title());
        assertTrue(finding.evidence().contains("Position: 100.50, 64.00, -20.10"));
    }

    @Test
    void readsNativeCrashes() {
        Finding finding = explain("""
                #
                # A fatal error has been detected by the Java Runtime Environment:
                #
                # Problematic frame:
                # C  [libfoo.so+0x1234]  bar+0x10
                #
                """);
        assertEquals("crash-native", finding.id());
        assertTrue(finding.explanation().contains("libfoo.so"));
    }

    @Test
    void ignoresOtherFiles() {
        assertEquals(Optional.empty(), CrashAnalyzer.analyze("notes.txt", "hello", new TestIndex()));
    }
}
