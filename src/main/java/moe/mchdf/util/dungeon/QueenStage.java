package moe.mchdf.util.dungeon;

import io.papermc.paper.entity.TeleportFlag;
import moe.mchdf.util.mod.QueenActs;
import net.kyori.adventure.util.TriState;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What of the fight of the Queen of the Void ({@link BossVoidQueen}) stands in the world: her body, bodies for whatever
 * arrows and the cannon have to find, and the barriers of the pillars and of the box. Nobody sees any of it, because the
 * mod draws all of that itself. Places are those of her room ({@link QueenActs.Room}).
 */
final class QueenStage {

    /** What can be struck besides her heart. */
    enum Kind {
        CRYSTAL(3), PETAL(2), CRACK(3);

        /** The size of the slime that stands for it; one of size 2 is a block wide and high, one of 3 a block and a half. */
        private final int size;

        Kind(int size) {
            this.size = size;
        }
    }

    /** One of them: the hour of a crystal, the id of a petal, a quarter of the crack. */
    record Thing(Kind kind, int id) {
    }

    /** Where the foot of its body is. */
    record Spot(double x, double y, double z) {
    }

    /** Her body is a slime of this size, 2.6 blocks wide and high. */
    private static final int BODY = 5;
    private static final double BODY_HALF = 1.3;
    /** While nothing may reach it, it is so far above the floor. */
    private static final double AWAY = 20;
    /** From the middle of somebody to their side. */
    private static final double SIDE = .3;
    private static final int PILLAR_BLOCKS = 7;
    private static final int BOX_BLOCKS = 4;
    /** The barriers go with the fight at the latest. */
    private static final int LASTING = 1 << 28;

    private final BossVoidQueen fight;
    private final QueenActs.Room place;
    private final Map<Thing, LivingEntity> bodies = new HashMap<>();
    private final List<Block> box = new ArrayList<>();

    QueenStage(BossVoidQueen fight, QueenActs.Room place) {
        this.fight = fight;
        this.place = place;
    }

    // ---- places -------------------------------------------------------------------------

    double x(Location at) {
        return place.roomX(at.getX(), at.getZ());
    }

    double z(Location at) {
        return place.roomZ(at.getX(), at.getZ());
    }

    Location world(double x, double y, double z) {
        return new Location(fight.world, place.worldX(x, z), place.floorY() + y, place.worldZ(x, z));
    }

    /** A swing of the player's weapon, right now. */
    QueenSwing swing(Player player) {
        Location eye = player.getEyeLocation();
        double yaw = Math.toRadians(eye.getYaw());
        double pitch = Math.toRadians(eye.getPitch());
        double lookX = -Math.sin(yaw) * Math.cos(pitch);
        double lookZ = Math.cos(yaw) * Math.cos(pitch);
        return new QueenSwing(x(eye), z(eye), eye.getY() - place.floorY(),
                lookX * place.towardZ() - lookZ * place.towardX(), -Math.sin(pitch),
                lookX * place.towardX() + lookZ * place.towardZ());
    }

    // ---- bodies -------------------------------------------------------------------------

    /** Her own: a mob without a shape, out of everybody's reach. */
    Mob body() {
        return fight.spawn(Slime.class, away(QueenActs.HOME_Z), slime -> {
            BossFight.shapeless(slime, BODY);
            // A burning arrow would show where she really is.
            slime.setVisualFire(TriState.FALSE);
        });
    }

    /** Above her room, never beside it: only the room's own chunks are sure to be loaded. */
    private Location away(double z) {
        return world(QueenActs.MIDDLE, AWAY, Math.clamp(z, 1, QueenActs.SIZE - 1));
    }

    /** Puts her body round her open heart, or out of reach over where she is. */
    void body(@Nullable Location heart, double z) {
        Location to = heart == null ? away(z) : heart.clone().subtract(0, BODY_HALF, 0);
        move(fight.body, to);
        // Arrows and tridents only find what is collidable.
        fight.body.setCollidable(heart != null);
        if (!fight.body.getActivePotionEffects().isEmpty()) {
            // Nothing slows her, and nobody is to see the bubbles.
            fight.body.clearActivePotionEffects();
        }
    }

    /** Has a body stand for each of these things where it is now, and for nothing else. */
    void things(Map<Thing, Spot> now) {
        bodies.entrySet().removeIf(entry -> {
            if (now.containsKey(entry.getKey()) && entry.getValue().isValid()) {
                return false;
            }
            fight.withdraw(entry.getValue());
            return true;
        });
        now.forEach((thing, spot) -> {
            Location at = world(spot.x(), spot.y(), spot.z());
            LivingEntity body = bodies.get(thing);
            if (body == null) {
                bodies.put(thing, fight.ghost(at, thing.kind().size));
            } else {
                move(body, at);
            }
        });
    }

    /** What the body stands for, or null. */
    @Nullable Thing thing(LivingEntity body) {
        for (Map.Entry<Thing, LivingEntity> entry : bodies.entrySet()) {
            if (entry.getValue().equals(body)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static void move(LivingEntity body, Location to) {
        if (body.getLocation().distanceSquared(to) > 1e-6) {
            body.teleport(to);
        }
    }

    // ---- blocks -------------------------------------------------------------------------

    void raisePillars() {
        for (double[] corner : QueenActs.PILLARS) {
            wall(corner[0] + .5, corner[1] + .5, .5, .5, PILLAR_BLOCKS);
        }
    }

    /** One wall of the box round x, z stands: 0 the one towards the doorway, 1 to the right, 2 towards her, 3 to the left. */
    void raiseBox(double x, double z, int side) {
        double off = QueenActs.BOX_INSIDE + .5;
        box.addAll(switch (side) {
            case 0 -> wall(x, z + off, QueenActs.BOX_INSIDE, .5, BOX_BLOCKS);
            case 1 -> wall(x + off, z, .5, QueenActs.BOX_INSIDE, BOX_BLOCKS);
            case 2 -> wall(x, z - off, QueenActs.BOX_INSIDE, .5, BOX_BLOCKS);
            default -> wall(x - off, z, .5, QueenActs.BOX_INSIDE, BOX_BLOCKS);
        });
    }

    void openBox() {
        box.forEach(fight::restore);
        box.clear();
    }

    /** Fills a piece of the room with barriers from the floor up, after everybody has been moved out of it. */
    private List<Block> wall(double x, double z, double halfX, double halfZ, int high) {
        for (Player player : fight.targets()) {
            aside(player, x, z, halfX + SIDE, halfZ + SIDE);
        }
        List<Block> blocks = new ArrayList<>();
        for (double atX = x - halfX + .5; atX < x + halfX; atX++) {
            for (double atZ = z - halfZ + .5; atZ < z + halfZ; atZ++) {
                for (int y = 0; y < high; y++) {
                    Block block = world(atX, y + .5, atZ).getBlock();
                    fight.tempBlock(block, Material.BARRIER, LASTING);
                    blocks.add(block);
                }
            }
        }
        return blocks;
    }

    /** Moves somebody who stands in that piece of the room out of it, by the shortest way that is free. */
    private void aside(Player player, double x, double z, double halfX, double halfZ) {
        Location at = player.getLocation();
        double dx = x(at) - x;
        double dz = z(at) - z;
        if (Math.abs(dx) >= halfX || Math.abs(dz) >= halfZ) {
            return;
        }
        double[][] ways = {{halfX, dz}, {-halfX, dz}, {dx, halfZ}, {dx, -halfZ}};
        double[] best = null;
        double least = Double.MAX_VALUE;
        for (double[] way : ways) {
            double far = Math.hypot(way[0] - dx, way[1] - dz);
            if (far < least && free(x + way[0], z + way[1])) {
                least = far;
                best = way;
            }
        }
        if (best == null) {
            return;
        }
        Location to = world(x + best[0], at.getY() - place.floorY(), z + best[1]);
        to.setYaw(at.getYaw());
        to.setPitch(at.getPitch());
        player.teleport(to, TeleportFlag.Relative.VELOCITY_X, TeleportFlag.Relative.VELOCITY_Y, TeleportFlag.Relative.VELOCITY_Z);
    }

    /** Whether somebody has room there. */
    private boolean free(double x, double z) {
        for (double dx = -SIDE; dx <= SIDE; dx += 2 * SIDE) {
            for (double dz = -SIDE; dz <= SIDE; dz += 2 * SIDE) {
                if (!world(x + dx * .99, .5, z + dz * .99).getBlock().isPassable()) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Takes the bodies away. The barriers go with the fight. */
    void clear() {
        things(Map.of());
    }
}
