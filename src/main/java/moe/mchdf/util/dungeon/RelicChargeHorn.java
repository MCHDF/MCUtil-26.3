package moe.mchdf.util.dungeon;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** 돌진의 뿔: held to gather, let go to charge. The longer it was held, the farther it carries. */
final class RelicChargeHorn extends RelicSkill {

    static final int FULL_TICKS = 22;
    static final double NEAR = 6;
    static final double FAR = 10;
    static final int DASH_TICKS = 8;
    /** The client saw its own strength when it let go; this much beside the server's count is still believed. */
    private static final double STRENGTH_SLACK = 0.15;
    /** The player stops this far from a wall. */
    private static final double WALL_GAP = 0.6;
    private static final double THROW = 0.9;
    private static final double THROW_LIFT = 0.45;
    private static final double THROW_ASIDE = 0.7;
    private static final int DAZE_TICKS = 28;

    RelicChargeHorn(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.CHARGE_HORN);
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "aim" -> aim();
            case "cancel" -> cancel();
            case "release" -> {
                RelicCast cast = letGo();
                Vector direction = direction(n, 0);
                if (cast != null) {
                    double counted = Math.min(1, (double) aimedFor() / FULL_TICKS);
                    double strength = n.length < 4 ? counted
                            : Math.clamp(n[3], Math.max(0, counted - STRENGTH_SLACK), Math.min(1, counted + STRENGTH_SLACK));
                    dash(cast, direction == null ? player.getLocation().getDirection() : direction, strength);
                }
            }
            default -> {
            }
        }
    }

    private void dash(RelicCast cast, Vector look, double strength) {
        Vector ahead = look.setY(0).lengthSquared() < 1.0E-4 ? player.getLocation().getDirection().setY(0) : look;
        if (ahead.lengthSquared() < 1.0E-4) {
            cast.end();
            return;
        }
        ahead.normalize();
        cool();
        Location start = player.getLocation();
        double length = free(start, ahead, NEAR + (FAR - NEAR) * strength);
        cast.fx("dash", strength, length, DASH_TICKS / 20.0, start.getX(), start.getY(), start.getZ(), ahead.getX(), ahead.getZ());
        cast.sound(start, Sound.ITEM_GOAT_HORN_SOUND_0, 0.7, 1.5);
        Set<LivingEntity> struck = Collections.newSetFromMap(new IdentityHashMap<>());
        cast.every(age -> {
            double from = length * eased(age - 1);
            double to = length * eased(age);
            player.setFallDistance(0);
            if (age > DASH_TICKS) {
                player.setVelocity(ahead.clone().multiply(0.15));
                Location end = start.clone().add(ahead.clone().multiply(length));
                cast.fx("land", end.getX(), end.getY(), end.getZ());
                cast.sound(end, Sound.ITEM_MACE_SMASH_GROUND, 0.6, 1.2);
                return false;
            }
            player.setVelocity(ahead.clone().multiply(to - from));
            Location here = start.clone().add(ahead.clone().multiply(to));
            cast.plain(Particle.CLOUD, here.clone().add(0, 0.6, 0), 4, 0.2, 0.01);
            for (double at = from; at <= to + 0.5; at += 1) {
                strike(cast, start.clone().add(ahead.clone().multiply(Math.min(at, to))), ahead, struck);
            }
            return true;
        });
    }

    private void strike(RelicCast cast, Location at, Vector ahead, Set<LivingEntity> struck) {
        for (LivingEntity mob : cast.mobs(at, RelicUse.DASH_REACH)) {
            if (!struck.add(mob)) {
                continue;
            }
            cast.damage(mob, RelicUse.DASH_POWER);
            Vector beside = mob.getLocation().toVector().subtract(at.toVector());
            Vector right = new Vector(-ahead.getZ(), 0, ahead.getX());
            double side = beside.dot(right) >= 0 ? THROW_ASIDE : -THROW_ASIDE;
            cast.fling(mob, ahead.clone().add(right.multiply(side)).normalize().multiply(THROW).setY(THROW_LIFT), DAZE_TICKS);
            Location chest = RelicCast.chest(mob);
            cast.fx("hit", List.of(mob), chest.getX(), chest.getY(), chest.getZ());
        }
    }

    /** Fast at first, slower towards the end. */
    private static double eased(int age) {
        double left = 1 - Math.min(1, (double) age / DASH_TICKS);
        return 1 - left * left * left;
    }

    /** How far the player gets that way before a wall, at the height of the knees and of the head. */
    private static double free(Location from, Vector ahead, double length) {
        for (double height : new double[]{0.6, 1.6}) {
            RayTraceResult wall = from.getWorld().rayTraceBlocks(from.clone().add(0, height, 0), ahead, length + WALL_GAP,
                    FluidCollisionMode.NEVER, true);
            if (wall != null) {
                length = Math.min(length, wall.getHitPosition().distance(from.toVector().setY(from.getY() + height)) - WALL_GAP);
            }
        }
        return Math.max(0, length);
    }
}
