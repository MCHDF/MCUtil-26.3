package moe.mchdf.util.dungeon;

import moe.mchdf.util.dungeon.PowerType.Rarity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Rolls power-up offers: a rarity per slot by the depth zone, at most one trade slot, the pity rule for 신비,
 * and inside a rarity an even draw among what the player can still take (the current weapon's own power-ups
 * count double).
 */
final class PowerRoller {

    /** 보통 / 귀함 / 신비 chances per zone, in the order of {@link Depth.Zone}. */
    private static final double[][] RARITY = {
            {0.75, 0.22, 0.03},
            {0.60, 0.33, 0.07},
            {0.45, 0.42, 0.13},
            {0.30, 0.50, 0.20},
    };
    /** Chance per offer that one slot becomes a 거래 power-up, per zone. */
    private static final double[] TRADE_SLOT = {0, 0.10, 0.15, 0.20};
    /** After this many offers in a row without a 신비, one slot of the next offer is a 신비. */
    static final int PITY_OFFERS = 6;
    /** With a minimum rarity of 귀함, the chance that a slot is a 신비 instead. */
    static final double MIN_RARE_MYSTIC_CHANCE = 0.30;
    /** How much likelier a power-up of the current weapon's family is than the others of its rarity. */
    static final int OWN_WEAPON_WEIGHT = 2;

    private PowerRoller() {
    }

    static double chance(Depth.Zone zone, Rarity rarity) {
        return rarity == Rarity.TRADE ? TRADE_SLOT[zone.ordinal()] : RARITY[zone.ordinal()][rarity.ordinal()];
    }

    /**
     * Rolls the options of one offer and moves the player's pity counter.
     *
     * @param family the current weapon's family
     * @param party  whether two or more players are on their feet (party-only power-ups may appear)
     * @return the options, fewer than asked when the player has nearly everything
     */
    static List<PowerType> rollOptions(Random random, PowerState state, String family, boolean party, Depth.Zone zone,
                                       int options, int minRarity, boolean highSlot, boolean allowTrade) {
        int slots = Math.max(1, options);
        Rarity[] rarities = new Rarity[slots];
        for (int i = 0; i < slots; i++) {
            rarities[i] = rollRarity(random, zone, minRarity);
        }
        // Forced slots are taken from a shuffled order so the pity slot, the higher slot and the trade slot
        // do not overwrite each other while there is room.
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < slots; i++) {
            order.add(i);
        }
        Collections.shuffle(order, random);
        int next = 0;
        if (state.pity >= PITY_OFFERS) {
            rarities[order.get(next++ % slots)] = Rarity.MYSTIC;
        }
        if (highSlot) {
            int slot = order.get(next++ % slots);
            rarities[slot] = rarities[slot] == Rarity.COMMON ? Rarity.RARE : Rarity.MYSTIC;
        }
        if (allowTrade && random.nextDouble() < TRADE_SLOT[zone.ordinal()]) {
            rarities[order.get(next % slots)] = Rarity.TRADE;
        }

        List<PowerType> result = new ArrayList<>();
        Set<PowerType> used = new HashSet<>();
        for (Rarity rarity : rarities) {
            PowerType type = pick(random, state, family, party, rarity, used);
            if (type == null && rarity == Rarity.TRADE) {
                type = pick(random, state, family, party, rollRarity(random, zone, minRarity), used);
            }
            if (type != null) {
                used.add(type);
                result.add(type);
            }
        }
        boolean mystic = false;
        for (PowerType type : result) {
            mystic |= type.rarity == Rarity.MYSTIC;
        }
        state.pity = mystic ? 0 : state.pity + 1;
        return result;
    }

    /** One power-up by the zone's rarity table, for the shop: no trades, no pity. */
    static @Nullable PowerType rollOne(Random random, PowerState state, String family, boolean party, Depth.Zone zone) {
        return pick(random, state, family, party, rollRarity(random, zone, 0), Set.of());
    }

    private static Rarity rollRarity(Random random, Depth.Zone zone, int minRarity) {
        if (minRarity >= 2) {
            return Rarity.MYSTIC;
        }
        if (minRarity == 1) {
            return random.nextDouble() < MIN_RARE_MYSTIC_CHANCE ? Rarity.MYSTIC : Rarity.RARE;
        }
        double[] table = RARITY[zone.ordinal()];
        double roll = random.nextDouble();
        if (roll < table[2]) {
            return Rarity.MYSTIC;
        }
        return roll < table[2] + table[1] ? Rarity.RARE : Rarity.COMMON;
    }

    /**
     * Draws one power-up of the rarity. When nothing of that rarity is left, falls back one rarity at a time
     * (신비 → 귀함 → 보통), then upwards so a slot is only empty when the player has everything. A trade
     * slot does not fall back: the caller rolls it again as an ordinary slot.
     */
    private static @Nullable PowerType pick(Random random, PowerState state, String family, boolean party, Rarity rarity,
                                            Set<PowerType> used) {
        if (rarity == Rarity.TRADE) {
            return draw(random, state, family, party, Rarity.TRADE, used);
        }
        for (int step = rarity.ordinal(); step >= 0; step--) {
            PowerType type = draw(random, state, family, party, Rarity.values()[step], used);
            if (type != null) {
                return type;
            }
        }
        for (int step = rarity.ordinal() + 1; step <= Rarity.MYSTIC.ordinal(); step++) {
            PowerType type = draw(random, state, family, party, Rarity.values()[step], used);
            if (type != null) {
                return type;
            }
        }
        return null;
    }

    private static @Nullable PowerType draw(Random random, PowerState state, String family, boolean party, Rarity rarity,
                                            Set<PowerType> used) {
        List<PowerType> pool = new ArrayList<>();
        for (PowerType type : PowerType.values()) {
            if (type.rarity != rarity || used.contains(type) || state.count(type) >= type.max) {
                continue;
            }
            if (type.family != null && !type.family.equals(family)) {
                continue;
            }
            if (type.meleeOnly() && (family.equals("bow") || family.equals("resonance"))) {
                continue;
            }
            if (type.rangedOnly() && !(family.equals("bow") || family.equals("trident") || family.equals("resonance"))) {
                continue;
            }
            if (type.partyOnly() && !party) {
                continue;
            }
            for (int i = type.family != null ? OWN_WEAPON_WEIGHT : 1; i > 0; i--) {
                pool.add(type);
            }
        }
        return pool.isEmpty() ? null : pool.get(random.nextInt(pool.size()));
    }
}
