package moe.mchdf.util.dungeon;

/**
 * 회차 가호: from the second run (회차) on, every member grows with the run, as the mobs and bosses do (they
 * gain 50% health and 25% attack a run). Each run past the first adds a damage factor outside the power-up
 * cap, a damage-taken factor, some max health and room above the power-ups' damage cap. The first run is
 * untouched. The core writes it into {@link Stats} under {@link #SOURCE} when a run starts.
 */
final class CoreRunBlessing {

    static final String SOURCE = "core:run_blessing";
    /** Per run past the first. */
    static final double DAMAGE = 0.30;
    static final double TAKEN = 0.15;
    static final double MAX_HEALTH = 2;
    static final double DAMAGE_CAP = 0.30;

    private CoreRunBlessing() {
    }

    /** Steps of the blessing in this run: 0 in the first. */
    static int level(int run) {
        return Math.max(0, run - 1);
    }

    static double damageFactor(int run) {
        return 1 + DAMAGE * level(run);
    }

    static double takenFactor(int run) {
        return 1 / (1 + TAKEN * level(run));
    }

    static double maxHealth(int run) {
        return MAX_HEALTH * level(run);
    }

    static double damageCapBonus(int run) {
        return DAMAGE_CAP * level(run);
    }

    /** Writes the run's blessing into the player's stats (and takes it back in the first run). */
    static void apply(Stats stats, int run) {
        stats.set(SOURCE, Stats.Stat.DAMAGE_MULT, damageFactor(run));
        stats.set(SOURCE, Stats.Stat.TAKEN_MULT, takenFactor(run));
        stats.set(SOURCE, Stats.Stat.MAX_HEALTH, maxHealth(run));
        stats.set(SOURCE, Stats.Stat.DAMAGE_CAP_BONUS, damageCapBonus(run));
    }

    /** "회차 가호 2단계: 피해 +60%, 받는 피해 -23%, 최대 체력 +4, 파워업 공격력 상한 +60%p". */
    static String describe(int run) {
        int level = level(run);
        return "회차 가호 " + level + "단계: 피해 +" + PowerType.percent(DAMAGE * level)
                + ", 받는 피해 -" + PowerType.percent(1 - takenFactor(run))
                + ", 최대 체력 +" + PowerType.number(maxHealth(run))
                + ", 파워업 공격력 상한 +" + Math.round(damageCapBonus(run) * 100) + "%p";
    }
}
