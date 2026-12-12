package moe.mchdf.util.gacha;

import moe.mchdf.util.custom.CustomItem;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * One prize of a gacha pool. {@code weight} is out of 100,000 per pool (1 = 0.001%),
 * so a pool's weights add up to 100,000 and a weight reads directly as a chance.
 */
public record Prize(Tier tier, int weight, Supplier<ItemStack> item) {

    /** The overworld logs the log prize picks from, each as likely as the others. */
    public static final List<Material> LOGS = List.of(Material.OAK_LOG, Material.SPRUCE_LOG, Material.BIRCH_LOG,
            Material.JUNGLE_LOG, Material.ACACIA_LOG, Material.DARK_OAK_LOG, Material.MANGROVE_LOG, Material.CHERRY_LOG,
            Material.PALE_OAK_LOG, Material.POPLAR_LOG);

    public ItemStack create() {
        return item.get();
    }

    public double percent() {
        return weight / 1000.0;
    }

    // ---- item builders used by the pool tables ---------------------------------------

    static Supplier<ItemStack> vanilla(Material material, int amount) {
        return () -> new ItemStack(material, amount);
    }

    /** One of {@code materials}, picked at random each time the prize comes up. */
    static Supplier<ItemStack> anyOf(List<Material> materials, int amount) {
        return () -> new ItemStack(materials.get(ThreadLocalRandom.current().nextInt(materials.size())), amount);
    }

    static Supplier<ItemStack> book(Enchantment enchantment, int level) {
        return () -> {
            ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
            book.editMeta(EnchantmentStorageMeta.class, meta -> meta.addStoredEnchant(enchantment, level, true));
            return book;
        };
    }

    static Supplier<ItemStack> potion(PotionType type, int amount) {
        return () -> {
            ItemStack potion = new ItemStack(Material.POTION, amount);
            potion.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(type));
            return potion;
        };
    }

    static Supplier<ItemStack> custom(CustomItem item) {
        return () -> item.create(1);
    }
}
