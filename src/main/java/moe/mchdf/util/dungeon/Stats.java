package moe.mchdf.util.dungeon;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * Everything that changes one player's numbers inside a dungeon entry, kept as (source, stat) → value so any
 * module can add, change and take back its own share without knowing about the others. A source is a short
 * id owned by one module, prefixed with its name: {@code "power:sharp_blade"}, {@code "card:glass_blade"},
 * {@code "boon"}, {@code "curse:weak_flesh"}.
 *
 * After changing a stat that is applied through attributes (max health, speed, attack speed), call
 * {@link DungeonApi#refreshStats}.
 */
final class Stats {

    enum Stat {
        /** Added damage as a fraction of weapon damage (0.08 = +8%). The sum is capped at +120%. */
        DAMAGE(false),
        /** A damage factor of its own (1.5 = ×1.5), multiplied after the capped sum. */
        DAMAGE_MULT(true),
        /** Damage taken, reduced by this fraction (0.07 = -7%). The sum is capped at 40%. */
        TAKEN_REDUCTION(false),
        /** A factor on damage taken (1.35 = +35%), multiplied outside the reduction cap. */
        TAKEN_MULT(true),
        /** Movement speed as a fraction of the base (0.07 = +7%, negative slows). The sum is capped at +30%. */
        SPEED(false),
        /** Attack speed as a fraction of the base; also shortens the resonance cannon's charge. */
        ATTACK_SPEED(false),
        /** Attack speed that only speeds melee swings, added to {@link #ATTACK_SPEED} for the swing. */
        MELEE_ATTACK_SPEED(false),
        /** Blocks added to the reach of melee attacks (vanilla 3). The sum is capped at {@link #REACH_CAP}. */
        REACH(false),
        /** Flat max health (2 = one heart), on top of {@link #BASE_MAX_HEALTH}. The player's max health never goes below 10. */
        MAX_HEALTH(false),
        /** Silver gained from every source, as an added fraction (0.4 = +40%, negative loses). */
        SILVER(false),
        /** A factor on silver dropped by mobs only. */
        MOB_SILVER(true),
        /** A factor on healing received through {@link DungeonApi#heal} (0.5 = half). */
        HEAL(true),
        /** A factor on what healing potions restore, on top of {@link #HEAL}. The potions' owner applies it. */
        POTION_HEAL(true),
        /** Added chance, in fractions of 1, that a mob drops a consumable (0.05 = +5 percentage points). */
        DROP_BONUS(false),
        /** A factor on the chance that a mob drops a consumable. */
        DROP_MULT(true),
        /** Extra waves in combat rooms while any player in the room carries it. */
        EXTRA_WAVES(false),
        /** The most a resonance cannon shot gains from holding past a full charge (0.25 = +25%). */
        OVERCHARGE(false),
        /** Blocks added to the resonance cannon's range; see {@link WeaponResonance#range(double)} for the cap. */
        RESONANCE_RANGE(false),
        /** Chance that a thrown dagger takes another one along (0.25 = 25%). */
        MULTI_SHOT(false),
        /** Added damage of daggers called back, for each one that sticks in the mob (0.03 = +3%). */
        DEEP_STAB(false),
        /** Raises the cap on {@link #DAMAGE} (0.3 = +30 percentage points over {@link #DAMAGE_CAP}). */
        DAMAGE_CAP_BONUS(false);

        /** Multiplicative stats combine by product and default to 1; the others by sum, defaulting to 0. */
        final boolean factor;

        Stat(boolean factor) {
            this.factor = factor;
        }
    }

    static final double DAMAGE_CAP = 1.2;
    static final double REDUCTION_CAP = 0.4;
    static final double SPEED_CAP = 0.3;
    static final double REACH_CAP = 2;
    /** Every player's max health in the dungeon before any {@link Stat#MAX_HEALTH}, whatever it is outside (vanilla 20). */
    static final double BASE_MAX_HEALTH = 30;
    static final double MIN_MAX_HEALTH = 10;

    private final Map<String, Map<Stat, Double>> sources = new HashMap<>();

    /** Sets what {@code source} contributes to {@code stat}; 0 (or 1 for a factor) takes it back. */
    void set(String source, Stat stat, double value) {
        if (value == (stat.factor ? 1 : 0)) {
            Map<Stat, Double> stats = sources.get(source);
            if (stats != null) {
                stats.remove(stat);
                if (stats.isEmpty()) {
                    sources.remove(source);
                }
            }
            return;
        }
        sources.computeIfAbsent(source, key -> new EnumMap<>(Stat.class)).put(stat, value);
    }

    /** Takes back everything {@code source} contributes. */
    void clear(String source) {
        sources.remove(source);
    }

    /** Takes back every source whose id starts with {@code prefix} (a module's whole share). */
    void clearPrefix(String prefix) {
        sources.keySet().removeIf(source -> source.startsWith(prefix));
    }

    void clearAll() {
        sources.clear();
    }

    boolean has(String source) {
        return sources.containsKey(source);
    }

    /** The sum over all sources for an additive stat, or the product for a factor. No caps applied. */
    double raw(Stat stat) {
        double total = stat.factor ? 1 : 0;
        for (Map<Stat, Double> stats : sources.values()) {
            Double value = stats.get(stat);
            if (value != null) {
                total = stat.factor ? total * value : total + value;
            }
        }
        return total;
    }

    /** What every source contributes to the stat, by the source's id. */
    Map<String, Double> shares(Stat stat) {
        Map<String, Double> shares = new HashMap<>();
        sources.forEach((source, stats) -> {
            Double value = stats.get(stat);
            if (value != null) {
                shares.put(source, value);
            }
        });
        return shares;
    }

    /** The cap on the {@link Stat#DAMAGE} sum: {@link #DAMAGE_CAP}, raised by {@link Stat#DAMAGE_CAP_BONUS}. */
    double damageCap() {
        return DAMAGE_CAP + Math.max(0, raw(Stat.DAMAGE_CAP_BONUS));
    }

    /** Outgoing damage factor: (1 + capped sum) × the separate factors. */
    double damageFactor() {
        return (1 + Math.min(damageCap(), raw(Stat.DAMAGE))) * raw(Stat.DAMAGE_MULT);
    }

    /** Incoming damage factor: (1 - capped reduction) × the separate factors. */
    double takenFactor() {
        return (1 - Math.clamp(raw(Stat.TAKEN_REDUCTION), 0, REDUCTION_CAP)) * raw(Stat.TAKEN_MULT);
    }

    /** Blocks added to melee reach, capped at {@link #REACH_CAP}. */
    double reach() {
        return Math.clamp(raw(Stat.REACH), 0, REACH_CAP);
    }

    /** Movement speed change as a fraction of the base, capped at +30%. */
    double speed() {
        return Math.min(SPEED_CAP, raw(Stat.SPEED));
    }
}
