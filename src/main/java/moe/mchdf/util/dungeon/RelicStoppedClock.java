package moe.mchdf.util.dungeon;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 멈춘 시계: time stands still for the mobs around. Blows on them leave only a cut, and when time goes on all of
 * them land at once. A boss stops for a second only, and what hits it lands as ever.
 */
final class RelicStoppedClock extends RelicSkill {

    /** The hands turn for this long before they stop. */
    static final int WIND_TICKS = 11;

    private @Nullable RelicCast stopped;
    /** The stopped mobs and what each player has dealt them meanwhile. */
    private final Map<LivingEntity, Map<UUID, Double>> cuts = new IdentityHashMap<>();

    RelicStoppedClock(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.STOPPED_CLOCK);
    }

    @Override
    void act(String act, double[] n, int target) {
        if (!act.equals("use") || !ready()) {
            return;
        }
        cool();
        RelicCast cast = cast();
        stopped = cast;
        Location at = player.getLocation();
        cast.fx("use", at.getX(), at.getY(), at.getZ(), RelicUse.CLOCK_RADIUS, WIND_TICKS / 20.0, RelicUse.CLOCK_TICKS / 20.0);
        cast.sound(at, Sound.BLOCK_BELL_RESONATE, 1, 1.6);
        cast.after(WIND_TICKS, () -> halt(cast, at));
        cast.after(WIND_TICKS + RelicUse.CLOCK_TICKS, () -> goOn(cast));
        cast.onEnd(() -> goOn(cast));
    }

    private void halt(RelicCast cast, Location at) {
        List<LivingEntity> mobs = cast.mobs(at, RelicUse.CLOCK_RADIUS);
        double[] seconds = new double[mobs.size()];
        for (int i = 0; i < seconds.length; i++) {
            LivingEntity mob = mobs.get(i);
            boolean boss = api.isBoss(mob);
            skills.hold.stop(mob, boss ? RelicUse.CLOCK_BOSS_TICKS : RelicUse.CLOCK_TICKS + 1);
            seconds[i] = (boss ? RelicUse.CLOCK_BOSS_TICKS : RelicUse.CLOCK_TICKS) / 20.0;
            if (!boss) {
                cuts.put(mob, new HashMap<>());
            }
        }
        cast.fx("stop", mobs, seconds);
        cast.sound(at, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 0.8, 0.6);
        cast.plain(Particle.END_ROD, at.clone().add(0, 1, 0), 60, RelicUse.CLOCK_RADIUS / 3, 0.01);
    }

    /** Keeps the damage of a hit until time goes on. False when this clock did not stop the mob. */
    boolean keep(Player attacker, LivingEntity mob, double damage) {
        Map<UUID, Double> cut = cuts.get(mob);
        if (cut == null || stopped == null) {
            return false;
        }
        cut.merge(attacker.getUniqueId(), damage, Double::sum);
        stopped.fx("cut", List.of(mob), damage);
        stopped.plain(Particle.ENCHANTED_HIT, RelicCast.chest(mob), 6, 0.3, 0.1);
        return true;
    }

    private void goOn(RelicCast cast) {
        Map<LivingEntity, Map<UUID, Double>> dealt = new IdentityHashMap<>(cuts);
        cuts.clear();
        List<LivingEntity> burst = new ArrayList<>();
        dealt.forEach((mob, cut) -> {
            skills.hold.release(mob);
            if (!cut.isEmpty() && mob.isValid()) {
                burst.add(mob);
            }
        });
        cast.fx("go", burst);
        if (!burst.isEmpty()) {
            cast.sound(burst.getFirst().getLocation(), Sound.BLOCK_GLASS_BREAK, 1, 0.7);
        }
        for (LivingEntity mob : burst) {
            cast.plain(Particle.CRIT, RelicCast.chest(mob), 16, 0.4, 0.3);
            dealt.get(mob).forEach((id, damage) -> {
                Player attacker = Bukkit.getPlayer(id);
                if (attacker != null && api.run(attacker) == run && !api.isDown(attacker)) {
                    api.damage(attacker, mob, damage);
                }
            });
        }
    }

    @Override
    void stop() {
        super.stop();
        if (stopped != null) {
            stopped.end();
        }
    }
}
