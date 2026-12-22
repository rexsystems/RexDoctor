package me.rexsystems.rexDoctor.profile;

import me.rexsystems.rexDoctor.plugins.PluginIndex;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Many stack samples added up into "who used the time". Not safe for use by several threads at once.
 */
public final class LagProfile {

    private final PluginIndex index;
    private final Map<String, PluginTime> plugins = new HashMap<>();
    private final Map<ServerWork, Double> server = new EnumMap<>(ServerWork.class);
    private double busy;
    private double idle;
    private double millisPerTick = -1;

    public LagProfile(PluginIndex index) {
        this.index = index;
    }

    public static final class PluginTime {

        private final String name;
        private final Map<Cause, Double> causes = new EnumMap<>(Cause.class);
        private final Map<String, Double> methods = new HashMap<>();
        private double weight;

        private PluginTime(String name) {
            this.name = name;
        }

        public String name() {
            return name;
        }

        public double weight() {
            return weight;
        }

        public Cause mainCause() {
            return causes.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(Cause.COMPUTE);
        }

        /**
         * The blocking cause that took the most time, or null when the plugin never blocks.
         */
        public Cause mainBlockingCause() {
            return causes.entrySet().stream().filter(entry -> entry.getKey().blocking())
                    .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        }

        public double weightOf(Cause cause) {
            return causes.getOrDefault(cause, 0.0);
        }

        public double blockingWeight() {
            return causes.entrySet().stream().filter(entry -> entry.getKey().blocking()).mapToDouble(Map.Entry::getValue).sum();
        }

        /**
         * The methods that took the most time, slowest first.
         */
        public List<Map.Entry<String, Double>> hotMethods(int limit) {
            return methods.entrySet().stream()
                    .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                    .limit(limit)
                    .toList();
        }
    }

    public void add(StackTraceElement[] trace, double weight) {
        add(Frame.of(trace), weight);
    }

    /**
     * @param stack  top of the stack first
     * @param weight how much time the sample stands for
     */
    public void add(List<Frame> stack, double weight) {
        Blame blame = Blame.of(stack, index);
        if (blame == null) {
            idle += weight;
            return;
        }
        busy += weight;
        if (blame.plugin() == null) {
            server.merge(blame.work(), weight, Double::sum);
            return;
        }
        PluginTime time = plugins.computeIfAbsent(blame.plugin(), PluginTime::new);
        time.weight += weight;
        time.causes.merge(blame.cause(), weight, Double::sum);
        time.methods.merge(blame.where(), weight, Double::sum);
    }

    /**
     * Tells the profile how long an average tick took, so shares can be shown as milliseconds.
     */
    public LagProfile millisPerTick(double millis) {
        this.millisPerTick = millis;
        return this;
    }

    public boolean isEmpty() {
        return busy <= 0;
    }

    public double busy() {
        return busy;
    }

    /**
     * How much of the time the thread had something to do, from 0 to 1.
     */
    public double load() {
        double total = busy + idle;
        return total <= 0 ? 0 : busy / total;
    }

    /**
     * A part of the working time, from 0 to 1.
     */
    public double share(double weight) {
        return busy <= 0 ? 0 : weight / busy;
    }

    /**
     * @return the milliseconds per tick, or -1 when the tick length is not known
     */
    public double millis(double weight) {
        return millisPerTick < 0 ? -1 : share(weight) * millisPerTick;
    }

    public List<PluginTime> plugins() {
        List<PluginTime> sorted = new ArrayList<>(plugins.values());
        sorted.sort(Comparator.comparingDouble(PluginTime::weight).reversed().thenComparing(PluginTime::name));
        return sorted;
    }

    public List<Map.Entry<ServerWork, Double>> serverWork() {
        return server.entrySet().stream().sorted(Map.Entry.<ServerWork, Double>comparingByValue().reversed()).toList();
    }
}
