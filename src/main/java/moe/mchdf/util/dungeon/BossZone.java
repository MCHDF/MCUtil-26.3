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
    /** A "강한 기운" boss has this share of the next zone's health. */
    static final double STRONG_HEALTH = 0.85;
    /** An awakened boss gets one more phase from this fraction of health down. */
    static final double AWAKENED_BOUND = 0.2;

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
