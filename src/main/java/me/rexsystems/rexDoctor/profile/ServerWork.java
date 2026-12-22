package me.rexsystems.rexDoctor.profile;

import java.util.List;

/**
 * The server's own work, for samples where no plugin was involved.
 */
public enum ServerWork {
    HOPPERS("Hoppers", List.of("net.minecraft.world.level.block.entity.HopperBlockEntity"),
            "Hoppers look for items and push them on all the time, and each move is announced to every plugin.",
            List.of("Put a composter or any container on top of hoppers that only pull from below. They stop looking for loose items.",
                    "Raise `hopper-transfer` and `hopper-check` (under `tick-rates` in `config/paper-world-defaults.yml`, or `ticks-per` in `spigot.yml` on older versions).",
                    "Set `hopper.disable-move-event` to `true` in `config/paper-world-defaults.yml`, but only if no protection or sorting plugin needs it.")),
    PATHFINDING("Mob pathfinding", List.of("net.minecraft.world.level.pathfinder.", "net.minecraft.world.entity.ai.navigation."),
            "Mobs constantly work out how to walk somewhere. Mobs stuck in farms are the worst, because they never arrive.",
            List.of("Set `misc.update-pathfinding-on-block-update` to `false` in `config/paper-world-defaults.yml`.",
                    "Thin out large mob farms and villager halls.")),
    COLLISIONS("Crowded mobs", List.of("#pushEntities"),
            "Mobs packed into a small space push each other every tick, and the cost grows with the square of the crowd.",
            List.of("Lower `collisions.max-entity-collisions` to `2` in `config/paper-world-defaults.yml`.",
                    "Lower the `maxEntityCramming` gamerule so crowds thin out by themselves.")),
    SPAWNING("Mob spawning", List.of("net.minecraft.world.level.NaturalSpawner"),
            "The server looks for places to spawn new mobs around every player, every tick.",
            List.of("Lower the monster spawn limit (`entities.spawning.spawn-limits.monster` in `config/paper-world-defaults.yml`, or `spawn-limits.monsters` in `bukkit.yml` on older versions).",
                    "Raise `ticks-per-spawn` for monsters from 1 to 2 or more.")),
    REDSTONE("Redstone", List.of("net.minecraft.world.level.block.RedStoneWireBlock", "net.minecraft.world.level.redstone.", "alternate.current.", "io.papermc.paper.redstone."),
            "Redstone dust updates its neighbours over and over. One fast clock can keep a server busy.",
            List.of("Set `misc.redstone-implementation` to `ALTERNATE_CURRENT` in `config/paper-world-defaults.yml`.",
                    "Find clocks that run while nobody uses them.")),
    EXPLOSIONS("Explosions", List.of("net.minecraft.world.level.ServerExplosion", "net.minecraft.world.level.Explosion"),
            "Each explosion checks every block and entity around it.",
            List.of("Set `environment.optimize-explosions` to `true` in `config/paper-world-defaults.yml`.",
                    "Lower `fixes.max-tnt-per-tick` in the same file if players run TNT machines.")),
    SAVING("World saving", List.of("#saveAllChunks", "#saveEverything", "#autoSave", "net.minecraft.world.level.storage.PlayerDataStorage", "#saveAll"),
            "The server writes chunks and players to disk.",
            List.of("Check that the server runs from an SSD. Saving on a hard disk or a full disk is slow.",
                    "Lower `chunks.max-auto-save-chunks-per-tick` in `config/paper-world-defaults.yml` to spread it out more.")),
    CHUNKS("Chunk loading", List.of("net.minecraft.server.level.ChunkMap", "net.minecraft.server.level.ChunkHolder", "#syncLoad",
            "ca.spottedleaf.moonrise.patches.chunk_system.scheduling.", "ca.spottedleaf.moonrise.patches.chunk_system.io.",
            "ca.spottedleaf.moonrise.patches.chunk_system.player.", "net.minecraft.world.level.chunk.storage."),
            "Chunks are loaded, generated or sent. Players who fly around in new terrain cause most of it.",
            List.of("Pregenerate the world with Chunky and set a world border at the same size.",
                    "Lower `view-distance` in `server.properties`.")),
    FLUIDS("Water and lava", List.of("net.minecraft.world.level.material.FlowingFluid", "net.minecraft.world.level.material.LavaFluid", "net.minecraft.world.level.material.WaterFluid"),
            "Water or lava is flowing somewhere, and every step is a block update.",
            List.of("Look for broken dams, drained oceans or cobblestone walls that keep growing.")),
    COMMANDS("Datapacks and command blocks", List.of("net.minecraft.server.ServerFunctionManager", "net.minecraft.commands.", "net.minecraft.world.level.BaseCommandBlock", "com.mojang.brigadier."),
            "A datapack or command block runs commands every tick.",
            List.of("List datapacks with `/datapack list` and turn off the ones you do not need.",
                    "Look for repeating command blocks, especially ones that use `@e` without limits.")),
    TRACKING("Showing entities to players", List.of("net.minecraft.server.level.ServerEntity", "#sendToTrackingPlayers", "ca.spottedleaf.moonrise.patches.entity_tracker."),
            "Every visible entity is sent to every nearby player.",
            List.of("Lower the tracking range for `misc`, `animal` and `monster` entities (`entities.tracking-range` in `config/paper-world-defaults.yml`, or `entity-tracking-range` in `spigot.yml` on older versions).",
                    "Replace item frame walls and armor stand decorations.")),
    BLOCK_ENTITIES("Furnaces, chests and other block entities", List.of("#tickBlockEntities", "net.minecraft.world.level.block.entity."),
            "Machines and containers run every tick while their chunk is loaded.",
            List.of("Look for chunks filled with furnaces, beehives or spawners. The World section of a checkup lists them.")),
    PLAYERS("Player packets", List.of("net.minecraft.server.network.", "net.minecraft.network."),
            "The server handles what players send: moving, clicking, building.",
            List.of("This is normal with many players. With few players, look for someone with a hacked client that floods packets.")),
    ENTITIES("Mobs and other entities", List.of("net.minecraft.world.entity.", "net.minecraft.world.level.entity.EntityTickList", "#guardEntityTick"),
            "Mobs, items and minecarts are moving and thinking.",
            List.of("Lower `simulation-distance` in `server.properties` to 5 or 6. It is the strongest setting against entity lag.",
                    "Lower the monster spawn limit and the entity activation ranges.",
                    "Look at the crowded chunks in the World section of a checkup.")),
    WORLD("Growing crops and other block ticks", List.of("#tickChunk", "net.minecraft.world.ticks.", "#randomTick", "#tickBlock"),
            "Crops grow, leaves decay, ice melts and scheduled block updates run.",
            List.of("Check that the `randomTickSpeed` gamerule is still 3.",
                    "Lower `simulation-distance` in `server.properties`.")),
    OTHER("Everything else", List.of(), "Many small things the server does each tick.", List.of());

    private final String label;
    private final List<String> marks;
    private final String explanation;
    private final List<String> advice;

    ServerWork(String label, List<String> marks, String explanation, List<String> advice) {
        this.label = label;
        this.marks = marks;
        this.explanation = explanation;
        this.advice = advice;
    }

    public String label() {
        return label;
    }

    public String explanation() {
        return explanation;
    }

    public List<String> advice() {
        return advice;
    }

    /**
     * The mark closest to the top of the stack wins, because it is the most specific one.
     */
    static ServerWork of(List<Frame> stack) {
        for (Frame frame : stack) {
            for (ServerWork work : values()) {
                for (String mark : work.marks) {
                    if (mark.startsWith("#") ? frame.methodName().equals(mark.substring(1)) : frame.className().startsWith(mark)) {
                        return work;
                    }
                }
            }
        }
        return OTHER;
    }
}
