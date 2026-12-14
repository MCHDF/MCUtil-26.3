package moe.mchdf.util.gacha;

import moe.mchdf.util.custom.CustomItem;
import org.bukkit.inventory.ItemStack;

/**
 * One prize of the gacha. {@code share} is the prize's part of its grade, out of 100: when that grade comes up,
 * the prize is picked in proportion to it. The shares are the same in both pools; only the grades' odds differ.
 */
public record Prize(CustomItem item, int amount, int share) {

    public Tier tier() {
        return item.tier;
    }

    /** An unbound copy of the prize, for display. */
    public ItemStack create() {
        return item.create(amount);
    }
}
