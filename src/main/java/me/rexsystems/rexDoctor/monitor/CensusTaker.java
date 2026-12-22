package me.rexsystems.rexDoctor.monitor;

import me.rexsystems.rexDoctor.vitals.Census;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Walks through all loaded chunks a little per tick. A doctor who causes lag would be a bad joke.
 */
public final class CensusTaker {

    private static final long BUDGET_NANOS = 2_000_000L;

    private CensusTaker() {
    }

    /**
     * Must not be used on Folia, where no thread may read every chunk.
     */
    public static CompletableFuture<Census> take(Plugin plugin) {
        CompletableFuture<Census> result = new CompletableFuture<>();
        Census census = new Census();
        Deque<Chunk> todo = new ArrayDeque<>();
        Deque<World> worlds = new ArrayDeque<>();
        boolean[] started = {false};
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            try {
                if (!started[0]) {
                    started[0] = true;
                    worlds.addAll(Bukkit.getWorlds());
                }
                long end = System.nanoTime() + BUDGET_NANOS;
                while (System.nanoTime() < end) {
                    Chunk chunk = todo.poll();
                    if (chunk != null) {
                        count(chunk, census);
                    } else if (!worlds.isEmpty()) {
                        todo.addAll(List.of(worlds.poll().getLoadedChunks()));
                    } else {
                        task.cancel();
                        result.complete(census);
                        return;
                    }
                }
            } catch (RuntimeException ex) {
                task.cancel();
                result.completeExceptionally(ex);
            }
        }, 1L, 1L);
        return result;
    }

    private static void count(Chunk chunk, Census census) {
        // Chunks can unload while we walk. Asking an unloaded one would load it again.
        if (!chunk.isLoaded()) {
            return;
        }
        Map<String, Integer> entities = new HashMap<>();
        if (chunk.isEntitiesLoaded()) {
            for (Entity entity : chunk.getEntities()) {
                if (entity.getType() != EntityType.PLAYER && entity.getType() != EntityType.UNKNOWN) {
                    entities.merge(entity.getType().getKey().getKey(), 1, Integer::sum);
                }
            }
        }
        Map<String, Integer> blocks = new HashMap<>();
        for (BlockState state : chunk.getTileEntities(false)) {
            blocks.merge(state.getType().getKey().getKey(), 1, Integer::sum);
        }
        census.addChunk(chunk.getWorld().getName(), chunk.getX(), chunk.getZ(), entities, blocks);
    }
}
