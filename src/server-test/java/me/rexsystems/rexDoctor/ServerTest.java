package me.rexsystems.rexDoctor;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Loads the whole plugin into a mocked server and uses it like an operator would.
 */
class ServerTest {

    private ServerMock server;
    private RexDoctor plugin;
    private PlayerMock operator;

    @BeforeEach
    void start() {
        server = MockBukkit.mock(new ServerMock() {
            @Override
            public double[] getTPS() {
                return new double[]{20, 20, 20};
            }
        });
        plugin = MockBukkit.load(RexDoctor.class);
        plugin.getConfig().set("checkup.profile-seconds", 5);
        plugin.getConfig().set("spikes.warmup-seconds", 0);
        plugin.saveConfig();
        plugin.reloadPlugin();
        operator = server.addPlayer();
        operator.setOp(true);
    }

    @AfterEach
    void stop() {
        MockBukkit.unmock();
    }

    /** Lets the server tick until a message shows up. Returns that message. */
    private String await(Predicate<String> wanted) throws InterruptedException {
        StringBuilder seen = new StringBuilder();
        long end = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < end) {
            for (Component message = operator.nextComponentMessage(); message != null; message = operator.nextComponentMessage()) {
                String text = PlainTextComponentSerializer.plainText().serialize(message);
                seen.append(text).append('\n');
                if (wanted.test(text)) {
                    return text;
                }
            }
            server.getScheduler().performOneTick();
            Thread.sleep(20);
        }
        return fail("The message never came. Seen:\n" + seen);
    }

    @Test
    void doesAFullCheckup() throws InterruptedException {
        operator.performCommand("rexdoctor");
        await(text -> text.contains("Examining the server"));
        String result = await(text -> text.contains("of 100"));
        assertFalse(result.contains("{"), result);
        await(text -> text.contains("Full report: plugins/"));
        File[] reports = new File(plugin.getDataFolder(), "reports").listFiles();
        assertNotNull(reports);
        assertTrue(reports.length == 1 && reports[0].length() > 5000);

        operator.performCommand("rexdoctor show 1");
        String finding = await(text -> text.startsWith("1. "));
        assertFalse(finding.contains("<") || finding.contains("{"), finding);
    }

    @Test
    void recordsLagSpikes() throws InterruptedException {
        server.getPluginManager().callEvent(new ServerTickStartEvent(1));
        Thread.sleep(500);
        server.getPluginManager().callEvent(new ServerTickEndEvent(1, 500, 0));
        await(text -> text.contains("Lag spike of 500ms"));
        operator.performCommand("rexdoctor spikes");
        await(text -> text.contains("Recorded lag spikes: 1"));
    }

    @Test
    void answersEveryCommand() throws InterruptedException {
        operator.performCommand("rexdoctor help");
        await(text -> text.contains("/doctor crash explains recent crashes"));
        operator.performCommand("rexdoctor list");
        await(text -> text.contains("There is no result yet"));
        operator.performCommand("rexdoctor spark https://example.com/abc123");
        await(text -> text.contains("Usage:"));
        operator.performCommand("rexdoctor spikes");
        await(text -> text.contains("No tick took longer than 250ms"));
        operator.performCommand("rexdoctor reload");
        await(text -> text.contains("Config reloaded"));
        operator.performCommand("rexdoctor lag 5");
        await(text -> text.contains("The server was busy") || text.contains("nothing to do"));
    }

    @Test
    void keepsStrangersOut() throws InterruptedException {
        operator.setOp(false);
        operator.performCommand("rexdoctor logs");
        await(text -> text.contains("You do not have permission"));
    }
}
