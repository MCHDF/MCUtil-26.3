package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * 메아리 조각: a wave of sound runs through the room and hurts what is near. Every mob it has touched is seen
 * behind pillars too, and rings on: all of them at once, a little damage each time.
 */
final class RelicEchoShard extends RelicSkill {

    /** Blocks per second. */
    static final double WAVE_SPEED = 13;
    /** The wave has left the room by then; mobs that appear later were never heard. */
    private static final int WAVE_TICKS = 44;
    static final int RINGS = 5;
    static final int RING_GAP = 40;
    static final double RING_POWER = 0.1;

    RelicEchoShard(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.ECHO_SHARD);
    }

    @Override
    void act(String act, double[] n, int target) {
        if (!act.equals("use") || !ready()) {
            return;
        }
        cool();
        RelicCast cast = cast();
        Location at = player.getLocation().add(0, 0.8, 0);
        cast.fx("use", at.getX(), at.getY(), at.getZ(), WAVE_SPEED, RelicUse.ECHO_RADIUS, RING_GAP / 20.0, RINGS);
        cast.plain(Particle.SONIC_BOOM, at, 1, 0, 0);
        cast.sound(at, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.7, 1.3);
        // The vanilla outline shows on every screen, so it is only lit when somebody has nothing else to see by.
        boolean outline = cast.watchedPlainly();
        Set<LivingEntity> heard = Collections.newSetFromMap(new IdentityHashMap<>());
        cast.every(age -> {
            if (age <= WAVE_TICKS) {
                List<LivingEntity> met = new ArrayList<>();
                for (LivingEntity mob : cast.mobs()) {
                    double distance = mob.getLocation().distance(at);
                    if (distance <= WAVE_SPEED * age / 20 && heard.add(mob)) {
                        met.add(mob);
                        if (outline) {
                            mob.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, RING_GAP * RINGS, 0, false, false));
                        }
                        if (distance <= RelicUse.ECHO_RADIUS) {
                            cast.damage(mob, RelicUse.ECHO_POWER);
                        }
                    }
                }
                if (!met.isEmpty()) {
                    cast.fx("heard", met);
                }
            }
            if (age % RING_GAP == 0) {
                ring(cast, heard, age / RING_GAP);
            }
            return age < RING_GAP * RINGS;
        });
    }

    private void ring(RelicCast cast, Set<LivingEntity> heard, int count) {
        heard.removeIf(mob -> !cast.reaches(mob));
        if (heard.isEmpty()) {
            return;
        }
        cast.fx("ring", heard, count, RINGS);
        for (LivingEntity mob : List.copyOf(heard)) {
            cast.plain(Particle.SCULK_CHARGE_POP, RelicCast.chest(mob), 8, 0.3, 0.02);
            cast.damage(mob, RING_POWER);
        }
        cast.sound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8, 0.7 + 0.1 * count);
    }
}
