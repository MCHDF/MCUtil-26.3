package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.Wire;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The consumable list as the other modules see it: names, items, random rolls and what a player carries. */
final class ConsumableItems implements Services.Consumables {

    /** Roll weights by rarity (흔함, 드묾, 희귀): commoner ones are likelier. */
    private static final int[] RARITY_WEIGHT = {6, 3, 1};

    private final List<String> ids;

    ConsumableItems() {
        List<String> all = new ArrayList<>();
        for (ConsumableType type : ConsumableType.values()) {
            all.add(type.id);
        }
        ids = List.copyOf(all);
    }

    @Override
    public List<String> ids() {
        return ids;
    }

    @Override
    public String name(String id) {
        ConsumableType type = ConsumableType.byId(id);
        return type == null ? id : type.label;
    }

    @Override
    public Rarity rarity(String id) {
        ConsumableType type = ConsumableType.byId(id);
        return type == null ? Rarity.COMMON : type.rarity;
    }

    @Override
    public ItemStack item(String id, int amount) {
        ConsumableType type = ConsumableType.byId(id);
        return (type == null ? ConsumableType.HEAL : type).item(amount);
    }

    @Override
    public String random(Random random, int depth, Rarity min, Rarity max) {
        return roll(random, depth, min, max, null).id;
    }

    /**
     * A random consumable open at the depth within the rarity range, never {@code except}. When nothing of
     * the range is open yet (희귀 before D3), the range is widened downwards; the plain heal potion is the
     * last resort.
     */
    ConsumableType roll(Random random, int depth, Rarity min, Rarity max, ConsumableType except) {
        for (int low = min.ordinal(); low >= 0; low--) {
            List<ConsumableType> pool = new ArrayList<>();
            int total = 0;
            for (ConsumableType type : ConsumableType.values()) {
                int rarity = type.rarity.ordinal();
                if (type != except && type.minDepth <= Math.max(depth, 1) && rarity >= low && rarity <= max.ordinal()) {
                    pool.add(type);
                    total += RARITY_WEIGHT[rarity];
                }
            }
            if (pool.isEmpty()) {
                continue;
            }
            int pick = random.nextInt(total);
            for (ConsumableType type : pool) {
                pick -= RARITY_WEIGHT[type.rarity.ordinal()];
                if (pick < 0) {
                    return type;
                }
            }
        }
        return ConsumableType.HEAL;
    }

    @Override
    public int count(Player player, String id) {
        int count = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            ConsumableType type = ConsumableType.of(item);
            if (type != null && type.id.equals(id)) {
                count += item.getAmount();
            }
        }
        return count;
    }

    @Override
    public boolean take(Player player, String id) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getStorageContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            ConsumableType type = ConsumableType.of(item);
            if (type != null && type.id.equals(id)) {
                if (item.getAmount() <= 1) {
                    inventory.setItem(slot, null);
                } else {
                    item.setAmount(item.getAmount() - 1);
                    inventory.setItem(slot, item);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public Wire.Supply supply(Player player, String id) {
        ConsumableType type = ConsumableType.byId(id);
        return new Wire.Supply(type.id, type.rarity.ordinal(), ConsumableType.rarityLabel(type.rarity), String.join(" ", type.lore).replace("우클릭: ", "직접 쓰면 "),
                count(player, id), most(player, type), null, null, null);
    }

    /** How many of the type the player could carry with what else is in the slots now. */
    private static int most(Player player, ConsumableType type) {
        int most = 0;
        for (int slot = DungeonItems.FIRST_CONSUMABLE; slot <= DungeonItems.lastConsumable(player); slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item == null || item.isEmpty() || ConsumableType.of(item) == type) {
                most += type.stack;
            }
        }
        // One that does not stack is one per player.
        return type.stack == 1 ? Math.min(1, most) : most;
    }
}
