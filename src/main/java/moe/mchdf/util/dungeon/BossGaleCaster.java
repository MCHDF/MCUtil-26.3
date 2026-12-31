package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Breeze;
import org.bukkit.entity.BreezeWindCharge;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 회오리 술사 (middle zone): a breeze that jumps about and shoots as breezes do, but never rises more than
 * four blocks above the floor. It fires three wind charges in a row and sends slow whirlwind pillars after
 * the players that push them away. From 66%: three pillars and two small breezes. From 33%: it pulls
 * everyone toward the middle of the room and blows the middle up, so the players must run outward.
 * Awakened: the blast sends wind charges in eight directions. None of its wind throws a player higher than a
 * small hop ({@link #LIFT}; for the wind charges see {@link DungeonManager#onGust}).
 */
final class BossGaleCaster extends BossFight {

    private static final double SCALE = 1.5;
    private static final double VANILLA_DAMAGE = 0.5;
    private static final double BURST_DAMAGE = 0.8;
    private static final double BURST_SPEED = 1.1;
    private static final int BURST_GAP = 6;
    private static final int PILLAR_TICKS = 200;
    private static final double PILLAR_SPEED = 0.2;
    private static final double PILLAR_RADIUS = 1.2;
    private static final double PILLAR_DAMAGE = 0.5;
    private static final double PILLAR_PUSH = 0.6;
    private static final int VORTEX_TICKS = 24;
    private static final double VORTEX_RADIUS = 4.5;
    private static final double VORTEX_DAMAGE = 1.5;
    private static final double VORTEX_PUSH = 1.0;
    /** How far up the wind throws a player: a small hop. Any higher and they spend the fight in the air. */
    private static final double LIFT = 0.3;
    /** The pull is a nudge every few ticks: a velocity sent every step would pin the players in place. */
    private static final double VORTEX_PULL = 0.12;
    private static final int VORTEX_PULL_EVERY = 8;

    private int pillars;
    /** Per player: the fight's age from which a pillar may push them again. */
    private final Map<UUID, Integer> pushed = new HashMap<>();

    BossGaleCaster(Spec spec) {
        super(spec);
        debris = Material.CALCITE;
    }

    @Override
    Mob spawnBody(Location at) {
        heightLimit = 4;
        landEvery = 160;
        landFor = 60;
        return spawn(Breeze.class, at, breeze -> {
            base(breeze, Attribute.SCALE, SCALE);
            vanillaDamage(breeze, VANILLA_DAMAGE);
        });
    }

    @Override
    boolean deflectsProjectiles() {
        return true;
    }

    @Override
    void patterns() {
        pattern("burst", "바람 탄 3연사").weight(4).cooldown(80).glow(BossPattern.RANGED)
                .sound(Sound.ENTITY_BREEZE_CHARGE, 0.8f)
                .active(BURST_GAP * 2 + STEP)
                .onTelegraph(elapsed -> world.spawnParticle(Particle.CLOUD, body.getEyeLocation(), 4, 0.5, 0.5, 0.5, 0.01))
                .onActive(elapsed -> {
                    if (elapsed % BURST_GAP == 0) {
                        shootWind();
                    }
                    return true;
                });
        pattern("pillars", "회오리 기둥").weight(3).cooldown(200).glow(BossPattern.RANGED)
                .sound(Sound.ENTITY_BREEZE_WHIRL, 0.7f)
                .when(() -> pillars == 0)
                .onFire(() -> {
                    int count = phase >= 2 ? 3 : 2;
                    for (int i = 0; i < count; i++) {
                        pillar(spotAwayFromPlayers(5, 2));
                    }
                });
        pattern("vortex", "빨아들이기").fromPhase(3).weight(4).cooldown(220).telegraph(VORTEX_TICKS).big()
                .glow(BossPattern.BIG).sound(Sound.ENTITY_BREEZE_INHALE, 0.6f)
                .onStart(() -> {
                    Location middle = center();
                    strike(middle, VORTEX_RADIUS, telegraphLength(), VORTEX_DAMAGE, player -> knock(player, middle, VORTEX_PUSH, LIFT),
                            () -> explode(middle));
                })
                .onTelegraph(elapsed -> pull(center(), elapsed % VORTEX_PULL_EVERY == 0));
    }

    @Override
    void onPhase(int phase) {
        if (phase == 2) {
            for (int i = 0; i < 2; i++) {
                summon(Breeze.class, spotAwayFromPlayers(5, 2), "작은 회오리", 1, 0.5, breeze -> base(breeze, Attribute.SCALE, 0.6));
            }
        }
    }

    private void shootWind() {
        Player target = valid(focus) ? focus : nearest();
        if (target == null) {
            return;
        }
        Vector velocity = target.getLocation().add(0, 1, 0).toVector().subtract(body.getEyeLocation().toVector());
        if (velocity.lengthSquared() < 0.01) {
            return;
        }
        shoot(body, BreezeWindCharge.class, velocity.normalize().multiply(BURST_SPEED), "wind", BURST_DAMAGE, null);
        world.playSound(body.getLocation(), Sound.ENTITY_BREEZE_SHOOT, 1.2f, 1f);
    }

    /** A whirlwind that drifts after the nearest player and pushes away whoever it touches. */
    private void pillar(Location start) {
        pillars++;
        Location at = start.clone();
        every(elapsed -> {
            if (elapsed >= PILLAR_TICKS) {
                pillars--;
                return false;
            }
            Player target = nearest(at);
            if (target != null) {
                Vector step = flatDirection(at, target.getLocation()).multiply(PILLAR_SPEED);
                if (flatDistance(at, target.getLocation()) > PILLAR_SPEED) {
                    at.add(step);
                }
            }
            for (double y = 0.2; y < 4; y += 0.5) {
                double angle = elapsed * 0.4 + y * 1.3;
                world.spawnParticle(Particle.CLOUD, at.getX() + Math.cos(angle) * 0.6, at.getY() + y,
                        at.getZ() + Math.sin(angle) * 0.6, 1, 0, 0, 0, 0);
            }
            if (elapsed % 10 == 0) {
                // A ring of wind climbs the pillar, one height at a time.
                DisplayFx.pulse(at.clone().add(0, (elapsed / 10) % 4, 0), PILLAR_RADIUS, Material.WHITE_STAINED_GLASS, BossFx.WHITE);
            }
            for (Player player : targets()) {
                Location feet = player.getLocation();
                if (flatDistance(feet, at) <= PILLAR_RADIUS && feet.getY() - at.getY() < 3
                        && age >= pushed.getOrDefault(player.getUniqueId(), 0)) {
                    pushed.put(player.getUniqueId(), age + 30);
                    hurt(player, PILLAR_DAMAGE);
                    knock(player, at, PILLAR_PUSH, LIFT);
                    world.playSound(feet, Sound.ENTITY_BREEZE_WIND_BURST, 1f, 1.2f);
                }
            }
            return true;
        });
    }

    /** Drags the fighters toward the middle while the vortex is announced; particles flow the same way. */
    private void pull(Location middle, boolean nudge) {
        for (Player player : targets()) {
            Location at = player.getLocation();
            if (nudge && flatDistance(at, middle) > 1) {
                player.setVelocity(player.getVelocity().add(flatDirection(at, middle).multiply(VORTEX_PULL)));
            }
        }
        for (int i = 0; i < 10; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = 3 + random.nextDouble() * 6;
            Location from = middle.clone().add(Math.cos(angle) * distance, 0.3 + random.nextDouble() * 1.5, Math.sin(angle) * distance);
            Vector toward = flatDirection(from, middle);
            // Count 0 makes the offset a direction and the last number the speed.
            world.spawnParticle(Particle.CLOUD, from, 0, toward.getX(), 0, toward.getZ(), 0.45);
        }
    }

    private void explode(Location middle) {
        world.playSound(middle, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 1.2f);
        world.spawnParticle(Particle.GUST_EMITTER_LARGE, middle.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
        DisplayFx.burst(middle.clone().add(0, 1, 0), Material.WIND_CHARGE, 10, VORTEX_RADIUS, 1.2f);
        DisplayFx.shockwave(middle.clone().add(0, 1.2, 0), VORTEX_RADIUS * 1.5, Material.WHITE_STAINED_GLASS, BossFx.WHITE);
        if (awakened) {
            Location from = middle.clone().add(0, 1.2, 0);
            for (int i = 0; i < 8; i++) {
                double angle = Math.PI * 2 * i / 8;
                Vector direction = new Vector(Math.cos(angle), 0, Math.sin(angle));
                shootFrom(from.clone().add(direction.clone().multiply(1.5)), BreezeWindCharge.class,
                        direction.multiply(BURST_SPEED * 0.7), "wind", BURST_DAMAGE, null);
            }
        }
    }
}
