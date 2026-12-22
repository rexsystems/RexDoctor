package me.rexsystems.rexDoctor.profile;

import me.rexsystems.rexDoctor.TestIndex;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BlameTest {

    private static List<Frame> stack(String... lines) {
        return Arrays.stream(lines).map(line -> new Frame(line.substring(0, line.lastIndexOf('.')), line.substring(line.lastIndexOf('.') + 1))).toList();
    }

    private static Blame blame(String... lines) {
        return Blame.of(stack(lines), new TestIndex());
    }

    @Test
    void seesThroughBundledLibraries() {
        Blame blame = blame("sun.nio.ch.Net.poll", "com.shopking.libs.hikari.HikariPool.getConnection",
                "com.shopking.Storage.lambda$load$0", "org.bukkit.Foo.bar");
        assertEquals("ExampleShop", blame.plugin());
        assertEquals("com.shopking.Storage.load", blame.where());
        assertEquals(Cause.DATABASE, blame.cause());
    }

    @Test
    void blamesTheInnerPluginWhenTwoAreInvolved() {
        assertEquals("ExampleArena", blame("com.arena.Wave.onBreak", "org.bukkit.Event.call", "com.shopking.Main.breakBlock").plugin());
    }

    @Test
    void tellsCausesApart() {
        assertEquals(Cause.NETWORK, blame("java.net.Socket$SocketInputStream.read", "com.shopking.Update.check").cause());
        assertEquals(Cause.SLEEP, blame("java.lang.Thread.sleep", "com.shopking.Main.wait").cause());
        assertEquals(Cause.LOCK, blame("jdk.internal.misc.Unsafe.park", "java.util.concurrent.CompletableFuture.join", "com.shopking.Main.get").cause());
        assertEquals(Cause.CONFIG, blame("java.io.FileOutputStream.write", "org.bukkit.configuration.file.FileConfiguration.save", "com.shopking.Main.save").cause());
        assertEquals(Cause.DISK, blame("java.io.FileInputStream.read", "com.shopking.Main.load").cause());
        assertEquals(Cause.CHUNKS, blame("jdk.internal.misc.Unsafe.park", "net.minecraft.server.level.ServerChunkCache.syncLoad", "com.shopking.Main.tp").cause());
        assertEquals(Cause.COMPUTE, blame("java.util.HashMap.get", "com.shopking.Main.tick").cause());
    }

    @Test
    void knowsWhenTheServerIsIdle() {
        assertNull(blame("jdk.internal.misc.Unsafe.park", "java.util.concurrent.locks.LockSupport.parkNanos",
                "net.minecraft.server.MinecraftServer.waitUntilNextTick", "net.minecraft.server.MinecraftServer.runServer"));
    }

    @Test
    void usesTheMostSpecificServerWork() {
        assertEquals(ServerWork.HOPPERS, blame("java.util.List.get", "net.minecraft.world.level.block.entity.HopperBlockEntity.suckInItems",
                "net.minecraft.world.level.Level.tickBlockEntities").work());
        assertEquals(ServerWork.PATHFINDING, blame("net.minecraft.world.level.pathfinder.PathFinder.findPath", "net.minecraft.world.entity.Mob.serverAiStep").work());
        assertEquals(ServerWork.ENTITIES, blame("net.minecraft.world.entity.Mob.serverAiStep").work());
        assertEquals(ServerWork.OTHER, blame("net.minecraft.server.MinecraftServer.tickServer").work());
    }
}
