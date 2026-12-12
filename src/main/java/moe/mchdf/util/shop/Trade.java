package moe.mchdf.util.shop;

import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * One trade of a shop: the player gives {@code first} (and {@code second}, if any) and gets {@code result}.
 * {@code weeklyLimit} is how many times one player may make this trade per week; 0 means no limit.
 * The id stays the same when trades are reordered, so weekly counts follow the trade.
 */
public record Trade(UUID id, ItemStack result, ItemStack first, @Nullable ItemStack second, int weeklyLimit) {

    public Trade {
        result = result.clone();
        first = first.clone();
        second = second == null || second.isEmpty() ? null : second.clone();
        weeklyLimit = Math.max(0, weeklyLimit);
    }

    public boolean limited() {
        return weeklyLimit > 0;
    }
}
