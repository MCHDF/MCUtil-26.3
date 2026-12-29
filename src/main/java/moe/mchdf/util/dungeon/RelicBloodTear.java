package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 핏빛 눈물: for a while, part of what the player's weapon takes from a mob flows back to them. */
final class RelicBloodTear extends RelicSkill {

    private @Nullable RelicCast tear;
    private int until;

    RelicBloodTear(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.BLOOD_TEAR);
    }

    @Override
    void act(String act, double[] n, int target) {
        if (!act.equals("use") || !ready()) {
            return;
        }
        cool();
        RelicCast cast = cast();
        tear = cast;
        until = RelicCast.now() + RelicUse.TEAR_TICKS;
        cast.fx("use", RelicUse.TEAR_TICKS / 20.0);
        cast.sound(player.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.8, 1.4);
        cast.every(age -> age < RelicUse.TEAR_TICKS);
    }

    @Override
    void afterHit(DungeonModule.Hit hit) {
        if (tear == null || RelicCast.now() >= until || hit.damage <= 0) {
            return;
        }
        double healed = api.heal(player, RelicUse.dealt(api, hit) * RelicUse.TEAR_LIFESTEAL);
        Location chest = RelicCast.chest(hit.victim);
        tear.fx("flow", List.of(hit.victim), healed, chest.getX(), chest.getY(), chest.getZ());
        tear.plain(Particle.DAMAGE_INDICATOR, chest, 3, 0.2, 0.05);
    }

    @Override
    void stop() {
        super.stop();
        if (tear != null) {
            tear.end();
        }
    }
}
