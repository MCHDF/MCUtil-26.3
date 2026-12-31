package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * What players who have the MCUtil mod are told of a boss fight: how the boss makes its entrance, and how the fight
 * stands. The mod draws a bar of its own from that, so {@link BossFight} does not show those players the vanilla one.
 * A fight that the mod draws all of says more ({@link BossFight#tell}).
 */
final class ModBoss {

    private static final Wire.Boss NONE = new Wire.Boss(null, null, null, 0, 0, 0, 0, List.of(), false, false, false,
            -1, -1, 0, List.of(), false);

    private static final Wire.Entrance GONE = new Wire.Entrance(null, false, List.of(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

    private static final Wire.BossAct OVER = new Wire.BossAct(null, null, 0, 0, List.of());

    private ModBoss() {
    }

    /** Tells the player's mod how the fight stands, or that they see none, unless it knows already. */
    static void show(Player player, @Nullable BossFight fight) {
        if (!ModLink.has(player)) {
            return;
        }
        // Before the bar, which waits for the end of the entrance. That time passes is no news.
        boolean fresh = BossFight.seesEntrances(player) && ModLink.state(player,
                fight == null ? GONE : fight.entrance(true), fight == null ? GONE : fight.entrance(false));
        Wire.Boss boss = fight == null ? NONE : fight.wire();
        ModLink.state(player, boss, boss.stunned() > 0 ? withoutTime(boss) : boss);
        if (fight != null) {
            fight.tell(player, fresh);
        } else if (ModLink.told(player, Wire.BossAct.class)) {
            ModLink.state(player, OVER);
        }
    }

    /** The mod counts the time of a 그로기 down by itself: it is no news that some of it has passed. */
    private static Wire.Boss withoutTime(Wire.Boss boss) {
        return new Wire.Boss(boss.id(), boss.name(), boss.state(), boss.hp(), boss.max(), boss.phase(), boss.phases(),
                boss.bounds(), boss.strong(), boss.awakened(), boss.enraged(), boss.shield(), boss.stagger(), 1,
                boss.traits(), boss.dark());
    }
}
