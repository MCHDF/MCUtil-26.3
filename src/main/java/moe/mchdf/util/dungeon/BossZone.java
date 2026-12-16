package moe.mchdf.util.dungeon;

import net.kyori.adventure.bossbar.BossBar;

/**
 * The boss numbers of each depth zone ("D 구간 한눈에 보기"): the base health and attack every boss of the
 * zone is measured against, where the phases change, how long an attack is announced, the bar colour and
 * when the boss enrages. All of them are starting points to tune.
 */
final class BossZone {

    /** Indexed by {@link Depth.Zone#ordinal()}. */
    private static final double[] HEALTH = {180, 300, 450, 650};
    /** Half a heart is 1. */
    private static final double[] ATTACK = {5, 7, 9, 12};
    /** Health fractions at which the next phase starts; a zone has one more phase than entries. */
    private static final double[][] BOUNDS = {{0.5}, {0.66, 0.33}, {0.66, 0.33}, {0.75, 0.5, 0.25}};
    /** Telegraph time in ticks: 1.5 s, 1.2 s, 1.0 s, 0.8 s. Never below 0.8 s. */
    private static final int[] TELEGRAPH = {30, 24, 20, 16};
    private static final BossBar.Color[] COLOR = {BossBar.Color.GREEN, BossBar.Color.BLUE, BossBar.Color.PURPLE,
            BossBar.Color.RED};
    /** Ticks of fighting after which the boss enrages: 5 minutes, 6 in the deep zone and the abyss. */
    private static final int[] ENRAGE = {6000, 6000, 7200, 7200};

    /** Health gained per floor inside a zone, and attack. */
    static final double HEALTH_PER_FLOOR = 1.08;
    static final double ATTACK_PER_FLOOR = 1.05;
    /**
     * Health gained per depth on top of the zone tables, as a share of the first floor's. It counts across
     * zones and runs, so bosses keep up with the party's weapons and power-ups.
     */
    static final double HEALTH_PER_DEPTH = 0.15;
    /** 그로기: the share of max health the first one takes on D1, and from {@link #STAGGER_FULL_DEPTH} on. */
    static final double STAGGER_FIRST = 0.30;
    static final double STAGGER_LAST = 0.45;
    static final int STAGGER_FULL_DEPTH = 9;
    /** A "강한 기운" boss has this share of the next zone's health. */
    static final double STRONG_HEALTH = 0.85;
    /** An awakened boss gets one more phase from this fraction of health down. */
    static final double AWAKENED_BOUND = 0.2;
    /** Entering the awakened phase heals the boss by a random share of max health in this range. */
    static final double AWAKENED_HEAL_MIN = 0.50;
    static final double AWAKENED_HEAL_MAX = 0.75;

    private BossZone() {
    }

    static double health(Depth.Zone zone) {
        return HEALTH[zone.ordinal()];
    }

    static double attack(Depth.Zone zone) {
        return ATTACK[zone.ordinal()];
    }

    static double[] bounds(Depth.Zone zone) {
        return BOUNDS[zone.ordinal()].clone();
    }

    static int telegraph(Depth.Zone zone) {
        return TELEGRAPH[zone.ordinal()];
    }

    static BossBar.Color color(Depth.Zone zone) {
        return COLOR[zone.ordinal()];
    }

    static int enrage(Depth.Zone zone) {
        return ENRAGE[zone.ordinal()];
    }

    static double depthHealth(int depth) {
        return 1 + HEALTH_PER_DEPTH * (Math.max(depth, 1) - 1);
    }

    /** The share of max health that has to be dealt for the first 그로기: 30% on D1, rising evenly to 45% on D9. */
    static double staggerShare(int depth) {
        double way = Math.clamp((depth - 1) / (double) (STAGGER_FULL_DEPTH - 1), 0, 1);
        return STAGGER_FIRST + (STAGGER_LAST - STAGGER_FIRST) * way;
    }

    static double runHealth(int run) {
        return 1 + 0.5 * (run - 1);
    }

    static double partyHealth(int players) {
        return 1 + 0.7 * (players - 1);
    }

    /**
     * A big party splits the boss's attention four ways, so a member past the third makes every pattern hit
     * harder. Parties of up to three keep the attack they were tuned with.
     */
    static double partyAttack(int players) {
        return 1 + 0.10 * Math.max(0, players - 3);
    }

    static double runAttack(int run) {
        return 1 + 0.25 * (run - 1);
    }
}
