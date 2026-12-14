package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;
import org.jetbrains.annotations.NotNull;

import java.util.Random;

/** Generates nothing at all: the dungeon world is empty except for the rooms the plugin builds. */
final class VoidGenerator extends ChunkGenerator {

    @Override
    public Location getFixedSpawnLocation(@NotNull World world, @NotNull Random random) {
        return new Location(world, 0.5, 65, 0.5);
    }
}
