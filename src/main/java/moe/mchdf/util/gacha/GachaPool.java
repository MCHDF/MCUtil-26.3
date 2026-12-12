package moe.mchdf.util.gacha;

import moe.mchdf.util.custom.CustomItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import static moe.mchdf.util.gacha.Prize.anyOf;
import static moe.mchdf.util.gacha.Prize.book;
import static moe.mchdf.util.gacha.Prize.custom;
import static moe.mchdf.util.gacha.Prize.potion;
import static moe.mchdf.util.gacha.Prize.vanilla;
import static moe.mchdf.util.gacha.Tier.COMMON;
import static moe.mchdf.util.gacha.Tier.EPIC;
import static moe.mchdf.util.gacha.Tier.LEGENDARY;
import static moe.mchdf.util.gacha.Tier.MYTHIC;
import static moe.mchdf.util.gacha.Tier.RARE;

/**
 * The two vault gachas and their prize tables, copied from the "금고 가챠 확률표" Notion page.
 * Each pool's weights add up to 100,000; a pool that doesn't fails at startup rather than skewing the odds.
 */
public enum GachaPool {

    NORMAL("normal", "일반", "일반 뽑기", "가챠 열쇠", Material.TRIAL_KEY, false, 50, 1000, List.of(
            new Prize(COMMON, 11000, vanilla(Material.TORCH, 64)),
            new Prize(COMMON, 10000, vanilla(Material.BONE_MEAL, 32)),
            new Prize(COMMON, 9000, vanilla(Material.COOKED_BEEF, 16)),
            new Prize(COMMON, 3000, vanilla(Material.COOKED_BEEF, 32)),
            new Prize(COMMON, 7000, vanilla(Material.BAKED_POTATO, 32)),
            new Prize(COMMON, 8000, vanilla(Material.ARROW, 32)),
            new Prize(COMMON, 2500, vanilla(Material.ARROW, 64)),
            new Prize(COMMON, 5960, vanilla(Material.EXPERIENCE_BOTTLE, 4)),
            new Prize(COMMON, 4500, vanilla(Material.BOOK, 8)),
            new Prize(COMMON, 3500, vanilla(Material.GUNPOWDER, 8)),
            new Prize(COMMON, 3000, anyOf(Prize.LOGS, 32)),
            new Prize(COMMON, 2500, vanilla(Material.GLASS, 32)),
            new Prize(RARE, 3800, vanilla(Material.EXPERIENCE_BOTTLE, 16)),
            new Prize(RARE, 3000, vanilla(Material.GOLDEN_APPLE, 1)),
            new Prize(RARE, 1200, vanilla(Material.GOLDEN_APPLE, 2)),
            new Prize(RARE, 3000, vanilla(Material.GOLDEN_CARROT, 16)),
            new Prize(RARE, 2500, vanilla(Material.NAME_TAG, 1)),
            new Prize(RARE, 1800, vanilla(Material.ENDER_PEARL, 8)),
            new Prize(RARE, 2000, vanilla(Material.SLIME_BALL, 8)),
            new Prize(RARE, 1200, potion(PotionType.LONG_FIRE_RESISTANCE, 1)),
            new Prize(RARE, 1200, potion(PotionType.LONG_NIGHT_VISION, 1)),
            new Prize(RARE, 2300, custom(CustomItem.REPAIR_KIT)),
            new Prize(EPIC, 1200, vanilla(Material.ENDER_PEARL, 16)),
            new Prize(EPIC, 900, book(Enchantment.EFFICIENCY, 5)),
            new Prize(EPIC, 900, book(Enchantment.UNBREAKING, 3)),
            new Prize(EPIC, 650, book(Enchantment.FORTUNE, 3)),
            new Prize(EPIC, 650, book(Enchantment.SILK_TOUCH, 1)),
            new Prize(EPIC, 700, book(Enchantment.PROTECTION, 4)),
            new Prize(EPIC, 500, book(Enchantment.SHARPNESS, 5)),
            new Prize(EPIC, 500, book(Enchantment.POWER, 5)),
            new Prize(EPIC, 600, custom(CustomItem.MAGNET_CHARM)),
            new Prize(EPIC, 400, custom(CustomItem.EXPERIENCE_JAR)),
            new Prize(LEGENDARY, 400, custom(CustomItem.SOUL_CHARM)),
            new Prize(LEGENDARY, 300, custom(CustomItem.MINER_HAMMER)),
            new Prize(LEGENDARY, 300, custom(CustomItem.LUMBER_AXE)),
            new Prize(MYTHIC, 30, book(Enchantment.MENDING, 1)),
            new Prize(MYTHIC, 10, vanilla(Material.ENCHANTED_GOLDEN_APPLE, 1)))),

    OMINOUS("ominous", "고급", "고급 뽑기", "불길한 가챠 열쇠", Material.OMINOUS_TRIAL_KEY, true, 30, 300, List.of(
            new Prize(COMMON, 7000, vanilla(Material.EXPERIENCE_BOTTLE, 16)),
            new Prize(COMMON, 2500, vanilla(Material.EXPERIENCE_BOTTLE, 32)),
            new Prize(COMMON, 5000, vanilla(Material.NAME_TAG, 1)),
            new Prize(COMMON, 3000, vanilla(Material.NAME_TAG, 2)),
            new Prize(COMMON, 6000, vanilla(Material.GOLDEN_CARROT, 16)),
            new Prize(COMMON, 4000, vanilla(Material.BOOK, 16)),
            new Prize(COMMON, 3500, vanilla(Material.GUNPOWDER, 16)),
            new Prize(COMMON, 3000, vanilla(Material.ENDER_PEARL, 8)),
            new Prize(COMMON, 5800, custom(CustomItem.REPAIR_KIT)),
            new Prize(RARE, 6000, vanilla(Material.GOLDEN_APPLE, 2)),
            new Prize(RARE, 2500, vanilla(Material.GOLDEN_APPLE, 4)),
            new Prize(RARE, 2500, vanilla(Material.GOLDEN_CARROT, 32)),
            new Prize(RARE, 7000, vanilla(Material.ENDER_PEARL, 16)),
            new Prize(RARE, 2500, vanilla(Material.ENDER_PEARL, 32)),
            new Prize(RARE, 3000, vanilla(Material.SLIME_BALL, 16)),
            new Prize(RARE, 3500, potion(PotionType.LONG_FIRE_RESISTANCE, 2)),
            new Prize(RARE, 3000, potion(PotionType.LONG_NIGHT_VISION, 2)),
            new Prize(RARE, 3000, custom(CustomItem.MAGNET_CHARM)),
            new Prize(RARE, 2000, custom(CustomItem.EXPERIENCE_JAR)),
            new Prize(EPIC, 3000, book(Enchantment.EFFICIENCY, 5)),
            new Prize(EPIC, 3000, book(Enchantment.UNBREAKING, 3)),
            new Prize(EPIC, 2000, book(Enchantment.FORTUNE, 3)),
            new Prize(EPIC, 2000, book(Enchantment.SILK_TOUCH, 1)),
            new Prize(EPIC, 3000, book(Enchantment.PROTECTION, 4)),
            new Prize(EPIC, 2500, book(Enchantment.SHARPNESS, 5)),
            new Prize(EPIC, 2500, book(Enchantment.POWER, 5)),
            new Prize(EPIC, 2000, book(Enchantment.INFINITY, 1)),
            new Prize(LEGENDARY, 2000, custom(CustomItem.SOUL_CHARM)),
            new Prize(LEGENDARY, 1500, custom(CustomItem.MINER_HAMMER)),
            new Prize(LEGENDARY, 1500, custom(CustomItem.LUMBER_AXE)),
            new Prize(MYTHIC, 150, book(Enchantment.MENDING, 1)),
            new Prize(MYTHIC, 50, vanilla(Material.ENCHANTED_GOLDEN_APPLE, 1))));

    public static final int TOTAL_WEIGHT = 100_000;
    private static final NamespacedKey KEY_TAG = new NamespacedKey("mcutil", "gacha_key");

    public final String id;
    /** The word used in commands: 일반 / 고급. */
    public final String word;
    public final String label;
    public final String keyName;
    /** How the vault is called in announcements: 일반 금고 / 불길한 금고. */
    public final String vaultName;
    private final Material keyMaterial;
    /** Whether the vault is shown as an ominous vault. */
    public final boolean ominous;
    /** The pull on which a legendary prize is certain, counting since the last legendary. */
    public final int pity;
    /** The pull on which a mythic prize is certain, counting since the last mythic, apart from {@link #pity}. */
    public final int mythicPity;
    public final List<Prize> prizes;
    public final NamespacedKey pityKey;
    public final NamespacedKey mythicPityKey;

    GachaPool(String id, String word, String label, String keyName, Material keyMaterial, boolean ominous, int pity,
              int mythicPity, List<Prize> prizes) {
        this.id = id;
        this.word = word;
        this.label = label;
        this.keyName = keyName;
        this.vaultName = ominous ? "불길한 금고" : "일반 금고";
        this.keyMaterial = keyMaterial;
        this.ominous = ominous;
        this.pity = pity;
        this.mythicPity = mythicPity;
        this.prizes = prizes;
        this.pityKey = new NamespacedKey("mcutil", "gacha_pity_" + id);
        this.mythicPityKey = new NamespacedKey("mcutil", "gacha_mythic_pity_" + id);
        int total = prizes.stream().mapToInt(Prize::weight).sum();
        if (total != TOTAL_WEIGHT) {
            throw new IllegalStateException(label + " weights add up to " + total + ", not " + TOTAL_WEIGHT);
        }
    }

    /**
     * The key that opens this pool's vaults. A vault accepts only an item exactly like this one,
     * so plain trial keys don't work and neither do keys of the other pool.
     */
    public ItemStack key(int amount) {
        ItemStack key = new ItemStack(keyMaterial, amount);
        key.editMeta(meta -> {
            meta.displayName(Component.text(keyName, ominous ? NamedTextColor.RED : NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text(label + " 금고를 여는 열쇠입니다.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("확률표: /gacha info " + word, NamedTextColor.DARK_GRAY)
                            .decoration(TextDecoration.ITALIC, false)));
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(KEY_TAG, PersistentDataType.STRING, id);
        });
        return key;
    }

    public int weight(Tier tier) {
        return prizes.stream().filter(p -> p.tier() == tier).mapToInt(Prize::weight).sum();
    }

    public List<Prize> prizes(Tier tier) {
        return prizes.stream().filter(p -> p.tier() == tier).toList();
    }

    /**
     * The prize for a pull that is the {@code count}-th since the last legendary and the {@code mythicCount}-th
     * since the last mythic. The mythic pity comes first; when both land on the same pull, the legendary one
     * carries over to the next pull (its count isn't reset). Otherwise the legendary pity, otherwise any prize
     * by weight.
     */
    Prize roll(int count, int mythicCount) {
        if (mythicCount >= mythicPity) {
            return pick(prizes(MYTHIC));
        }
        return count >= pity ? drawLegendary() : draw();
    }

    /** Any prize, in proportion to its weight: the tier odds and the prize odds within it in one step. */
    Prize draw() {
        return pick(prizes);
    }

    /** A legendary prize, in proportion to the legendary weights (the pity draw). */
    Prize drawLegendary() {
        return pick(prizes(LEGENDARY));
    }

    private static Prize pick(List<Prize> from) {
        int total = from.stream().mapToInt(Prize::weight).sum();
        int roll = ThreadLocalRandom.current().nextInt(total);
        for (Prize prize : from) {
            roll -= prize.weight();
            if (roll < 0) {
                return prize;
            }
        }
        return from.getLast();
    }

    public static @Nullable GachaPool byWord(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        for (GachaPool pool : values()) {
            if (pool.word.equals(lower) || pool.id.equals(lower)) {
                return pool;
            }
        }
        return null;
    }

    public static @Nullable GachaPool byId(@Nullable String id) {
        for (GachaPool pool : values()) {
            if (pool.id.equals(id)) {
                return pool;
            }
        }
        return null;
    }
}
