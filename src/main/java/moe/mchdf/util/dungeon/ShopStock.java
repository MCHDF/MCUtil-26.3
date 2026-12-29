package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

/**
 * What the shops of one floor sell to one player. Rolled once per (entry, depth, player), so reopening the
 * window shows the same goods, and nobody's purchase empties another player's shelf.
 */
final class ShopStock {

    static final int WEAPONS = 3;
    static final int HEAL_STOCK = 3;
    static final int CONSUMABLE_STOCK = 2;

    /** Shelf entries: 0 to 2 are the weapons, then these. */
    static final int HEAL = 3;
    static final int CONSUMABLE = 4;
    static final int POWER = 5;
    static final int ARMOR = 6;

    /** The entry's {@link DungeonRun#seed} and depth this stock was rolled for. */
    final long runSeed;
    final int depth;
    /** Seeds the first roll and, with {@link #rerolls}, every reroll. */
    final long seed;

    /** Slot 0 is of the family the player held when the stock was rolled. */
    final WeaponSpec[] weapons = new WeaponSpec[WEAPONS];
    final boolean[] weaponSold = new boolean[WEAPONS];
    int heal = HEAL_STOCK;
    /** Id of the random consumable, or null when there is none to sell. */
    @Nullable String consumable;
    int consumableLeft;
    Services.@Nullable PowerOffer power;
    boolean powerSold;
    /** The armour tier on sale: one above what the player wore when the stock was rolled, or null. */
    ShopArmor.@Nullable Tier armor;
    /** A shop sells one armour tier; this is set once it is bought. */
    boolean armorSold;
    /** The shelf entry that is 30% off in this shop, or -1. */
    int discount = -1;
    int rerolls;

    ShopStock(long runSeed, int depth, long seed) {
        this.runSeed = runSeed;
        this.depth = depth;
        this.seed = seed;
    }
}
