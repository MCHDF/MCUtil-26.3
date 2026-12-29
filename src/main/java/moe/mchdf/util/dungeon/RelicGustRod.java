package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** 돌풍 막대: a wall of wind races outwards and throws every mob it meets into the air. */
final class RelicGustRod extends RelicSkill {

    static final int WAVE_TICKS = 20;
    /** Mobs go up higher than without the mod, whose players do not see them tumble. */
    private static final double LIFT = 0.6;
    private static final int DAZE_TICKS = 24;

    RelicGustRod(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.GUST_ROD);
    }

    @Override
    void act(String act, double[] n, int target) {
        if (!act.equals("use") || !ready()) {
            return;
        }
        cool();
        RelicCast cast = cast();
        Location at = player.getLocation();
        cast.fx("use", at.getX(), at.getY(), at.getZ(), RelicUse.GUST_RADIUS, WAVE_TICKS / 20.0);
        cast.plain(Particle.GUST, at.clone().add(0, 1, 0), 6, 1.2, 0);
        cast.sound(at, Sound.ENTITY_BREEZE_WIND_BURST, 1, 1);
        Set<LivingEntity> blown = Collections.newSetFromMap(new IdentityHashMap<>());
        cast.every(age -> {
            double left = 1 - (double) age / WAVE_TICKS;
            double reach = RelicUse.GUST_RADIUS * (1 - left * left * left);
            List<LivingEntity> met = new ArrayList<>();
            for (LivingEntity mob : cast.mobs(at, reach)) {
                if (blown.add(mob)) {
                    met.add(mob);
                    blow(cast, mob, at);
                }
            }
            if (!met.isEmpty()) {
                cast.fx("hit", met);
            }
            return age < WAVE_TICKS;
        });
    }

    private void blow(RelicCast cast, LivingEntity mob, Location from) {
        Vector away = mob.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (away.lengthSquared() < 1.0E-4) {
            away = new Vector(1, 0, 0);
        }
        away.normalize().multiply(RelicUse.GUST_PUSH);
        if (api.isBoss(mob)) {
            mob.setVelocity(away.multiply(RelicUse.GUST_BOSS_FACTOR).setY(RelicUse.GUST_LIFT * RelicUse.GUST_BOSS_FACTOR));
        } else {
            cast.fling(mob, away.setY(LIFT), DAZE_TICKS);
        }
    }
}
