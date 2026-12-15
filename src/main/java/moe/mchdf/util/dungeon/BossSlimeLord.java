package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.AbstractCubeMob;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.util.Vector;

/**
 * 끈적 군주 (shallow zone): a size-6 slime that hops after the players as slimes do (touching it hurts) and
 * jumps onto a marked circle with a shockwave. Every quarter of its health that is cut off throws out two
 * small slimes. From 50% it shrinks to size 4, gets faster and jumps twice in a row. Awakened it is a magma
 * cube, and where it lands the floor burns for 3 seconds.
 */
final class BossSlimeLord extends BossFight {

    private static final int SIZE = 6;
    private static final int SIZE_LATE = 4;
    private static final double LATE_SPEED = 0.5;
    private static final double CONTACT_DAMAGE = 0.75;
    private static final double SLAM_RADIUS = 3;
    private static final double SLAM_DAMAGE = 1.25;
    private static final int JUMP_TICKS = 14;
    private static final double SPLIT_EVERY = 0.25;
    private static final int SPLIT_COUNT = 2;
    private static final int SPLIT_SIZE = 2;
    private static final double SPLIT_DAMAGE = 0.5;
    private static final int FIRE_TICKS = 60;
    private static final double FIRE_DAMAGE = 0.5;
    private static final NamespacedKey SPEED_KEY = new NamespacedKey("mcutil", "boss_slime_speed");

    private int splits;
    private Location landing;

    BossSlimeLord(Spec spec) {
        super(spec);
        debris = awakened ? Material.MAGMA_BLOCK : Material.SLIME_BLOCK;
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(cube(), at, slime -> {
            slime.setSize(SIZE);
            vanillaDamage(slime, CONTACT_DAMAGE);
        });
    }

    /** The awakened form and its pieces are magma cubes. */
    private Class<? extends AbstractCubeMob> cube() {
        return awakened ? MagmaCube.class : Slime.class;
    }

    @Override
    void patterns() {
        pattern("slam", "내려찍기 점프").weight(1).cooldown(60).big().glow(BossPattern.BIG)
                .sound(Sound.ENTITY_SLIME_SQUISH, 0.5f)
                .repeats(() -> phase >= 2 ? 2 : 1)
                .onStart(this::markLanding)
                .onTelegraph(elapsed -> {
                    if (elapsed == Math.max(STEP, telegraphLength() - JUMP_TICKS)) {
                        world.playSound(body.getLocation(), Sound.ENTITY_SLIME_JUMP, 1.4f, 0.6f);
                        leap(landing, Math.min(JUMP_TICKS, telegraphLength() - STEP), null);
                    }
                });
    }

    private void markLanding() {
        Location target = valid(focus) ? focus.getLocation() : body.getLocation();
        landing = clamp(target, 1.5);
        Location at = landing;
        strike(at, SLAM_RADIUS, telegraphLength(), SLAM_DAMAGE, player -> knock(player, at, 0.7, 0.55), () -> {
            world.playSound(at, awakened ? Sound.ENTITY_MAGMA_CUBE_SQUISH : Sound.ENTITY_SLIME_ATTACK, 1.6f, 0.5f);
            DisplayFx.burst(at.clone().add(0, 0.4, 0), awakened ? Material.MAGMA_CREAM : Material.SLIME_BALL, 12, SLAM_RADIUS, 0.8f);
            if (awakened) {
                puddle(at, SLAM_RADIUS, FIRE_TICKS, Material.MAGMA_BLOCK);
                hazard(at, SLAM_RADIUS, FIRE_TICKS, 20, player -> {
                    player.setFireTicks(Math.max(player.getFireTicks(), 40));
                    hurt(player, FIRE_DAMAGE);
                }, spot -> BossFx.disc(spot, SLAM_RADIUS, Particle.FLAME, 12));
            }
        });
    }

    @Override
    void onPhase(int phase) {
        if (phase == 2 && body instanceof AbstractCubeMob slime) {
            slime.setSize(SIZE_LATE);
            modify(slime, Attribute.MOVEMENT_SPEED, SPEED_KEY, LATE_SPEED);
            world.playSound(slime.getLocation(), Sound.ENTITY_SLIME_SQUISH, 1.5f, 1.4f);
        }
    }

    @Override
    void onDamaged(Player attacker, double amount) {
        int quarters = (int) Math.floor((1 - health / maxHealth) / SPLIT_EVERY + 1.0e-9);
        while (splits < quarters && splits < (int) (1 / SPLIT_EVERY) - 1) {
            splits++;
            later(STEP, this::split);
        }
    }

    /** Two small ones burst out of the body. */
    private void split() {
        Location at = body.getLocation().add(0, 0.5, 0);
        world.playSound(at, Sound.ENTITY_SLIME_SQUISH_SMALL, 1.5f, 0.8f);
        DisplayFx.burst(at, awakened ? Material.MAGMA_CREAM : Material.SLIME_BALL, 6, 1.5, 0.6f);
        for (int i = 0; i < SPLIT_COUNT; i++) {
            AbstractCubeMob small = summon(cube(), at, awakened ? "용암 조각" : "끈적 조각", 0.5, SPLIT_DAMAGE,
                    slime -> slime.setSize(SPLIT_SIZE));
            if (small != null) {
                double angle = random.nextDouble() * Math.PI * 2;
                small.setVelocity(new Vector(Math.cos(angle) * 0.4, 0.45, Math.sin(angle) * 0.4));
            }
        }
    }
}
