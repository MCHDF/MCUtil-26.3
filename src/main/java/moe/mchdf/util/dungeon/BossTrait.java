package moe.mchdf.util.dungeon;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Run traits ("회차 특성"): from the second run on every boss gets some of these at random, shown in front of
 * its name on the boss bar. The effects themselves are applied by {@link BossFight}.
 */
enum BossTrait {
    /** Takes 15% less damage and can't be knocked back. */
    TOUGH("단단함", 2),
    /** Moves 20% faster and waits 15% less between patterns (telegraphs stay as they are). */
    SWIFT("신속", 2),
    /** Two ordinary mobs of the depth join at every phase change. */
    ESCORT("호위", 2),
    /** Heals 1% of max health whenever it hurts a player. */
    VAMPIRIC("흡혈", 2),
    /** A shield of 10% of max health at the start of every phase. */
    SHIELD("보호막", 2),
    /** A melee hit on it returns half a heart, once a second. */
    THORNS("가시", 2),
    /** Floor strikes repeat on the same spot a second later. */
    ECHO("메아리", 3),
    /** Attack +30% below 30% health. */
    FURY("분노", 2);

    static final double TOUGH_TAKEN = 0.85;
    static final double SWIFT_SPEED = 0.2;
    static final double SWIFT_WAIT = 0.85;
    static final int ESCORT_COUNT = 2;
    static final double VAMPIRIC_HEAL = 0.01;
    static final double SHIELD_SHARE = 0.1;
    static final double THORNS_DAMAGE = 1;
    static final int THORNS_COOLDOWN = 20;
    static final int ECHO_DELAY = 20;
    static final double FURY_BELOW = 0.3;
    static final double FURY_ATTACK = 1.3;

    final String label;
    /** The first run (회차) the trait can appear in. */
    final int fromRun;

    BossTrait(String label, int fromRun) {
        this.label = label;
        this.fromRun = fromRun;
    }

    /** One trait in the second run, two in the third, three from the fourth; 흡혈 and 보호막 never together. */
    static Set<BossTrait> roll(Random random, int run) {
        Set<BossTrait> picked = EnumSet.noneOf(BossTrait.class);
        int count = Math.clamp(run - 1, 0, 3);
        if (count == 0) {
            return picked;
        }
        List<BossTrait> pool = new ArrayList<>();
        for (BossTrait trait : values()) {
            if (run >= trait.fromRun) {
                pool.add(trait);
            }
        }
        Collections.shuffle(pool, random);
        for (BossTrait trait : pool) {
            if (picked.size() >= count) {
                break;
            }
            if ((trait == VAMPIRIC && picked.contains(SHIELD)) || (trait == SHIELD && picked.contains(VAMPIRIC))) {
                continue;
            }
            picked.add(trait);
        }
        return picked;
    }
}
