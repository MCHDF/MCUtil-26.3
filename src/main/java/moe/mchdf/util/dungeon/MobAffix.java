package moe.mchdf.util.dungeon;

import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * The abilities an elite mob carries, shown as a yellow prefix on its name. An affix opens in its zone and
 * stays a candidate in every deeper one; all open affixes are equally likely.
 */
enum MobAffix {
    /** +35% movement speed, a cloud at its feet. */
    SWIFT("신속", Depth.Zone.SHALLOW),
    /** A melee attacker takes 25% of the damage dealt back, at most 4 a hit. */
    THORNS("가시", Depth.Zone.SHALLOW),
    /** 8 absorption every 12 seconds; no knockback while any of it is left. */
    SHIELD("방패", Depth.Zone.MIDDLE),
    /** Heals by 60% of the damage it deals. */
    VAMPIRIC("흡혈", Depth.Zone.MIDDLE),
    /** Its hits give Slowness II for 2 seconds. */
    FROST("냉기", Depth.Zone.DEEP),
    /** Its hits burn for 3 seconds; it cannot burn itself. */
    FLAME("화염", Depth.Zone.DEEP),
    /** Dies into two small copies with 30% of its health, no affixes and no reward. */
    SPLIT("분열", Depth.Zone.DEEP),
    /** When hit, jumps to a random spot within 6 blocks, once in 4 seconds. */
    TELEPORT("순간이동", Depth.Zone.ABYSS),
    /** Blows up 1.5 seconds after dying. */
    BLAST("폭발", Depth.Zone.ABYSS);

    static final double SWIFT_SPEED = 1.35;
    static final double THORNS_SHARE = 0.25;
    static final double THORNS_CAP = 4;
    static final double SHIELD_AMOUNT = 8;
    static final int SHIELD_PERIOD = 240;
    static final double VAMPIRIC_SHARE = 0.6;
    static final int FROST_TICKS = 40;
    static final int FLAME_TICKS = 60;
    static final int SPLIT_COPIES = 2;
    static final double SPLIT_SCALE = 0.6;
    static final double SPLIT_HEALTH = 0.3;
    static final double TELEPORT_RANGE = 6;
    static final int TELEPORT_COOLDOWN = 80;
    static final int BLAST_DELAY = 30;
    static final double BLAST_DAMAGE = 6;
    static final double BLAST_RADIUS = 3;

    final String label;
    final Depth.Zone zone;

    MobAffix(String label, Depth.Zone zone) {
        this.label = label;
        this.zone = zone;
    }

    /** Two affixes that never go together. */
    private boolean clashes(MobAffix other) {
        return this == SPLIT && other == BLAST || this == BLAST && other == SPLIT;
    }

    /** How many affixes an elite of this run (회차) carries: 1, then 1-2 (30% two), then 2. */
    static int count(Random random, int run) {
        if (run <= 1) {
            return 1;
        }
        return run == 2 ? (random.nextDouble() < 0.3 ? 2 : 1) : 2;
    }

    /**
     * Rolls up to {@code count} different affixes open at this depth.
     *
     * @param teleports the mob already teleports on its own (or is an enderman), so {@link #TELEPORT} is out
     */
    static Set<MobAffix> roll(Random random, int depth, int count, boolean teleports) {
        Depth.Zone zone = Depth.zone(depth);
        List<MobAffix> open = new ArrayList<>();
        for (MobAffix affix : values()) {
            if (affix.zone.ordinal() <= zone.ordinal() && !(teleports && affix == TELEPORT)) {
                open.add(affix);
            }
        }
        Set<MobAffix> picked = EnumSet.noneOf(MobAffix.class);
        while (picked.size() < count && !open.isEmpty()) {
            MobAffix affix = open.remove(random.nextInt(open.size()));
            if (picked.stream().noneMatch(affix::clashes)) {
                picked.add(affix);
            }
        }
        return picked;
    }

    static boolean teleports(EntityType type) {
        return type == EntityType.ENDERMAN;
    }
}
