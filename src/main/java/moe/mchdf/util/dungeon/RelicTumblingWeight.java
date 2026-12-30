package moe.mchdf.util.dungeon;

import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 뒤집는 추: a flick of the mouse, and for two seconds the mobs around fall that way: up against the ceiling and down
 * again, sideways into a wall, or flat onto the floor. A boss is only torn at. The mobs stand upright all the while;
 * that they turn over is drawn by the mod.
 */
final class RelicTumblingWeight extends RelicSkill {

    static final double RADIUS = 9;
    static final int FALL_TICKS = 40;
    /** Blocks per second², and the share of it each mob falls with, so that they do not all hit at once. */
    static final double GRAVITY = 25;
    private static final double LEAST_SHARE = 0.86;
    private static final double MOST_SHARE = 1.12;
    /** To be pressed onto the floor takes this many seconds. */
    static final double PRESS_SECONDS = 0.1;
    /** After its landing a mob lies there and gets up. */
    static final int DAZE_TICKS = 20;

    static final double CEILING_POWER = 0.8;
    /** Once more when it lands after the ceiling. */
    static final double LANDING_POWER = 0.8;
    static final double WALL_POWER = 1.2;
    static final double FLOOR_POWER = 0.4;
    static final double BOSS_POWER = 1;

    /** The room is 7 blocks high: a mob that flies over the edge of the circle is still in it. */
    private static final double ABOVE = 3;
    private static final double FARTHEST = 24;
    // Where a mob hits a wall, over the floor. The mod works out the same from the entity id (Fallen.landing).
    private static final double LOWEST = 0.6;
    private static final double SPREAD = 2.9;
    private static final double GOLDEN = 0.618034;
    /** Not quite touching the wall: a spider that does climbs, and then falls no faster than one that climbs down. */
    private static final double OFF_WALL = 0.05;
    /** A flick is one of the six directions along the axes, give or take rounding. */
    private static final double STRAIGHT = 0.99;
    private static final Particle.DustOptions DUST = new Particle.DustOptions(Color.fromRGB(0xFF3FB8), 1.4f);

    /** One mob on its way. */
    private static final class Falling {
        final LivingEntity mob;
        /** What is moved: the mob, or the animal it rides, which falls by itself. */
        final LivingEntity body;
        /** Where its soles hit. */
        final Location place;
        /** Where its feet are when it begins and while it is held there. */
        final Vector from;
        final Vector to;
        final double flight;
        boolean hit;
        /** The way back to the floor. */
        Location drop;
        double ground;
        int dropTicks;
        boolean landed;

        Falling(LivingEntity mob, Location place, Vector to, double flight) {
            this.mob = mob;
            this.body = RelicHold.body(mob);
            this.place = place;
            this.from = mob.getLocation().toVector();
            this.to = to;
            this.flight = flight;
        }

        /** Where its feet are after so many seconds: ever faster along the pull, and early on across it. */
        Vector at(double seconds, Vector pull) {
            double done = Math.min(1, seconds / flight);
            double u = done * done;
            Vector way = to.clone().subtract(from);
            Vector along = pull.clone().multiply(way.dot(pull));
            double left = 1 - Math.min(1, 1.6 * u);
            return from.clone().add(along.clone().multiply(u)).add(way.subtract(along).multiply(1 - left * left * left));
        }
    }

    RelicTumblingWeight(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.TUMBLING_WEIGHT);
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "aim" -> {
                RelicCast cast = aim();
                if (cast != null) {
                    cast.sound(player.getLocation(), Sound.BLOCK_CHAIN_PLACE, 0.8, 0.6);
                    List<LivingEntity> bosses = near(cast).stream().filter(api::isBoss).toList();
                    if (!bosses.isEmpty()) {
                        cast.tell("heavy", bosses, null);
                    }
                }
            }
            case "cancel" -> cancel();
            case "flick" -> {
                RelicCast cast = letGo();
                Vector pull = axis(direction(n, 0));
                if (cast != null && pull != null) {
                    cool();
                    fall(here(cast), pull);
                } else if (cast != null) {
                    cast.end();
                }
            }
            default -> {
            }
        }
    }

    /** The player may have walked into another room with the weight in hand: the same cast, but there. */
    private RelicCast here(RelicCast aimed) {
        return aimed.room == run.roomAt(player.getLocation()) ? aimed : new RelicCast(skills, aimed.id, player, run, type);
    }

    private static @Nullable Vector axis(@Nullable Vector direction) {
        if (direction == null) {
            return null;
        }
        Vector axis = new Vector(Math.round(direction.getX()), Math.round(direction.getY()), Math.round(direction.getZ()));
        return direction.dot(axis) > STRAIGHT && axis.lengthSquared() == 1 ? axis : null;
    }

    private List<LivingEntity> near(RelicCast cast) {
        Location at = player.getLocation();
        List<LivingEntity> near = cast.mobs(at, RADIUS + ABOVE);
        near.removeIf(mob -> Math.hypot(mob.getX() - at.getX(), mob.getZ() - at.getZ()) > RADIUS);
        return near;
    }

    // ---- where to -----------------------------------------------------------------------

    private void fall(RelicCast cast, Vector pull) {
        List<LivingEntity> bosses = new ArrayList<>();
        List<Falling> falling = new ArrayList<>();
        for (LivingEntity mob : near(cast)) {
            if (api.isBoss(mob)) {
                bosses.add(mob);
            } else if (mob.hasAI() && !skills.hold.isCarried(mob)) {
                // One without AI stands still whatever pulls at it: stopped by a clock, or a fixture of a boss fight.
                falling.add(falling(cast, mob, pull));
            }
        }
        Location at = player.getLocation();
        List<Double> numbers = new ArrayList<>(List.of(at.getX(), at.getY(), at.getZ(), RADIUS, pull.getX(), pull.getY(),
                pull.getZ(), FALL_TICKS / 20.0));
        for (Falling each : falling) {
            numbers.addAll(List.of(each.place.getX(), each.place.getY(), each.place.getZ(), each.flight));
        }
        cast.fx("fall", mobs(falling), numbers.stream().mapToDouble(Double::doubleValue).toArray());
        cast.sound(at, Sound.ITEM_MACE_SMASH_AIR, 1, 0.6);
        cast.plain(Particle.DUST, at.clone().add(0, 1, 0), 30, 1.2, 0, DUST);
        // Cut short, they drop from where they are: that fall must not hurt either.
        cast.onEnd(() -> falling.forEach(each -> skills.hold.landSoftly(each.body)));
        if (!bosses.isEmpty()) {
            cast.fx("tug", bosses);
            for (LivingEntity boss : bosses) {
                // A boss in the saddle shares its health with the animal under it.
                if (!boss.isInsideVehicle()) {
                    cast.damage(boss, BOSS_POWER);
                }
            }
        }
        boolean[] crashed = {false};
        cast.every(age -> {
            falling.removeIf(each -> !cast.reaches(each.mob));
            if (age < FALL_TICKS) {
                crashed[0] |= crash(cast, falling, pull, age, !crashed[0]);
                for (Falling each : falling) {
                    move(cast, each, each.at(age / 20.0, pull));
                }
                return true;
            }
            if (age == FALL_TICKS) {
                back(cast, falling, pull);
            }
            for (Falling each : falling) {
                drop(cast, each, pull, age - FALL_TICKS);
            }
            return falling.stream().anyMatch(each -> !each.landed);
        });
    }

    private static List<LivingEntity> mobs(List<Falling> falling) {
        return falling.stream().map(each -> each.mob).toList();
    }

    private Falling falling(RelicCast cast, LivingEntity mob, Vector pull) {
        Location feet = mob.getLocation();
        double floor = ground(cast, feet);
        Location place = place(cast, mob, pull, floor);
        Vector to = place.toVector();
        if (pull.getY() > 0) {
            // With its head at the ceiling, or that of its rider.
            to.setY(Math.max(feet.getY(), place.getY() - height(mob)));
        } else if (pull.getY() == 0) {
            to.subtract(pull.clone().multiply(mob.getWidth() / 2 + OFF_WALL)).setY(Math.max(floor, place.getY() - mob.getHeight() / 2));
        }
        double way = Math.max(0, to.clone().subtract(feet.toVector()).dot(pull));
        double share = LEAST_SHARE + (MOST_SHARE - LEAST_SHARE) * api.random().nextDouble();
        double flight = pull.getY() < 0 ? PRESS_SECONDS : Math.max(0.05, Math.sqrt(2 * way / (GRAVITY * share)));
        return new Falling(mob, place, to, flight);
    }

    /** Where the mob's soles hit. {@code Fallen.landing} in the mod finds the same place for its marks. */
    private static Location place(RelicCast cast, LivingEntity mob, Vector pull, double floor) {
        Location feet = mob.getLocation();
        if (pull.getY() < 0 && mob.isInsideVehicle()) {
            return feet;
        }
        Location middle = feet.clone().add(0, mob.getHeight() / 2, 0);
        RayTraceResult wall = middle.getWorld().rayTraceBlocks(middle, pull, FARTHEST, FluidCollisionMode.NEVER, true);
        Location met = wall == null ? middle.clone().add(pull.clone().multiply(FARTHEST))
                : wall.getHitPosition().toLocation(middle.getWorld());
        // Nobody falls out of the room through an open doorway or a hole in the ceiling.
        cast.inside(met, 0);
        if (pull.getY() < 0) {
            met.setY(Math.max(met.getY(), floor));
        } else if (pull.getY() > 0) {
            met.setY(Math.min(met.getY(), cast.floor() + Room.HEIGHT - 2));
        } else {
            double part = mob.getEntityId() * GOLDEN;
            met.setY(floor + LOWEST + SPREAD * (part - Math.floor(part)));
        }
        return met;
    }

    private static double ground(RelicCast cast, Location feet) {
        RayTraceResult floor = feet.getWorld().rayTraceBlocks(feet.clone().add(0, 0.3, 0), new Vector(0, -1, 0), Room.HEIGHT,
                FluidCollisionMode.NEVER, true);
        return floor == null ? cast.floor() : floor.getHitPosition().getY();
    }

    /** From its feet to the top of whoever sits on it. */
    private static double height(LivingEntity mob) {
        double top = mob.getBoundingBox().getMaxY();
        for (Entity rider : mob.getPassengers()) {
            top = Math.max(top, rider.getBoundingBox().getMaxY());
        }
        return top - mob.getY();
    }

    // ---- the fall -----------------------------------------------------------------------

    private void move(RelicCast cast, Falling each, Vector to) {
        if (!cast.reaches(each.mob)) {
            return;
        }
        if (each.body == each.mob) {
            skills.hold.carry(each.mob, to.subtract(each.mob.getLocation().toVector()));
        } else {
            skills.hold.daze(each.mob, 2);
        }
    }

    /** Hurts those that have hit by now. True if there were any. */
    private boolean crash(RelicCast cast, List<Falling> falling, Vector pull, int age, boolean first) {
        List<Falling> hit = new ArrayList<>();
        for (Falling each : falling) {
            if (!each.hit && age / 20.0 >= each.flight) {
                each.hit = true;
                hit.add(each);
            }
        }
        if (hit.isEmpty()) {
            return false;
        }
        cast.fx("crash", mobs(hit));
        if (first) {
            cast.sound(hit.getFirst().place, Sound.ITEM_MACE_SMASH_GROUND, 0.8, 0.7);
        }
        double power = pull.getY() > 0 ? CEILING_POWER : pull.getY() < 0 ? FLOOR_POWER : WALL_POWER;
        for (Falling each : hit) {
            cast.plain(Particle.CLOUD, each.place, 8, 0.3, 0.05);
            cast.plain(Particle.DUST, each.place, 10, 0.4, 0, DUST);
            cast.damage(each.mob, power);
        }
        return true;
    }

    /** Down is down again. */
    private void back(RelicCast cast, List<Falling> falling, Vector pull) {
        double[] seconds = new double[falling.size()];
        for (int i = 0; i < seconds.length; i++) {
            Falling each = falling.get(i);
            each.drop = each.body.getLocation();
            each.ground = pull.getY() < 0 ? each.drop.getY() : Math.min(each.drop.getY(), ground(cast, each.drop));
            double height = each.drop.getY() - each.ground;
            seconds[i] = height < 0.05 ? 0 : Math.sqrt(2 * height / GRAVITY);
            each.dropTicks = (int) Math.ceil(seconds[i] * 20);
        }
        cast.fx("back", mobs(falling), seconds);
    }

    private void drop(RelicCast cast, Falling each, Vector pull, int age) {
        if (each.landed) {
            return;
        }
        if (age <= each.dropTicks) {
            double t = age / 20.0;
            move(cast, each, each.drop.toVector().setY(Math.max(each.ground, each.drop.getY() - GRAVITY * t * t / 2)));
            return;
        }
        each.landed = true;
        if (pull.getY() > 0) {
            cast.plain(Particle.CLOUD, each.mob.getLocation(), 10, 0.3, 0.05);
            cast.damage(each.mob, LANDING_POWER);
        }
        if (cast.reaches(each.mob)) {
            // Without the push of that damage: it lies where it fell.
            each.body.setVelocity(new Vector());
            skills.hold.daze(each.mob, DAZE_TICKS);
        }
    }
}
