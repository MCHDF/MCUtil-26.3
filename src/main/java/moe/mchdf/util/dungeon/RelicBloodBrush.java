package moe.mchdf.util.dungeon;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 피의 붓: the player paints on their view, their client reads the shape. A ring binds the mobs it goes round, a
 * line cuts those along it, a zigzag calls lightning on them. The client sends the stroke as directions from the
 * player's eyes; which mobs it touches is decided here.
 */
final class RelicBloodBrush extends RelicSkill {

    enum Shape { RING, CUT, BOLT }

    /** The brush runs dry after this long. */
    static final int LONGEST_TICKS = 80;
    /** Putting the brush away unused costs this much, or its slowness could be had for ever. */
    private static final int UNUSED_COOLDOWN = 100;
    private static final int UNUSED_FREE_TICKS = 6;
    private static final int LEAST_POINTS = 6;
    private static final int MOST_POINTS = 40;

    private static final double SLOW_RANGE = 14;
    private static final int SLOW_LEVEL = 5;
    private static final int SLOW_BOSS_LEVEL = 1;

    static final double RING_RANGE = 16;
    static final double RING_POWER = 0.5;
    static final int BIND_TICKS = 52;
    static final int BIND_BOSS_TICKS = 17;
    static final double CUT_RANGE = 14;
    static final double CUT_POWER = 2;
    static final double BOLT_RANGE = 18;
    static final double BOLT_POWER = 1.8;
    /** From the stroke to the blow of a cut and of the lightning. */
    static final int BLOW_TICKS = 2;

    // How near a mob has to be to the stroke, as the tangent of the angle between them.
    private static final double RING_REACH = 1.05;
    private static final double CUT_REACH = 0.18;
    private static final double BOLT_REACH = 0.22;
    /** Half a mob's width: a near mob is easier to touch. */
    private static final double MOB_REACH = 0.3;
    /** The ends of a ring may be this share of its length apart. */
    private static final double RING_GAP = 0.3;
    private static final Particle.DustOptions BLOOD = new Particle.DustOptions(Color.fromRGB(0xC4001C), 1.4f);

    RelicBloodBrush(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.BLOOD_BRUSH);
    }

    @Override
    void act(String act, double[] n, int target) {
        switch (act) {
            case "aim" -> {
                RelicCast cast = aim();
                if (cast != null) {
                    cast.sound(player.getLocation(), Sound.ITEM_BRUSH_BRUSHING_GENERIC, 1, 0.6);
                }
            }
            case "cancel" -> putAway();
            case "draw" -> draw(n);
            default -> {
            }
        }
    }

    @Override
    void tick(int now) {
        RelicCast cast = aiming();
        if (cast == null) {
            return;
        }
        if (aimedFor() >= LONGEST_TICKS) {
            putAway();
            return;
        }
        if (aimedFor() % 4 == 0) {
            for (LivingEntity mob : cast.mobs(player.getLocation(), SLOW_RANGE)) {
                mob.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 8,
                        api.isBoss(mob) ? SLOW_BOSS_LEVEL : SLOW_LEVEL, false, false));
            }
            cast.plain(Particle.DUST, player.getEyeLocation().add(player.getLocation().getDirection()), 5, 0.2, 0, BLOOD);
        }
    }

    private void putAway() {
        if (aiming() != null && aimedFor() > UNUSED_FREE_TICKS) {
            cool(UNUSED_COOLDOWN);
        }
        cancel();
    }

    @Override
    void stop() {
        putAway();
    }

    private void draw(double[] n) {
        RelicCast cast = letGo();
        if (cast == null) {
            return;
        }
        Stroke stroke = Stroke.read(n);
        if (stroke == null) {
            cast.end();
            cool(UNUSED_COOLDOWN);
            refuse("그림을 알아볼 수 없어요.");
            return;
        }
        cool();
        Location eye = player.getEyeLocation();
        List<LivingEntity> touched = touched(cast, eye, stroke);
        double[] numbers = new double[4 + stroke.points.size() * 3];
        numbers[0] = stroke.shape.ordinal();
        numbers[1] = eye.getX();
        numbers[2] = eye.getY();
        numbers[3] = eye.getZ();
        for (int i = 0; i < stroke.points.size(); i++) {
            Vector point = stroke.points.get(i);
            numbers[4 + i * 3] = point.getX();
            numbers[5 + i * 3] = point.getY();
            numbers[6 + i * 3] = point.getZ();
            cast.plain(Particle.DUST, eye.clone().add(point.clone().multiply(3)), 2, 0.05, 0, BLOOD);
        }
        cast.fx("draw", touched, numbers);
        switch (stroke.shape) {
            case RING -> bind(cast, touched);
            case CUT -> cast.after(BLOW_TICKS, () -> cut(cast, touched));
            case BOLT -> cast.after(BLOW_TICKS, () -> strike(cast, touched));
        }
    }

    private List<LivingEntity> touched(RelicCast cast, Location eye, Stroke stroke) {
        double range = switch (stroke.shape) {
            case RING -> RING_RANGE;
            case CUT -> CUT_RANGE;
            case BOLT -> BOLT_RANGE;
        };
        List<LivingEntity> touched = new ArrayList<>();
        for (LivingEntity mob : cast.mobs(eye, range)) {
            // Lightning comes from above: a pillar in between is no shelter from it.
            if (stroke.touches(RelicCast.chest(mob).toVector().subtract(eye.toVector()))
                    && (stroke.shape == Shape.BOLT || RelicCast.sees(eye, mob))) {
                touched.add(mob);
            }
        }
        return touched;
    }

    private void bind(RelicCast cast, List<LivingEntity> mobs) {
        cast.sound(player.getLocation(), Sound.ENTITY_EVOKER_CAST_SPELL, 1, 0.7);
        for (LivingEntity mob : mobs) {
            cast.damage(mob, RING_POWER);
            if (mob.isValid() && !mob.isDead()) {
                // Without the push of that damage, which would only move it once it is free again.
                mob.setVelocity(new Vector());
                skills.hold.stop(mob, api.isBoss(mob) ? BIND_BOSS_TICKS : BIND_TICKS);
                cast.plain(Particle.DUST, RelicCast.chest(mob), 20, 0.4, 0, BLOOD);
            }
        }
    }

    private void cut(RelicCast cast, List<LivingEntity> mobs) {
        cast.sound(player.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1, 0.6);
        Vector away = player.getLocation().getDirection().setY(0);
        away = away.lengthSquared() < 1.0E-4 ? new Vector() : away.normalize().multiply(0.45);
        for (LivingEntity mob : mobs) {
            if (cast.reaches(mob)) {
                cast.damage(mob, CUT_POWER);
                cast.fling(mob, away.clone().setY(0.2), 8);
                cast.plain(Particle.SWEEP_ATTACK, RelicCast.chest(mob), 1, 0, 0);
            }
        }
    }

    private void strike(RelicCast cast, List<LivingEntity> mobs) {
        for (LivingEntity mob : mobs) {
            if (cast.reaches(mob)) {
                Location at = mob.getLocation();
                cast.sound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.8, 0.7);
                cast.plainLine(Particle.CRIMSON_SPORE, at.clone().add(0, 6, 0), at);
                cast.damage(mob, BOLT_POWER);
            }
        }
    }

    /** What was painted, flattened onto a plane in front of the eyes. */
    private static final class Stroke {
        final Shape shape;
        final List<Vector> points;
        private final Vector ahead;
        private final Vector right;
        private final Vector up;
        private final double[][] flat;
        private double middleX;
        private double middleY;
        private double radius;

        private Stroke(Shape shape, List<Vector> points, Vector ahead) {
            this.points = points;
            this.ahead = ahead;
            Vector side = ahead.clone().crossProduct(new Vector(0, 1, 0));
            this.right = side.lengthSquared() < 1.0E-6 ? new Vector(1, 0, 0) : side.normalize();
            this.up = right.clone().crossProduct(ahead).normalize();
            this.flat = new double[points.size()][];
            double length = 0;
            for (int i = 0; i < flat.length; i++) {
                flat[i] = flatten(points.get(i));
                middleX += flat[i][0] / flat.length;
                middleY += flat[i][1] / flat.length;
                length += i == 0 ? 0 : Math.hypot(flat[i][0] - flat[i - 1][0], flat[i][1] - flat[i - 1][1]);
            }
            for (double[] point : flat) {
                radius += Math.hypot(point[0] - middleX, point[1] - middleY) / flat.length;
            }
            double[] first = flat[0];
            double[] last = flat[flat.length - 1];
            boolean closed = Math.hypot(first[0] - last[0], first[1] - last[1]) < length * RING_GAP;
            this.shape = shape == Shape.RING && !closed ? Shape.CUT : shape;
        }

        /** The stroke in a message (its shape, then directions), or null when it cannot be one. */
        static @Nullable Stroke read(double[] n) {
            int count = (n.length - 1) / 3;
            if (count < LEAST_POINTS || count > MOST_POINTS || n[0] < 0 || n[0] >= Shape.values().length) {
                return null;
            }
            List<Vector> points = new ArrayList<>();
            Vector ahead = new Vector();
            for (int i = 0; i < count; i++) {
                Vector point = direction(n, 1 + i * 3);
                if (point == null) {
                    return null;
                }
                points.add(point);
                ahead.add(point);
            }
            if (ahead.length() < count * 0.5) {
                return null;
            }
            ahead.normalize();
            // Nobody paints behind their back: everything lies within one view.
            for (Vector point : points) {
                if (point.dot(ahead) < 0.3) {
                    return null;
                }
            }
            return new Stroke(Shape.values()[(int) n[0]], points, ahead);
        }

        private double[] flatten(Vector direction) {
            double depth = direction.dot(ahead);
            return new double[]{direction.dot(right) / depth, direction.dot(up) / depth};
        }

        /** Whether the stroke touches (or, for a ring, goes round) what lies that way from the eyes. */
        boolean touches(Vector way) {
            double depth = way.dot(ahead);
            if (depth < 0.5) {
                return false;
            }
            double[] at = flatten(way);
            double slack = MOB_REACH / depth;
            if (shape == Shape.RING) {
                return Math.hypot(at[0] - middleX, at[1] - middleY) <= radius * RING_REACH + slack;
            }
            double reach = (shape == Shape.CUT ? CUT_REACH : BOLT_REACH) + slack;
            for (int i = 1; i < flat.length; i++) {
                if (distance(at, flat[i - 1], flat[i]) <= reach) {
                    return true;
                }
            }
            return false;
        }

        private static double distance(double[] at, double[] a, double[] b) {
            double dx = b[0] - a[0];
            double dy = b[1] - a[1];
            double square = dx * dx + dy * dy;
            double along = square < 1.0E-9 ? 0 : Math.clamp(((at[0] - a[0]) * dx + (at[1] - a[1]) * dy) / square, 0, 1);
            return Math.hypot(at[0] - a[0] - dx * along, at[1] - a[1] - dy * along);
        }
    }
}
