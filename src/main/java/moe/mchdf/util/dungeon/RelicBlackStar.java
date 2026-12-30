package moe.mchdf.util.dungeon;

import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * 검은 별: thrown, it hangs in the air for three seconds, draws every mob near into its orbit and then bursts.
 * Bosses are too heavy to be drawn in, but the burst hits them.
 */
final class RelicBlackStar extends RelicSkill {

    // The throw: blocks per second along the look, added upwards, and taken off each second.
    static final double THROW_SPEED = 20.7;
    static final double THROW_LIFT = 2.7;
    static final double THROW_GRAVITY = 29.16;
    /** The star stops this high over the floor when it comes down, or before it would touch a block; then it rises. */
    static final double STOP_HEIGHT = 0.5;
    static final double HANG_HEIGHT = 1.9;
    private static final double WALL_GAP = 0.9;
    private static final int LONGEST_THROW = 40;

    static final double RADIUS = 7;
    static final int PULL_TICKS = 60;
    static final double POWER = 3;
    private static final double PULL_SPEED = 2.4;
    private static final double ORBIT_SPEED = 3.6;
    /** Nearer than this a mob only circles. */
    private static final double CORE = 0.95;
    private static final double BURST_THROW = 0.6;
    private static final double BURST_LIFT = 0.4;
    private static final int DAZE_TICKS = 24;
    private static final Particle.DustOptions DUST = new Particle.DustOptions(Color.fromRGB(0x5A1E9A), 1.6f);

    RelicBlackStar(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.BLACK_STAR);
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
                    launch(cast, direction == null ? player.getEyeLocation().getDirection() : direction);
                }
            }
            default -> {
            }
        }
    }

    private void launch(RelicCast cast, Vector look) {
        cool();
        Location start = player.getEyeLocation().add(look.clone().multiply(0.5)).add(0, -0.2, 0);
        Vector speed = look.clone().multiply(THROW_SPEED);
        speed.setY(speed.getY() + THROW_LIFT);
        int flight = 0;
        Location end = RelicCast.clear(player.getEyeLocation(), start) ? start.clone() : player.getEyeLocation();
        for (int tick = 1; tick <= LONGEST_THROW; tick++) {
            double t = tick / 20.0;
            Location next = start.clone().add(speed.clone().multiply(t)).subtract(0, THROW_GRAVITY * t * t / 2, 0);
            Vector step = next.toVector().subtract(end.toVector());
            RayTraceResult wall = end.getWorld().rayTraceBlocks(end, step, step.length() + WALL_GAP, FluidCollisionMode.NEVER, true);
            boolean outside = cast.room != null && !cast.room.contains(next);
            if (wall != null || outside || step.getY() < 0 && next.getY() < cast.floor() + STOP_HEIGHT) {
                break;
            }
            end = next;
            flight = tick;
        }
        cast.fx("throw", start.getX(), start.getY(), start.getZ(), speed.getX(), speed.getY(), speed.getZ(), THROW_GRAVITY,
                end.getX(), end.getY(), end.getZ(), flight / 20.0);
        cast.sound(start, Sound.ENTITY_ENDER_PEARL_THROW, 1, 0.5);
        Location star = cast.inside(end, WALL_GAP);
        star.setY(Math.max(star.getY(), cast.floor() + HANG_HEIGHT));
        cast.after(flight + 1, () -> open(cast, star));
    }

    private void open(RelicCast cast, Location star) {
        cast.fx("open", star.getX(), star.getY(), star.getZ(), PULL_TICKS / 20.0, RADIUS);
        cast.sound(star, Sound.BLOCK_PORTAL_TRIGGER, 0.6, 1.4);
        Set<LivingEntity> caught = Collections.newSetFromMap(new IdentityHashMap<>());
        cast.every(age -> {
            if (age > PULL_TICKS) {
                burst(cast, star, caught);
                return false;
            }
            List<LivingEntity> drawn = new ArrayList<>();
            for (LivingEntity mob : cast.mobs(star, RADIUS + 2)) {
                if (api.isBoss(mob) || !caught.contains(mob) && flat(mob, star) > RADIUS) {
                    continue;
                }
                if (caught.add(mob)) {
                    drawn.add(mob);
                }
                draw(mob, star, age);
            }
            if (!drawn.isEmpty()) {
                cast.fx("pull", drawn);
            }
            if (age % 4 == 0) {
                cast.plain(Particle.DUST, star, 14, 0.35, 0, DUST);
                cast.plain(Particle.PORTAL, star, 20, 0.6, 1);
            }
            if (age % 20 == 1) {
                cast.sound(star, Sound.BLOCK_BEACON_AMBIENT, 1.2, 0.5 + age / 80.0);
            }
            return true;
        });
    }

    private static double flat(LivingEntity mob, Location star) {
        Location at = mob.getLocation();
        return Math.hypot(star.getX() - at.getX(), star.getZ() - at.getZ());
    }

    /** One tick of a mob's spiral: inwards, round the star, and up to where it floats. Walls still hold it. */
    private void draw(LivingEntity mob, Location star, int age) {
        Location at = RelicHold.body(mob).getLocation();
        double dx = star.getX() - at.getX();
        double dz = star.getZ() - at.getZ();
        double distance = Math.max(0.05, Math.hypot(dx, dz));
        double seconds = age / 20.0;
        double pace = (1 + seconds * 0.5) / 20;
        double in = distance > CORE ? PULL_SPEED : 0;
        double round = ORBIT_SPEED / Math.max(0.8, distance);
        double height = star.getY() - 0.9 + Math.sin(mob.getEntityId() * 2 + seconds * 2) * 0.5;
        skills.hold.carry(mob, new Vector((dx / distance * in - dz / distance * round) * pace,
                Math.clamp((height - at.getY()) * 0.08, -0.3, 0.3), (dz / distance * in + dx / distance * round) * pace));
    }

    private void burst(RelicCast cast, Location star, Set<LivingEntity> caught) {
        List<LivingEntity> hit = cast.mobs(star, RADIUS);
        for (LivingEntity mob : caught) {
            if (cast.reaches(mob) && !hit.contains(mob)) {
                hit.add(mob);
            }
        }
        cast.fx("burst", hit, star.getX(), star.getY(), star.getZ(), RADIUS);
        cast.sound(star, Sound.ENTITY_GENERIC_EXPLODE, 1, 0.6);
        cast.plain(Particle.EXPLOSION_EMITTER, star, 1, 0, 0);
        for (LivingEntity mob : hit) {
            cast.damage(mob, POWER);
            Vector away = RelicCast.chest(mob).toVector().subtract(star.toVector()).setY(0);
            away = away.lengthSquared() < 1.0E-4 ? new Vector(1, 0, 0) : away.normalize();
            cast.fling(mob, away.multiply(BURST_THROW).setY(BURST_LIFT), DAZE_TICKS);
        }
    }
}
