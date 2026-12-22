package me.rexsystems.rexDoctor.profile;

import me.rexsystems.rexDoctor.TestIndex;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LagAnalyzerTest {

    private static final List<Frame> SHOP = List.of(new Frame("com.shopking.Main", "tick"));
    private static final List<Frame> SHOP_WEB = List.of(new Frame("java.net.Socket", "read"), new Frame("com.shopking.Update", "check"));
    private static final List<Frame> SERVER = List.of(new Frame("net.minecraft.server.MinecraftServer", "tickServer"));
    private static final List<Frame> IDLE = List.of(new Frame("jdk.internal.misc.Unsafe", "park"));

    private static LagProfile profile(double millisPerTick, double shop, double web, double server, double idle) {
        LagProfile profile = new LagProfile(new TestIndex()).millisPerTick(millisPerTick);
        profile.add(SHOP, shop);
        profile.add(SHOP_WEB, web);
        profile.add(SERVER, server);
        profile.add(IDLE, idle);
        return profile;
    }

    @Test
    void staysQuietWhenAPluginIsCheap() {
        // Half of the work, but a tick only takes 4 ms.
        assertEquals(List.of(), LagAnalyzer.analyze(profile(4, 50, 0, 50, 900)));
    }

    @Test
    void reportsHeavyPlugins() {
        Finding finding = LagAnalyzer.analyze(profile(40, 50, 0, 50, 0)).getFirst();
        assertEquals("ExampleShop uses 20ms of every tick", finding.title());
        assertEquals(Severity.CRITICAL, finding.severity());
    }

    @Test
    void reportsBlockingEvenWhenItIsSmall() {
        Finding finding = LagAnalyzer.analyze(profile(20, 0, 10, 90, 100)).getFirst();
        assertEquals("ExampleShop holds up the server while waiting for the internet", finding.title());
        assertEquals(Severity.WARNING, finding.severity());
    }

    @Test
    void groupsSpikesByPlugin() {
        LagProfile web = new LagProfile(new TestIndex());
        web.add(SHOP_WEB, 500);
        List<Finding> findings = LagAnalyzer.analyzeSpikes(List.of(
                new Spike(Instant.EPOCH, 600, 0, web),
                new Spike(Instant.EPOCH, 900, 0, web),
                new Spike(Instant.EPOCH, 400, 350, new LagProfile(new TestIndex()))));
        assertEquals(2, findings.size());
        assertEquals("ExampleShop caused 2 lag spikes", findings.get(0).title());
        assertTrue(findings.get(0).explanation().contains("900ms"));
        assertEquals("spikes-memory", findings.get(1).id());
    }
}
