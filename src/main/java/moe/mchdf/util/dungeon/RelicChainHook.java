package moe.mchdf.util.dungeon;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.List;

/**
 * 갈고리 사슬: a hook on a chain. It drags the mob it catches in front of the player, or carries the player to the
 * wall it sticks in. A boss is hurt and only tugged at.
 */
final class RelicChainHook extends RelicSkill {

    static final double RANGE = 17;
    /** Blocks per second of the hook. */
    static final double SPEED = 46;
    static final double POWER = 0.8;
    /** From the catch to the pull. */
    static final int CATCH_TICKS = 2;
    static final int PULL_TICKS = 7;
    static final double IN_FRONT = 2.3;
    private static final double PULL_HOP = 1.1;
    static final int DAZE_TICKS = 24;
    private static final double BOSS_TUG = 0.35;
    /** A flight to the wall takes this long and this much more for every block. */
    static final double FLY_SECONDS = 0.2;
    static final double FLY_SECONDS_PER_BLOCK = 0.035;
    private static final double FLY_HOP = 0.5;
    /** Where the player hangs: off the wall, the hook a little over their head. */
    private static final double WALL_GAP = 0.9;
    private static final double BELOW_HOOK = 1.5;
    private static final double HIGHEST = 4.4;
    /** Nobody is hurt by the fall from a wall. */
    private static final int SOFT_LANDING_TICKS = 50;

    RelicChainHook(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.CHAIN_HOOK);
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "aim" -> aim();
            case "cancel" -> cancel();
            case "release" -> {
                RelicCast cast = letGo();
                if (cast != null) {
                    Vector direction = direction(n, 0);
                    launch(cast, direction == null ? player.getEyeLocation().getDirection() : direction, target);
                }
            }
            default -> {
            }
        }
    }

    private void launch(RelicCast cast, Vector direction, int target) {
        Location eye = player.getEyeLocation();
        LivingEntity mob = pointedAt(cast, direction, RANGE, target);
        if (mob != null) {
            cool();
            catchMob(cast, eye, mob);
            return;
        }
        RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, direction, RANGE, FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitBlockFace() == null) {
            cast.end();
            refuse("사슬이 닿지 않아요.");
            return;
        }
        cool();
        flyTo(cast, eye, hit.getHitPosition().toLocation(eye.getWorld()), hit.getHitBlockFace());
    }

    private static int flight(double distance) {
        return Math.max(1, (int) Math.round(distance / SPEED * 20));
    }

    // ---- a mob --------------------------------------------------------------------------

    private void catchMob(RelicCast cast, Location eye, LivingEntity mob) {
        Location chest = RelicCast.chest(mob);
        int flight = flight(chest.distance(eye));
        boolean boss = api.isBoss(mob);
        cast.fx("throw", List.of(mob), boss ? 2 : 0, chest.getX(), chest.getY(), chest.getZ(), 0, 0, 0, flight / 20.0,
                boss ? 0 : PULL_TICKS / 20.0);
        cast.sound(eye, Sound.ITEM_TRIDENT_THROW, 0.8, 0.7);
        cast.plainLine(Particle.CRIT, eye.clone().add(0, -0.4, 0), chest);
        cast.after(flight, () -> {
            if (!cast.reaches(mob)) {
                cast.end();
                return;
            }
            Location caught = RelicCast.chest(mob);
            cast.fx("hit", List.of(mob), caught.getX(), caught.getY(), caught.getZ());
            cast.sound(caught, Sound.BLOCK_CHAIN_PLACE, 1.2, 0.7);
            cast.damage(mob, POWER);
            if (!mob.isValid() || mob.isDead()) {
                return;
            }
            if (boss) {
                Vector tug = player.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
                if (tug.lengthSquared() > 1) {
                    mob.setVelocity(tug.normalize().multiply(BOSS_TUG).setY(0.1));
                }
            } else {
                pull(cast, mob);
            }
        });
    }

    private void pull(RelicCast cast, LivingEntity mob) {
        LivingEntity body = RelicHold.body(mob);
        Location from = body.getLocation();
        Location to = inFront(cast);
        cast.every(age -> {
            if (!cast.reaches(mob)) {
                cast.fx("end");
                return false;
            }
            if (age <= CATCH_TICKS) {
                skills.hold.carry(mob, new Vector());
                return true;
            }
            double done = (double) (age - CATCH_TICKS) / PULL_TICKS;
            if (done > 1) {
                skills.hold.daze(mob, DAZE_TICKS);
                Location at = body.getLocation();
                cast.fx("land", List.of(mob), at.getX(), at.getY(), at.getZ());
                cast.sound(at, Sound.BLOCK_CHAIN_BREAK, 1, 0.8);
                cast.plain(Particle.CLOUD, at, 10, 0.3, 0.05);
                return false;
            }
            skills.hold.carry(mob, along(from, to, done, PULL_HOP).subtract(body.getLocation().toVector()));
            return true;
        });
    }

    /** The spot on the floor just before the player's feet, this side of any wall. */
    private Location inFront(RelicCast cast) {
        Vector ahead = player.getLocation().getDirection().setY(0);
        ahead = ahead.lengthSquared() < 1.0E-4 ? new Vector(0, 0, 1) : ahead.normalize();
        Location eye = player.getEyeLocation();
        RayTraceResult wall = eye.getWorld().rayTraceBlocks(eye, ahead, IN_FRONT + 0.6, FluidCollisionMode.NEVER, true);
        double far = wall == null ? IN_FRONT : Math.max(0.5, wall.getHitPosition().distance(eye.toVector()) - 0.6);
        return cast.inside(player.getLocation().add(ahead.multiply(far)), 0.6);
    }

    /** A place on the way, slow at both ends, with a hop in the middle. */
    private static Vector along(Location from, Location to, double done, double hop) {
        double eased = done * done * (3 - 2 * done);
        Vector way = to.toVector().subtract(from.toVector()).multiply(eased);
        return from.toVector().add(way).setY(from.getY() + way.getY() + Math.sin(eased * Math.PI) * hop);
    }

    // ---- a wall -------------------------------------------------------------------------

    private void flyTo(RelicCast cast, Location eye, Location wall, BlockFace face) {
        Vector normal = face.getDirection();
        double distance = wall.distance(eye);
        int flight = flight(distance);
        int ticks = (int) Math.round((FLY_SECONDS + distance * FLY_SECONDS_PER_BLOCK) * 20);
        Location to = wall.clone().add(normal.clone().multiply(WALL_GAP));
        to.setY(Math.clamp(to.getY() - BELOW_HOOK, cast.floor(), cast.floor() + HIGHEST));
        cast.fx("throw", 1, wall.getX(), wall.getY(), wall.getZ(), normal.getX(), normal.getY(), normal.getZ(),
                flight / 20.0, ticks / 20.0);
        cast.sound(eye, Sound.ITEM_TRIDENT_THROW, 0.8, 0.7);
        cast.plainLine(Particle.CRIT, eye.clone().add(0, -0.4, 0), wall);
        cast.after(flight, () -> {
            cast.fx("hit", wall.getX(), wall.getY(), wall.getZ());
            cast.sound(wall, Sound.BLOCK_CHAIN_PLACE, 1.2, 0.7);
            Location from = player.getLocation();
            cast.every(age -> {
                player.setFallDistance(0);
                if (age <= CATCH_TICKS) {
                    return true;
                }
                int step = age - CATCH_TICKS;
                if (step <= ticks) {
                    player.setVelocity(along(from, to, (double) step / ticks, FLY_HOP)
                            .subtract(along(from, to, (double) (step - 1) / ticks, FLY_HOP)));
                } else if (step == ticks + 1) {
                    player.setVelocity(new Vector(0, 0.1, 0));
                    cast.fx("land", to.getX(), to.getY(), to.getZ());
                    cast.sound(to, Sound.BLOCK_CHAIN_BREAK, 1, 0.8);
                }
                return step < ticks + SOFT_LANDING_TICKS;
            });
        });
    }
}
