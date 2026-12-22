package me.rexsystems.rexDoctor.vitals;

import me.rexsystems.rexDoctor.diagnosis.Category;
import me.rexsystems.rexDoctor.diagnosis.Finding;
import me.rexsystems.rexDoctor.diagnosis.Severity;
import me.rexsystems.rexDoctor.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds places in the world that hold too much of something.
 */
public final class CensusAnalyzer {

    private static final int CROWDED = 100;
    private static final int VERY_CROWDED = 300;
    private static final int MANY_HOPPERS = 100;
    private static final int MANY_ITEMS = 1500;
    private static final int MANY_VILLAGERS = 250;

    private CensusAnalyzer() {
    }

    public static List<Finding> analyze(Census census) {
        List<Finding> findings = new ArrayList<>();
        List<Census.Crowd> crowds = census.crowdedByEntities().stream().filter(crowd -> crowd.amount() >= CROWDED).toList();
        if (!crowds.isEmpty()) {
            Census.Crowd worst = crowds.getFirst();
            Finding.Builder builder = Finding.of("crowded-chunks", worst.amount() >= VERY_CROWDED ? Severity.WARNING : Severity.TIP, Category.WORLD,
                            worst.amount() + " entities in a single chunk")
                    .because("Most of them are " + readable(worst.mostly()) + ". Entities that stand together push each other every tick, so one full chunk can cost more than a thousand spread out ones.")
                    .step("Go there and look. It is usually a farm without a kill limit, or a storage room full of item frames.")
                    .step("Lower the `maxEntityCramming` gamerule, or limit entities per chunk with a plugin.");
            crowds.forEach(crowd -> builder.evidence(crowd.amount() + " in " + crowd.place() + ", " + crowd.mostlyAmount() + " of them " + readable(crowd.mostly())));
            findings.add(builder.build());
        }
        List<Census.Crowd> hoppers = census.crowdedByHoppers().stream().filter(crowd -> crowd.amount() >= MANY_HOPPERS).toList();
        if (!hoppers.isEmpty()) {
            Finding.Builder builder = Finding.of("many-hoppers", Severity.TIP, Category.WORLD, hoppers.getFirst().amount() + " hoppers in a single chunk")
                    .because("Every hopper looks for items above it all the time, even when it is empty.")
                    .step("Put a composter on top of hoppers that only pull from below. They stop looking for loose items.")
                    .step("Use water streams instead of long hopper lines.");
            hoppers.forEach(crowd -> builder.evidence(crowd.amount() + " in " + crowd.place()));
            findings.add(builder.build());
        }
        int items = census.entities("item");
        if (items >= MANY_ITEMS) {
            findings.add(Finding.of("dropped-items", Severity.TIP, Category.WORLD, Text.count(items, "dropped item") + " on the ground")
                    .because("Items check their surroundings and try to merge. Thousands of them add up.")
                    .step("Turn on `entities.spawning.alt-item-despawn-rate` in `config/paper-world-defaults.yml` so junk like cobblestone disappears faster.")
                    .step("Look for a farm whose collection system is broken.")
                    .build());
        }
        int villagers = census.entities("villager");
        if (villagers >= MANY_VILLAGERS) {
            findings.add(Finding.of("many-villagers", Severity.TIP, Category.WORLD, villagers + " villagers are loaded")
                    .because("Villagers are the most expensive mob. They think, plan their day and look for paths even when nobody is near.")
                    .step("Set `entity-activation-range.tick-inactive-villagers` to `false` in `spigot.yml`, or `entities.activation-range.tick-inactive-villagers` in `config/paper-world-defaults.yml` on newer versions.")
                    .step("Ask players to keep trading halls small. Villagers locked into a one block cell cost less.")
                    .build());
        }
        return findings;
    }

    private static String readable(String type) {
        return type.replace('_', ' ') + "s";
    }
}
