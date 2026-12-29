package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 가시 껍데기: half of every blow is caught in a shell of light and leaves it again as thorns. */
final class RelicThornShell extends RelicSkill {

    /** From the blow to the thorns that answer it. */
    static final int THORN_DELAY = 2;

    private @Nullable RelicCast shell;
    private int until;

    RelicThornShell(RelicSkills skills, Player player, DungeonRun run) {
        super(skills, player, run, RelicType.THORN_SHELL);
    }

    @Override
    void act(String act, double[] n, int target) {
        if (!act.equals("use") || !ready()) {
            return;
        }
        cool();
        RelicCast cast = cast();
        shell = cast;
        until = RelicCast.now() + RelicUse.THORN_TICKS;
        cast.fx("use", RelicUse.THORN_TICKS / 20.0);
        cast.sound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_TURTLE, 1, 0.8);
        // Keeps the cast alive while the shell is up.
        cast.every(age -> age < RelicUse.THORN_TICKS + THORN_DELAY);
    }

    @Override
    void onHurt(DungeonModule.Hurt hurt) {
        RelicCast cast = shell;
        if (cast == null || RelicCast.now() >= until || hurt.damage <= 0) {
            return;
        }
        double blocked = hurt.damage * RelicUse.THORN_BLOCK;
        hurt.damage -= blocked;
        LivingEntity attacker = hurt.attacker != null && cast.reaches(hurt.attacker) ? hurt.attacker : null;
        cast.fx("block", attacker == null ? List.of() : List.of(attacker), blocked);
        Location at = player.getLocation().add(0, 1, 0);
        cast.sound(at, Sound.ITEM_SHIELD_BLOCK, 0.7, 1.5);
        cast.plain(Particle.CRIT, at, 8, 0.4, 0.1);
        if (attacker != null) {
            cast.after(THORN_DELAY, () -> {
                if (cast.reaches(attacker)) {
                    api.damage(player, attacker, blocked);
                }
            });
        }
    }

    @Override
    void stop() {
        super.stop();
        if (shell != null) {
            shell.end();
        }
    }
}
