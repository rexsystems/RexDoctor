package me.rexsystems.rexDoctor.vitals;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Counts what lives in the loaded chunks and remembers the most crowded ones.
 */
public final class Census {

    private static final int KEEP = 5;

    private final Map<String, Integer> entities = new HashMap<>();
    private final Map<String, Integer> blocks = new HashMap<>();
    private final List<Crowd> crowdedByEntities = new ArrayList<>();
    private final List<Crowd> crowdedByHoppers = new ArrayList<>();
    private int chunks;

    /**
     * @param x a block position in the middle of the chunk, ready for a teleport command
     */
    public record Crowd(String world, int x, int z, int amount, String mostly, int mostlyAmount) {

        String place() {
            return world + " at x " + x + ", z " + z;
        }
    }

    public void addChunk(String world, int chunkX, int chunkZ, Map<String, Integer> entityTypes, Map<String, Integer> blockTypes) {
        chunks++;
        entityTypes.forEach((type, amount) -> entities.merge(type, amount, Integer::sum));
        blockTypes.forEach((type, amount) -> blocks.merge(type, amount, Integer::sum));
        int x = chunkX * 16 + 8;
        int z = chunkZ * 16 + 8;
        int total = entityTypes.values().stream().mapToInt(Integer::intValue).sum();
        entityTypes.entrySet().stream().max(Map.Entry.comparingByValue())
                .ifPresent(top -> keep(crowdedByEntities, new Crowd(world, x, z, total, top.getKey(), top.getValue())));
        int hoppers = blockTypes.getOrDefault("hopper", 0);
        if (hoppers > 0) {
            keep(crowdedByHoppers, new Crowd(world, x, z, hoppers, "hopper", hoppers));
        }
    }

    private static void keep(List<Crowd> list, Crowd crowd) {
        list.add(crowd);
        list.sort(Comparator.comparingInt(Crowd::amount).reversed());
        if (list.size() > KEEP) {
            list.removeLast();
        }
    }

    public int chunks() {
        return chunks;
    }

    public int entities(String type) {
        return entities.getOrDefault(type, 0);
    }

    public int blocks(String type) {
        return blocks.getOrDefault(type, 0);
    }

    public int totalEntities() {
        return entities.values().stream().mapToInt(Integer::intValue).sum();
    }

    public List<Crowd> crowdedByEntities() {
        return List.copyOf(crowdedByEntities);
    }

    public List<Crowd> crowdedByHoppers() {
        return List.copyOf(crowdedByHoppers);
    }
}
