package me.rexsystems.rexDoctor.spark;

import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.profile.LagProfile;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SparkProfileTest {

    /**
     * Written with spark's own protobuf schema: 200 ms idle, 10 server, 300 ExampleShop, 90 ExampleArena, 400 hoppers.
     */
    private static byte[] sample() throws IOException {
        try (InputStream in = SparkProfileTest.class.getResourceAsStream("/sample.sparkprofile")) {
            return in.readAllBytes();
        }
    }

    @Test
    void addsUpTheRealFormat() throws IOException {
        SparkProfile spark = SparkProfile.read(sample(), PluginIndex.NONE);
        LagProfile lag = spark.lag();
        assertEquals("1.21.4", spark.minecraftVersion());
        assertEquals(38.5, spark.msptMedian(), 0.001);
        assertEquals(800, lag.busy(), 0.01);
        assertEquals(0.8, lag.load(), 0.001);
        assertEquals("ExampleShop", lag.plugins().getFirst().name());
        assertEquals(300, lag.plugins().getFirst().weight(), 0.01);
        assertEquals("Hoppers", lag.serverWork().getFirst().getKey().label());
    }

    @Test
    void rejectsDamagedFiles() throws IOException {
        byte[] bytes = {(byte) 0x0A, (byte) 0x7F, 1, 2, 3};
        assertThrows(IOException.class, () -> SparkProfile.read(bytes, PluginIndex.NONE));
        assertThrows(IOException.class, () -> SparkProfile.read("<html>".getBytes(), PluginIndex.NONE));
        byte[] half = Arrays.copyOf(sample(), sample().length / 2);
        assertThrows(IOException.class, () -> SparkProfile.read(half, PluginIndex.NONE));
    }

    @Test
    void onlyAcceptsSparkLinks() {
        assertEquals(Optional.of("abc123XY"), SparkLink.code("https://spark.lucko.me/abc123XY"));
        assertEquals(Optional.of("abc123XY"), SparkLink.code("abc123XY"));
        assertEquals(Optional.of("abc123XY"), SparkLink.code("https://spark.lucko.me/abc123XY?hl=1"));
        assertEquals(Optional.empty(), SparkLink.code("https://evil.example/abc123XY"));
        assertEquals(Optional.empty(), SparkLink.code("https://spark.lucko.me/../x"));
        assertEquals(Optional.empty(), SparkLink.code(""));
    }
}
