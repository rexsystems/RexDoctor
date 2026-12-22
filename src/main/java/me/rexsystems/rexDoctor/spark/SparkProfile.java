package me.rexsystems.rexDoctor.spark;

import me.rexsystems.rexDoctor.plugins.PluginIndex;
import me.rexsystems.rexDoctor.profile.Frame;
import me.rexsystems.rexDoctor.profile.LagProfile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * A CPU profile made by spark, read from a .sparkprofile file or a spark link.
 *
 * @param serverVersion what the profiled server called itself
 * @param msptMedian    the median tick length of the last minutes, or -1 when spark did not record it
 */
public record SparkProfile(String serverVersion, String minecraftVersion, double msptMedian, LagProfile lag) {

    private static final int MAX_BYTES = 256 << 20;

    private record Node(String className, String methodName, double time, List<Integer> children) {
    }

    private record ThreadTree(String name, List<Node> nodes, List<Integer> roots, double time) {
    }

    /** Where the walk through the call tree is right now. */
    private record Step(int node, int depth) {
    }

    /**
     * @param fallback used for classes spark itself could not assign to a plugin
     */
    public static SparkProfile read(byte[] bytes, PluginIndex fallback) throws IOException {
        ProtoReader reader = new ProtoReader(unzip(bytes));
        List<ThreadTree> threads = new ArrayList<>();
        Map<String, String> sources = new HashMap<>();
        String[] versions = {"unknown", "unknown"};
        double[] mspt = {-1};
        for (int field = reader.next(); field != 0; field = reader.next()) {
            switch (field) {
                case 1 -> readMetadata(reader.message(), versions, mspt);
                case 2 -> threads.add(readThread(reader.message()));
                case 3 -> {
                    String[] entry = reader.mapEntry();
                    sources.put(entry[0], entry[1]);
                }
                default -> reader.skip();
            }
        }
        if (threads.isEmpty()) {
            throw new IOException("There are no profiled threads in this file. Memory and health reports cannot be read, only CPU profiles.");
        }

        LagProfile lag = new LagProfile(new SparkIndex(sources, fallback));
        for (ThreadTree thread : gameThreads(threads)) {
            addSelfTimes(thread, lag);
        }
        if (mspt[0] > 0) {
            lag.millisPerTick(mspt[0]);
        }
        return new SparkProfile(versions[0], versions[1], mspt[0], lag);
    }

    /**
     * Spark knows the plugin of each class from its class loader, which beats guessing from packages.
     */
    private record SparkIndex(Map<String, String> sources, PluginIndex fallback) implements PluginIndex {

        @Override
        public String pluginOf(String className) {
            String source = sources.get(className);
            if (source == null) {
                return fallback.pluginOf(className);
            }
            return switch (source.toLowerCase(Locale.ROOT)) {
                case "minecraft", "java", "paper", "spark" -> null;
                default -> source;
            };
        }

        @Override
        public String pluginOfJar(String jarName) {
            return fallback.pluginOfJar(jarName);
        }
    }

    private static List<ThreadTree> gameThreads(List<ThreadTree> threads) {
        List<ThreadTree> game = threads.stream()
                .filter(thread -> thread.name().startsWith("Server thread") || thread.name().contains("Region Scheduler Thread"))
                .toList();
        if (!game.isEmpty()) {
            return game;
        }
        return List.of(threads.stream().max(Comparator.comparingDouble(ThreadTree::time)).orElseThrow());
    }

    /**
     * Every node holds the time of itself and everything it called. Taking the children away leaves the time
     * spent in that exact stack, which is what a live sample would have shown.
     */
    private static void addSelfTimes(ThreadTree thread, LagProfile lag) {
        List<Frame> path = new ArrayList<>();
        Deque<Step> todo = new ArrayDeque<>();
        thread.roots().forEach(root -> todo.push(new Step(root, 0)));
        long steps = 0;
        while (!todo.isEmpty()) {
            Step step = todo.pop();
            // A damaged file could contain a loop. A real tree visits every node once.
            if (step.node() < 0 || step.node() >= thread.nodes().size() || ++steps > thread.nodes().size()) {
                continue;
            }
            Node node = thread.nodes().get(step.node());
            while (path.size() > step.depth()) {
                path.removeLast();
            }
            path.add(new Frame(node.className(), node.methodName()));
            double self = node.time();
            for (int child : node.children()) {
                if (child >= 0 && child < thread.nodes().size()) {
                    self -= thread.nodes().get(child).time();
                    todo.push(new Step(child, step.depth() + 1));
                }
            }
            if (self > 0.0001) {
                lag.add(path.reversed(), self);
            }
        }
    }

    private static ThreadTree readThread(ProtoReader reader) throws IOException {
        String name = "";
        List<Node> nodes = new ArrayList<>();
        List<Integer> roots = new ArrayList<>();
        List<Double> times = new ArrayList<>();
        for (int field = reader.next(); field != 0; field = reader.next()) {
            switch (field) {
                case 1 -> name = reader.string();
                case 3 -> nodes.add(readNode(reader.message()));
                case 4 -> reader.decimals(times);
                case 5 -> reader.numbers(roots);
                default -> reader.skip();
            }
        }
        return new ThreadTree(name, nodes, roots, sum(times));
    }

    private static Node readNode(ProtoReader reader) throws IOException {
        String className = "";
        String methodName = "";
        List<Double> times = new ArrayList<>();
        List<Integer> children = new ArrayList<>();
        for (int field = reader.next(); field != 0; field = reader.next()) {
            switch (field) {
                case 3 -> className = reader.string();
                case 4 -> methodName = reader.string();
                case 8 -> reader.decimals(times);
                case 9 -> reader.numbers(children);
                default -> reader.skip();
            }
        }
        return new Node(className, methodName, sum(times), children);
    }

    private static void readMetadata(ProtoReader reader, String[] versions, double[] mspt) throws IOException {
        for (int field = reader.next(); field != 0; field = reader.next()) {
            if (field == 7) {
                ProtoReader platform = reader.message();
                for (int inner = platform.next(); inner != 0; inner = platform.next()) {
                    switch (inner) {
                        case 3 -> versions[0] = platform.string();
                        case 4 -> versions[1] = platform.string();
                        default -> platform.skip();
                    }
                }
            } else if (field == 8) {
                readTickLength(reader.message(), mspt);
            } else {
                reader.skip();
            }
        }
    }

    /** platform_statistics.mspt (5) holds last1m (1) and last5m (2). Each has mean, max, min, median and p95. */
    private static void readTickLength(ProtoReader statistics, double[] mspt) throws IOException {
        for (int field = statistics.next(); field != 0; field = statistics.next()) {
            if (field != 5) {
                statistics.skip();
                continue;
            }
            ProtoReader windows = statistics.message();
            for (int window = windows.next(); window != 0; window = windows.next()) {
                if (window != 1 && window != 2) {
                    windows.skip();
                    continue;
                }
                ProtoReader values = windows.message();
                for (int value = values.next(); value != 0; value = values.next()) {
                    if (value == 4) {
                        mspt[0] = values.decimal();
                    } else {
                        values.skip();
                    }
                }
            }
        }
    }

    private static double sum(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).sum();
    }

    private static byte[] unzip(byte[] bytes) throws IOException {
        boolean zipped = bytes.length > 2 && (bytes[0] & 0xFF) == 0x1F && (bytes[1] & 0xFF) == 0x8B;
        if (!zipped) {
            return bytes;
        }
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            return in.readNBytes(MAX_BYTES);
        }
    }
}
