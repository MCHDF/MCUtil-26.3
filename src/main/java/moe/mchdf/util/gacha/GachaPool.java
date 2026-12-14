package moe.mchdf.util.gacha;

import moe.mchdf.util.custom.CustomItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.random.RandomGenerator;

import static moe.mchdf.util.custom.CustomItem.*;

/**
 * The two vault gachas, copied from the "금고 가챠 확률표" Notion page (plan B).
 *
 * A pull first picks a grade, then a prize within the grade. Grade odds are weights out of 100,000 per pool
 * (1 = 0.001%) and must add up to exactly that; the prizes' shares within a grade are out of 100, the same for
 * both pools, and must add up to 100. Either sum being off fails at startup rather than skewing the odds.
 *
 * Pity: the pull that is the {@link #pity}-th since the last legendary is a legendary, and the
 * {@link #mythicPity}-th since the last mythic is a mythic (mythic first when both land on one pull; the
 * legendary then carries over). The normal pool also has a soft pity: from pull {@link #softPityStart} + 1 on,
 * the legendary odds grow by {@link #softPityStep} each pull, and the common, rare and epic odds shrink in
 * proportion. The mythic odds never change.
 */
public enum GachaPool {

    NORMAL("normal", "일반", "일반 뽑기", "일반 가챠 열쇠", Material.TRIAL_KEY, false,
            120, 2000, 100, 5_000, weights(69_590, 22_000, 7_000, 1_330, 80)),
    /** The id stays "ominous" so vaults registered and pity counted before the rename keep working. */
    UPPER("ominous", "상위", "상위 뽑기", "상위 가챠 열쇠", Material.OMINOUS_TRIAL_KEY, true,
            30, 400, 0, 0, weights(0, 53_500, 38_100, 8_000, 400));

    /** Written into every pull record, so a dispute can be checked against the table that was live. */
    public static final String TABLE_VERSION = "B-2026-12-14";
    public static final int TOTAL_WEIGHT = 100_000;

    /** Every prize; a grade's prizes are shared by both pools. */
    public static final List<Prize> PRIZES = List.of(
            new Prize(LUNCHBOX, 4, 24), new Prize(RICE_BALL, 3, 20), new Prize(SMALL_XP_CRYSTAL, 3, 20),
            new Prize(GLOW_CANDY, 3, 18), new Prize(DETECT_DUST, 4, 18),

            new Prize(RETURN_FEATHER, 3, 20), new Prize(XP_CRYSTAL, 1, 16), new Prize(MINER_POTION, 1, 14),
            new Prize(CAPTURE_ORB, 1, 14), new Prize(FOOTSTEP_SCROLL, 1, 14), new Prize(EXPLORER_POTION, 1, 12),
            new Prize(DEEP_SEA_POTION, 1, 10),

            new Prize(REPAIR_KIT, 1, 26), new Prize(EARTH_BLESSING, 1, 20), new Prize(MAGNET_CHARM, 1, 18),
            new Prize(EXPERIENCE_JAR, 1, 18), new Prize(HARVEST_SICKLE, 1, 18),

            new Prize(SOUL_CHARM, 1, 15), new Prize(CRAFTSMAN_GRACE, 1, 13), new Prize(GREAT_XP_CRYSTAL, 1, 13),
            new Prize(MINING_BOMB, 1, 12), new Prize(DUNGEON_BLESSING, 1, 12), new Prize(FLATTEN_SCROLL, 1, 10),
            new Prize(MINER_HAMMER, 1, 9), new Prize(LUMBER_AXE, 1, 8), new Prize(BACKPACK, 1, 8),

            new Prize(MENDING_CHARM, 1, 35), new Prize(IMMORTAL_CHARM, 1, 35), new Prize(GUARDIAN_SPIRIT, 1, 30));

    private static final NamespacedKey KEY_TAG = new NamespacedKey("mcutil", "gacha_key");

    static {
        for (Tier tier : Tier.values()) {
            int total = prizes(tier).stream().mapToInt(Prize::share).sum();
            if (total != 100) {
                throw new IllegalStateException(tier.label + " shares add up to " + total + ", not 100");
            }
        }
    }

    public final String id;
    /** The word used in commands: 일반 / 상위. */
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
    /** The last pull at the base legendary odds; 0 when the pool has no soft pity. */
    public final int softPityStart;
    /** Legendary weight added per pull past {@link #softPityStart} (5,000 = 5 percentage points). */
    public final int softPityStep;
    private final Map<Tier, Integer> weights;
    public final NamespacedKey pityKey;
    public final NamespacedKey mythicPityKey;

    GachaPool(String id, String word, String label, String keyName, Material keyMaterial, boolean ominous, int pity,
              int mythicPity, int softPityStart, int softPityStep, Map<Tier, Integer> weights) {
        this.id = id;
        this.word = word;
        this.label = label;
        this.keyName = keyName;
        this.vaultName = ominous ? "불길한 금고" : "일반 금고";
        this.keyMaterial = keyMaterial;
        this.ominous = ominous;
        this.pity = pity;
        this.mythicPity = mythicPity;
        this.softPityStart = softPityStart;
        this.softPityStep = softPityStep;
        this.weights = weights;
        this.pityKey = new NamespacedKey("mcutil", "gacha_pity_" + id);
        this.mythicPityKey = new NamespacedKey("mcutil", "gacha_mythic_pity_" + id);
        int total = weights.values().stream().mapToInt(Integer::intValue).sum();
        if (total != TOTAL_WEIGHT) {
            throw new IllegalStateException(label + " weights add up to " + total + ", not " + TOTAL_WEIGHT);
        }
    }

    private static Map<Tier, Integer> weights(int common, int rare, int epic, int legendary, int mythic) {
        Map<Tier, Integer> map = new EnumMap<>(Tier.class);
        map.put(Tier.COMMON, common);
        map.put(Tier.RARE, rare);
        map.put(Tier.EPIC, epic);
        map.put(Tier.LEGENDARY, legendary);
        map.put(Tier.MYTHIC, mythic);
        return map;
    }

    /**
     * The key that opens this pool's vaults. A vault accepts only an item exactly like this one,
     * so plain trial keys don't work and neither do keys of the other pool. Keys are not bound to anyone.
     */
    public ItemStack key(int amount) {
        ItemStack key = new ItemStack(keyMaterial, amount);
        key.editMeta(meta -> {
            meta.displayName(Component.text(keyName, ominous ? NamedTextColor.RED : NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text(vaultName + "를 여는 열쇠입니다.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("확률표: /가챠 info " + word, NamedTextColor.DARK_GRAY)
                            .decoration(TextDecoration.ITALIC, false)));
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(KEY_TAG, PersistentDataType.STRING, id);
        });
        return key;
    }

    /** The grade's base weight out of {@link #TOTAL_WEIGHT} (before any soft pity). */
    public int weight(Tier tier) {
        return weights.get(tier);
    }

    public static List<Prize> prizes(Tier tier) {
        return PRIZES.stream().filter(p -> p.tier() == tier).toList();
    }

    /** The chance, in percent, of this prize on one pull at the base odds. */
    public double percent(Prize prize) {
        return weight(prize.tier()) / 1000.0 * prize.share() / 100.0;
    }

    /** Whether the {@code count}-th pull since the last legendary has raised legendary odds. */
    public boolean rising(int count) {
        return softPityStep > 0 && count > softPityStart && count < pity;
    }

    /**
     * The legendary weight of the {@code count}-th pull since the last legendary: the base weight up to
     * {@link #softPityStart}, then {@link #softPityStep} more each pull, never more than what the mythic
     * weight leaves; everything at the pity pull.
     */
    public int legendaryWeight(int count) {
        if (count >= pity) {
            return TOTAL_WEIGHT;
        }
        int weight = weight(Tier.LEGENDARY);
        if (softPityStep > 0 && count > softPityStart) {
            weight += softPityStep * (count - softPityStart);
        }
        return Math.min(weight, TOTAL_WEIGHT - weight(Tier.MYTHIC));
    }

    /**
     * The prize for a pull that is the {@code count}-th since the last legendary and the {@code mythicCount}-th
     * since the last mythic.
     */
    Prize roll(int count, int mythicCount, RandomGenerator random) {
        return pick(prizes(rollTier(count, mythicCount, random)), random);
    }

    private Tier rollTier(int count, int mythicCount, RandomGenerator random) {
        if (mythicCount >= mythicPity) {
            return Tier.MYTHIC;
        }
        if (count >= pity) {
            return Tier.LEGENDARY;
        }
        int roll = random.nextInt(TOTAL_WEIGHT);
        int mythic = weight(Tier.MYTHIC);
        if (roll < mythic) {
            return Tier.MYTHIC;
        }
        if (roll < mythic + legendaryWeight(count)) {
            return Tier.LEGENDARY;
        }
        // What is left is shared by the lower grades in proportion to their base weights.
        int common = weight(Tier.COMMON);
        int rare = weight(Tier.RARE);
        int lower = random.nextInt(common + rare + weight(Tier.EPIC));
        return lower < common ? Tier.COMMON : lower < common + rare ? Tier.RARE : Tier.EPIC;
    }

    private static Prize pick(List<Prize> from, RandomGenerator random) {
        int roll = random.nextInt(100);
        for (Prize prize : from) {
            roll -= prize.share();
            if (roll < 0) {
                return prize;
            }
        }
        return from.getLast();
    }

    /** By command word (일반 / 상위, and the old word 고급) or id. */
    public static @Nullable GachaPool byWord(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        if (lower.equals("고급") || lower.equals("upper")) {
            return UPPER;
        }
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

    public static boolean isKey(@Nullable ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(KEY_TAG);
    }
}
