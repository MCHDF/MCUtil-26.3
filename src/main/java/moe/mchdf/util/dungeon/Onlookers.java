package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Who in the dungeon sees something with the mod and who without. The mod draws its own effects, so it gets a
 * message; everyone else gets the vanilla parts, which would only be in the way of the mod's.
 */
final class Onlookers {

    /** Players with the mod who are farther away than this are not told. */
    private static final double SIGHT = 64;

    private Onlookers() {
    }

    /** Tells everyone near the entity who has the mod. */
    static void tell(Entity near, Wire.Message message) {
        Location at = near.getLocation();
        for (Player viewer : at.getWorld().getPlayers()) {
            if (ModLink.has(viewer) && viewer.getLocation().distanceSquared(at) <= SIGHT * SIGHT) {
                ModLink.send(viewer, message);
            }
        }
    }

    static List<Player> withMod(World world) {
        return world.getPlayers().stream().filter(ModLink::has).toList();
    }

    static List<Player> withoutMod(World world) {
        return world.getPlayers().stream().filter(viewer -> !ModLink.has(viewer)).toList();
    }

    /** What {@link World#spawnParticle} does, for players without the mod only. */
    static void particles(Particle particle, Location at, int count, double x, double y, double z, double speed) {
        particles(particle, at, count, x, y, z, speed, null);
    }

    static <T> void particles(Particle particle, Location at, int count, double x, double y, double z, double speed,
                              @Nullable T data) {
        List<Player> viewers = withoutMod(at.getWorld());
        if (!viewers.isEmpty()) {
            at.getWorld().spawnParticle(particle, viewers, null, at.getX(), at.getY(), at.getZ(), count, x, y, z, speed,
                    data, true);
        }
    }
}
