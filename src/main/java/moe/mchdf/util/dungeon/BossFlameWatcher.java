package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.SmallFireball;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 화염 감시자 (deep zone): a blaze that hovers a little above the floor, never more than four blocks up,
 * and comes down for three seconds out of every eight, glowing yellow: the moment for melee weapons. It
 * throws three fireballs at marked spots and raises three pillars of fire from red circles. From 66% two
 * small blazes join. From 33% it sits down and a line of fire turns around it, to be jumped over or run
 * ahead of. Awakened: the line has two arms.
 */
final class BossFlameWatcher extends BossFight {

    private static final double SCALE = 1.5;
    private static final double HEIGHT_LIMIT = 4;
    private static final int LAND_EVERY = 160;
    private static final int LAND_FOR = 60;
    private static final double HOVER_HEIGHT = 2.2;
    private static final double FLY_SPEED = 0.18;
    private static final double DRIFT_SPEED = 0.07;
    private static final double RANGE_NEAR = 5;
    private static final double RANGE_FAR = 10;
    private static final int FIREBALL_COUNT = 3;
    private static final int FIREBALL_GAP = 8;
    private static final double FIREBALL_RADIUS = 1.6;
    private static final double FIREBALL_DAMAGE = 0.9;
    private static final double FIREBALL_SCATTER = 2.5;
    /** The fireball itself is only seen: it leaves this long before its spot fires, at this speed. */
    private static final int FIREBALL_LEAD = 10;
    private static final double FIREBALL_SPEED = 1.1;
    private static final int PILLAR_COUNT = 3;
    private static final double PILLAR_RADIUS = 2;
    private static final double PILLAR_DAMAGE = 1.1;
    private static final int BURN_TICKS = 60;
    private static final double HELPER_SCALE = 0.7;
    private static final double HELPER_HEALTH = 0.8;
    private static final double HELPER_DAMAGE = 0.4;
    private static final int WHEEL_TICKS = 180;
    private static final double WHEEL_LENGTH = 13;
    private static final double WHEEL_WIDTH = 0.8;
    /** Radians the line turns in one step at full speed (a turn in six seconds), and the ticks it takes to get there. */
    private static final double WHEEL_TURN = Math.PI * 2 / 60;
    private static final int WHEEL_RAMP = 30;
    private static final double WHEEL_DAMAGE = 0.8;
    /** Nobody right next to the blaze is burnt, and a jump this high clears the line. */
    private static final double WHEEL_INNER = 1.2;
    private static final double WHEEL_JUMP = 0.45;
    private static final int WHEEL_HIT_GAP = 20;

    private boolean landGlow;
    private final List<Line> arms = new ArrayList<>();
    private double wheelAngle;
    private final Map<UUID, Integer> burntAt = new HashMap<>();

    BossFlameWatcher(Spec spec) {
        super(spec);
        debris = Material.MAGMA_BLOCK;
    }

    @Override
    Mob spawnBody(Location at) {
        heightLimit = HEIGHT_LIMIT;
        landEvery = LAND_EVERY;
        landFor = LAND_FOR;
        return spawn(Blaze.class, at, blaze -> {
            base(blaze, Attribute.SCALE, SCALE);
            // It flies and shoots only as the fight says.
            stripGoals(blaze);
        });
    }

    @Override
    void patterns() {
        pattern("fireballs", "화염구 3연사").weight(4).cooldown(80).glow(BossPattern.RANGED)
                .sound(Sound.ENTITY_BLAZE_BURN, 1f)
                .when(() -> !landing())
                .active((FIREBALL_COUNT - 1) * FIREBALL_GAP + STEP)
                .onStart(this::markFireballs)
                .onTelegraph(elapsed -> {
                    hold();
                    world.spawnParticle(Particle.FLAME, body.getLocation().add(0, 1.2, 0), 6, 0.5, 0.7, 0.5, 0.01);
                })
                .onActive(elapsed -> {
                    hold();
                    return true;
                });
        pattern("pillars", "불기둥").weight(3).cooldown(110).glow(BossPattern.RANGED)
                .sound(Sound.ITEM_FIRECHARGE_USE, 0.6f)
                .when(() -> !landing())
                .onStart(this::markPillars)
                .onTelegraph(elapsed -> hold());
        pattern("wheel", "불꽃 바퀴").fromPhase(3).weight(4).cooldown(260).big().glow(BossPattern.BIG)
                .sound(Sound.ENTITY_BLAZE_AMBIENT, 0.5f)
                .when(() -> !landing())
                .active(WHEEL_TICKS)
                .onStart(this::startWheel)
                .onTelegraph(elapsed -> {
                    settle();
                    aimWheel();
                })
                .onActive(this::turnWheel)
                .onEnd(this::clearWheel)
                .onCancel(this::clearWheel);
    }

    @Override
    void onPhase(int phase) {
        if (phase == 2) {
            for (int i = 0; i < 2; i++) {
                summon(Blaze.class, spotAwayFromPlayers(5, 2), "작은 화염 감시자", HELPER_HEALTH, HELPER_DAMAGE,
                        blaze -> base(blaze, Attribute.SCALE, HELPER_SCALE));
            }
        }
    }

    // ---- 비행과 내려앉기 -------------------------------------------------------------------

    private boolean landing() {
        return age % LAND_EVERY < LAND_FOR;
    }

    /** Hovers within a bowshot of the nearest player, drifting sideways; during a landing it only sinks. */
    @Override
    void onIdle() {
        Player target = nearest();
        if (target == null) {
            return;
        }
        Location at = body.getLocation();
        Vector toward = flatDirection(at, target.getLocation());
        face(toward);
        boolean down = landing();
        Vector move = new Vector();
        if (!down) {
            double distance = flatDistance(at, target.getLocation());
            if (distance > RANGE_FAR) {
                move = toward.clone().multiply(FLY_SPEED);
            } else if (distance < RANGE_NEAR) {
                move = toward.clone().multiply(-FLY_SPEED);
            } else {
                move = rotate(toward, Math.PI / 2).multiply(DRIFT_SPEED);
            }
            if (!inside(at.clone().add(move.clone().multiply(8)), 1)) {
                move = flatDirection(at, center()).multiply(DRIFT_SPEED);
            }
        }
        body.setVelocity(move.setY(lift(down ? 0 : HOVER_HEIGHT)));
    }

    /** The upward speed that brings the blaze to this height above the floor. */
    private double lift(double height) {
        return Math.clamp((floorY() + height - body.getLocation().getY()) * 0.25, -0.3, 0.25);
    }

    /** Keeps the blaze in the air where it is while it announces an attack (it would sink otherwise). */
    private void hold() {
        body.setVelocity(new Vector(0, lift(HOVER_HEIGHT), 0));
    }

    @Override
    void onStep() {
        boolean free = state == State.IDLE || state == State.RECOVER;
        boolean down = landing() && free;
        if (down && (!landGlow || age % 20 == 0)) {
            landGlow = true;
            glow(BossPattern.MELEE);
        } else if (!down && landGlow) {
            landGlow = false;
            if (free) {
                glow(null);
            }
        }
    }

    /** Pushes the blaze to the floor. */
    private void settle() {
        if (body.getLocation().getY() > floorY() + 0.1) {
            body.setVelocity(new Vector(0, -0.4, 0));
        }
    }

    // ---- 화염구 3연사 ---------------------------------------------------------------------

    private void markFireballs() {
        Player target = valid(focus) ? focus : nearest();
        if (target == null) {
            return;
        }
        for (int i = 0; i < FIREBALL_COUNT; i++) {
            Location aim = target.getLocation();
            if (i > 0) {
                aim.add((random.nextDouble() - 0.5) * 2 * FIREBALL_SCATTER, 0, (random.nextDouble() - 0.5) * 2 * FIREBALL_SCATTER);
            }
            Location spot = clamp(aim, 0.5);
            int ticks = telegraphLength() + i * FIREBALL_GAP;
            strike(spot, FIREBALL_RADIUS, ticks, FIREBALL_DAMAGE, this::burn, () -> {
                world.playSound(spot, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.6f);
                DisplayFx.column(spot, Material.FIRE, FIREBALL_RADIUS * 0.6, 1.6, 4);
                DisplayFx.burst(spot.clone().add(0, 0.5, 0), Material.BLAZE_POWDER, 6, FIREBALL_RADIUS, 0.7f);
            });
            later(Math.max(0, ticks - FIREBALL_LEAD), () -> throwFireball(spot));
        }
    }

    private void throwFireball(Location spot) {
        Location from = body.getEyeLocation();
        Vector aim = spot.clone().add(0, 0.3, 0).toVector().subtract(from.toVector());
        if (aim.lengthSquared() < 0.01) {
            return;
        }
        // Damage 0: the marked spot hurts, not the ball.
        SmallFireball ball = shoot(body, SmallFireball.class, aim.normalize().multiply(FIREBALL_SPEED), "fireball", 0,
                shot -> shot.setIsIncendiary(false));
        later(30, () -> discard(ball));
        world.playSound(from, Sound.ENTITY_BLAZE_SHOOT, 1.4f, 1f);
    }

    @Override
    void onProjectileHit(Projectile projectile, String kind, ProjectileHitEvent event) {
        if (kind.equals("fireball")) {
            // It neither burns the player it touches nor the block it lands on.
            event.setCancelled(true);
            later(STEP, () -> discard(projectile));
        }
    }

    private void burn(Player player) {
        player.setFireTicks(Math.max(player.getFireTicks(), BURN_TICKS));
    }

    // ---- 불기둥 --------------------------------------------------------------------------

    private void markPillars() {
        List<Player> targets = targets();
        for (int i = 0; i < PILLAR_COUNT; i++) {
            Location spot = i < targets.size() ? onFloor(targets.get(i).getLocation()) : randomSpot(2);
            strike(spot, PILLAR_RADIUS, telegraphLength(), PILLAR_DAMAGE, this::burn, () -> {
                world.playSound(spot, Sound.ENTITY_BLAZE_SHOOT, 1.2f, 0.6f);
                DisplayFx.column(spot, Material.FIRE, PILLAR_RADIUS, 4, 10);
                every(elapsed -> {
                    for (double y = 0.2; y < 4; y += 0.6) {
                        world.spawnParticle(Particle.FLAME, spot.clone().add(0, y, 0), 2, PILLAR_RADIUS * 0.35, 0.2, PILLAR_RADIUS * 0.35, 0.01);
                    }
                    return elapsed < 10;
                });
            });
        }
    }

    // ---- 불꽃 바퀴 ------------------------------------------------------------------------

    private void startWheel() {
        clearWheel();
        wheelAngle = random.nextDouble() * Math.PI * 2;
        int count = awakened ? 2 : 1;
        for (int i = 0; i < count; i++) {
            arms.add(new Line(body.getLocation(), BossFx.DANGER, BossFx.RED, WHEEL_WIDTH));
        }
        aimWheel();
    }

    private Vector armDirection(int arm) {
        double angle = wheelAngle + Math.PI * 2 * arm / arms.size();
        return new Vector(Math.cos(angle), 0, Math.sin(angle));
    }

    private void aimWheel() {
        Location middle = onFloor(body.getLocation());
        for (int i = 0; i < arms.size(); i++) {
            arms.get(i).aim(middle, armDirection(i), WHEEL_LENGTH);
        }
    }

    /** Turns the line one step and burns whoever it passed over on the floor. */
    private boolean turnWheel(int elapsed) {
        settle();
        double turned = WHEEL_TURN * Math.min(1, (elapsed + STEP) / (double) WHEEL_RAMP);
        wheelAngle += turned;
        aimWheel();
        Location middle = onFloor(body.getLocation());
        for (int i = 0; i < arms.size(); i++) {
            Vector direction = armDirection(i);
            double length = arms.get(i).length;
            for (double d = 1; d <= length; d += 0.8) {
                world.spawnParticle(Particle.FLAME, middle.getX() + direction.getX() * d, middle.getY() + 0.25,
                        middle.getZ() + direction.getZ() * d, 1, 0.05, 0.08, 0.05, 0.005);
            }
            double armAngle = Math.atan2(direction.getZ(), direction.getX());
            for (Player player : targets()) {
                Location feet = player.getLocation();
                double distance = flatDistance(feet, middle);
                if (distance < WHEEL_INNER || distance > length + 0.3 || feet.getY() - floorY() > WHEEL_JUMP
                        || age < burntAt.getOrDefault(player.getUniqueId(), 0)) {
                    continue;
                }
                // How far the line is past the player, as an angle: it swept the last "turned" radians.
                double past = (armAngle - Math.atan2(feet.getZ() - middle.getZ(), feet.getX() - middle.getX())) % (Math.PI * 2);
                if (past < 0) {
                    past += Math.PI * 2;
                }
                double pad = WHEEL_WIDTH / 2 / distance;
                if (past <= turned + pad || past >= Math.PI * 2 - pad) {
                    burntAt.put(player.getUniqueId(), age + WHEEL_HIT_GAP);
                    hurt(player, WHEEL_DAMAGE);
                    burn(player);
                }
            }
        }
        if (elapsed % 20 == 0) {
            world.playSound(middle, Sound.BLOCK_FIRE_AMBIENT, 1.6f, 0.8f);
        }
        return true;
    }

    private void clearWheel() {
        arms.forEach(Line::remove);
        arms.clear();
    }
}
