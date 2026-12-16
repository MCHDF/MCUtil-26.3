package moe.mchdf.util.custom;

import moe.mchdf.util.gacha.Tier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.components.FoodComponent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Plugin-made items: the gacha prizes, the dungeon seals and the shards. Each is a vanilla item with a name,
 * a description and a {@code mcutil:custom_item} tag; the tag is what the plugin checks. No resource pack is used.
 *
 * The first description line says how the item is used. The lore is rebuilt from the item's own state by
 * {@link #refreshLore}, so code that changes that state (durability, stored experience, owner) calls it afterwards.
 */
public enum CustomItem {

    // ---- common: small consumables ----------------------------------------------------
    LUNCHBOX("lunchbox", "모험가의 도시락", Material.BREAD, Tier.COMMON, false, 64, meta -> food(meta, 12, 12f),
            "먹으면 배고픔 6칸과 포만감이 한 번에 차요."),
    RICE_BALL("rice_ball", "광부의 주먹밥", Material.BAKED_POTATO, Tier.COMMON, false, 64, meta -> food(meta, 0, 0f),
            "먹으면 3분 동안 성급함 I이 걸려요."),
    SMALL_XP_CRYSTAL("small_xp_crystal", "작은 경험의 결정", Material.AMETHYST_SHARD, Tier.COMMON, false, 64, null,
            "우클릭하면 경험치 30을 얻어요."),
    GLOW_CANDY("glow_candy", "야광 사탕", Material.GLOW_BERRIES, Tier.COMMON, false, 64, meta -> food(meta, 0, 0f),
            "먹으면 3분 동안 야간 투시가 걸려요."),
    DETECT_DUST("detect_dust", "탐지 가루", Material.GLOWSTONE_DUST, Tier.COMMON, false, 64, null,
            "우클릭으로 뿌리면 반경 16블록 안의 몹이 10초 동안 빛나요.",
            "플레이어는 빛나지 않아요."),

    // ---- rare: handy consumables ------------------------------------------------------
    RETURN_FEATHER("return_feather", "귀환의 깃털", Material.FEATHER, Tier.RARE, false, 64, null,
            "/home으로 이동할 때 1개씩 써요.",
            "깃털이 없으면 /home을 쓸 수 없어요."),
    XP_CRYSTAL("xp_crystal", "경험의 결정", Material.AMETHYST_SHARD, Tier.RARE, false, 64, CustomItem::glint,
            "우클릭하면 경험치 150을 얻어요."),
    MINER_POTION("miner_potion", "광부의 물약", Material.POTION, Tier.RARE, false, 16,
            meta -> potion(meta, 0x8B5A2B, effect(PotionEffectType.HASTE, 1), effect(PotionEffectType.NIGHT_VISION, 0)),
            "마시면 8분 동안 성급함 II와 야간 투시가 걸려요."),
    CAPTURE_ORB("capture_orb", "포획 구슬", Material.SNOWBALL, Tier.RARE, false, 16, null,
            "동물에게 우클릭하면 담고, 땅에 우클릭하면 풀어요.",
            "내 펫이나 주인 없는 가축 1마리만 담을 수 있어요.",
            "주민, 보스, 적대 몹, 남의 펫은 담을 수 없어요."),
    FOOTSTEP_SCROLL("footstep_scroll", "마지막 발자국 두루마리", Material.MAP, Tier.RARE, false, 16, null,
            "우클릭하면 마지막으로 죽은 자리로 이동해요.",
            "죽은 뒤 10분 안에만 쓸 수 있어요."),
    EXPLORER_POTION("explorer_potion", "탐험가의 물약", Material.POTION, Tier.RARE, false, 16,
            meta -> potion(meta, 0x9ACD32, effect(PotionEffectType.SPEED, 0), effect(PotionEffectType.JUMP_BOOST, 0),
                    effect(PotionEffectType.SLOW_FALLING, 0)),
            "마시면 8분 동안 신속 I, 점프 강화 I, 느린 낙하가 걸려요."),
    DEEP_SEA_POTION("deep_sea_potion", "심해의 물약", Material.POTION, Tier.RARE, false, 16,
            meta -> potion(meta, 0x1ABC9C, effect(PotionEffectType.WATER_BREATHING, 0),
                    effect(PotionEffectType.DOLPHINS_GRACE, 0), effect(PotionEffectType.NIGHT_VISION, 0)),
            "마시면 8분 동안 수중 호흡, 돌고래의 은총, 야간 투시가 걸려요."),

    // ---- epic: convenience ------------------------------------------------------------
    REPAIR_KIT("repair_kit", "수리 키트", Material.IRON_INGOT, Tier.EPIC, false, 64, null,
            "왼손에 들고, 고칠 장비를 오른손에 든 채 우클릭하세요.",
            "광부의 망치·벌목 도끼: 내구도 20% 회복(확률 아님), 고장 해제",
            "겉날개·삼지창: 내구도 50% 회복. 다른 장비에는 쓸 수 없어요."),
    EARTH_BLESSING("earth_blessing", "대지의 축복", Material.BONE_MEAL, Tier.EPIC, false, 64, null,
            "우클릭하면 반경 8블록 안의 작물과 묘목이 즉시 다 자라요."),
    MAGNET_CHARM("magnet_charm", "자석 부적", Material.IRON_NUGGET, Tier.EPIC, true, 1, null,
            "인벤토리에 넣어두기만 하면 돼요. 손에 들고 Shift+우클릭으로 켜고 꺼요.",
            "반경 6블록 안에 떨어진 아이템과 경험치 구슬을 끌어와요.",
            "다른 사람의 사망 드롭은 끌어오지 않아요."),
    EXPERIENCE_JAR("experience_jar", "경험치 보관 병", Material.EXPERIENCE_BOTTLE, Tier.EPIC, true, 1, null,
            "우클릭으로 내 경험치를 담고, Shift+우클릭으로 꺼내요.",
            "최대 1,395포인트(0→30레벨분)까지 담아요."),
    HARVEST_SICKLE("harvest_sickle", "수확의 낫", Material.IRON_HOE, Tier.EPIC, true, 1, CustomItem::unbreakable,
            "작물에 쓰면 3×3 범위에서 다 자란 작물만 거두고 다시 심어요."),

    // ---- legendary --------------------------------------------------------------------
    SOUL_CHARM("soul_charm", "영혼 보존 부적", Material.HEART_OF_THE_SEA, Tier.LEGENDARY, false, 64, null,
            "인벤토리에 지닌 채로 죽으면 자동으로 발동해요.",
            "죽어도 아이템과 경험치를 지키고, 부적 1개가 사라져요."),
    CRAFTSMAN_GRACE("craftsman_grace", "장인의 은총", Material.ANVIL, Tier.LEGENDARY, false, 64, null,
            "우클릭하면 인벤토리와 착용 중인 모든 장비의 내구도를 가득 채워요.",
            "광부의 망치·벌목 도끼: 내구도 75% 회복(확률 아님), 고장 해제"),
    GREAT_XP_CRYSTAL("great_xp_crystal", "경험의 대결정", Material.ECHO_SHARD, Tier.LEGENDARY, false, 64, null,
            "우클릭하면 경험치 1,395포인트(0→30레벨분)를 한 번에 얻어요."),
    MINING_BOMB("mining_bomb", "채굴 폭탄", Material.FIRE_CHARGE, Tier.LEGENDARY, false, 16, null,
            "우클릭으로 던지면 5×5×5 범위의 돌, 흙, 심층암만 캐서 떨어뜨려요.",
            "광석은 그대로 남겨요."),
    DUNGEON_BLESSING("dungeon_blessing", "던전 축복", Material.TRIAL_KEY, Tier.LEGENDARY, false, 64, null,
            "우클릭으로 쓰고 던전에 들어가면 판 내부 강화 1개를 고르고 시작해요.",
            "던전을 나가면 사라지고, 한 번에 1개만 쓸 수 있어요."),
    FLATTEN_SCROLL("flatten_scroll", "평탄화 두루마리", Material.BOOK, Tier.LEGENDARY, false, 16, null,
            "우클릭하면 범위를 보여 주고, 5초 안에 웅크린 채 다시 우클릭하면 실행돼요.",
            "반경 10블록(21×21) 땅을 발밑 높이로 깎고 메워요.",
            "깎인 블록은 아이템으로 나와요."),
    MINER_HAMMER("miner_hammer", "광부의 망치", Material.IRON_PICKAXE, Tier.LEGENDARY, true, 1, CustomItem::tool,
            "3×3을 한 번에 캐요. 웅크리면 1칸만 캐요.",
            "한 번 캘 때마다 블록 수와 상관없이 내구도가 1 줄어요.",
            "다 닳으면 고장 상태가 되고, 1칸만 캐는 곡괭이처럼 써요.",
            "인챈트할 수 없어요.",
            "네더라이트 강화: 대장장이 작업대에 강화 형판과 주괴를 넣고 가운데 칸을 이 도구로 클릭"),
    LUMBER_AXE("lumber_axe", "벌목 도끼", Material.IRON_AXE, Tier.LEGENDARY, true, 1, CustomItem::tool,
            "이어진 같은 원목을 최대 64개까지 한 번에 베요. 웅크리면 1개만 베요.",
            "한 번 벨 때마다 원목 수와 상관없이 내구도가 1 줄어요.",
            "다 닳으면 고장 상태가 되고, 1개만 베는 도끼처럼 써요.",
            "인챈트할 수 없어요.",
            "네더라이트 강화: 대장장이 작업대에 강화 형판과 주괴를 넣고 가운데 칸을 이 도구로 클릭"),
    BACKPACK("backpack", "배낭", Material.LEATHER, Tier.LEGENDARY, true, 1, null,
            "우클릭하면 4줄(36칸) 보관함이 열려요.",
            "배낭과 셜커 상자는 넣을 수 없어요."),

    // ---- mythic -----------------------------------------------------------------------
    MENDING_CHARM("mending_charm", "수선의 부적", Material.GOLD_NUGGET, Tier.MYTHIC, true, 1, null,
            "인벤토리에 넣어두기만 하면 돼요.",
            "주운 경험치로 장착한 장비를 고쳐요.",
            "광부의 망치·벌목 도끼는 경험치 1당 내구도 1만 고치고, 고장은 풀지 못해요."),
    IMMORTAL_CHARM("immortal_charm", "불멸의 영혼 부적", Material.NETHER_STAR, Tier.MYTHIC, true, 1, null,
            "인벤토리에 지닌 채로 죽으면 자동으로 발동하고, 사라지지 않아요.",
            "죽어도 아이템과 경험치를 지켜요. 하루 3번, 매일 06:00에 횟수가 돌아와요.",
            "/부적으로 남은 횟수를 볼 수 있어요."),
    GUARDIAN_SPIRIT("guardian_spirit", "수호 정령", Material.END_CRYSTAL, Tier.MYTHIC, true, 1, null,
            "우클릭으로 불러내거나 돌려보내요.",
            "빛나는 수정이 주위를 돌며 나를 노리는 적대 몹에게 2초마다 레이저를 쏴요.",
            "60초 동안 자리를 비우면 쉬고, 던전에서는 사라져요."),

    // ---- not prizes: dungeon rewards and shards ---------------------------------------
    SEAL_NORMAL("seal_normal", "일반 인장", Material.PRIZE_POTTERY_SHERD, null, false, 64, null,
            "상점에서 재료와 함께 일반 가챠 열쇠로 바꿔요.",
            "던전 회차를 클리어하면 받아요."),
    SEAL_UPPER("seal_upper", "상위 인장", Material.HEART_POTTERY_SHERD, null, false, 64, null,
            "상점에서 재료와 함께 상위 가챠 열쇠로 바꿔요.",
            "던전 회차를 클리어하면 받아요(1회차 1개, 2회차부터 3개)."),
    SHARD("shard", "조각", Material.PRISMARINE_SHARD, null, false, 64, null,
            "가챠 아이템을 /조각에서 분해하면 받아요.",
            "240개를 모으면 /조각에서 신화 하나를 골라 받아요.");

    public static final NamespacedKey KEY = new NamespacedKey("mcutil", "custom_item");
    /** A full bar of the hammer's and the axe's own durability, kept apart from the vanilla one. */
    public static final int TOOL_DURABILITY = 1000;
    /** What the experience jar holds and the great crystal gives: levels 0 to 30. */
    public static final int LEVEL_30_POINTS = 1395;
    /** Shards for a mythic item of the player's choice. */
    public static final int SHARDS_FOR_MYTHIC = 240;
    private static final int POTION_TICKS = 8 * 60 * 20;

    public final String id;
    public final String label;
    public final Material material;
    /** The gacha grade, or null for the seals and the shard. */
    public final @Nullable Tier tier;
    /** Kept and used again and again (a charm, a tool), as opposed to used up. */
    public final boolean persistent;
    public final int maxStack;
    private final @Nullable Consumer<ItemMeta> setup;
    private final String[] description;

    CustomItem(String id, String label, Material material, @Nullable Tier tier, boolean persistent, int maxStack,
               @Nullable Consumer<ItemMeta> setup, String... description) {
        this.id = id;
        this.label = label;
        this.material = material;
        this.tier = tier;
        this.persistent = persistent;
        this.maxStack = maxStack;
        this.setup = setup;
        this.description = description;
    }

    /** An item nobody owns yet (for admins and shop listings). Prizes and rewards use {@link #createFor}. */
    public ItemStack create(int amount) {
        ItemStack item = new ItemStack(material, amount);
        item.editMeta(meta -> {
            meta.displayName(Component.text(label, nameColor()).decoration(TextDecoration.ITALIC, false));
            meta.setMaxStackSize(maxStack);
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, id);
            if (setup != null) {
                setup.accept(meta);
            }
        });
        refreshLore(item);
        return item;
    }

    /** The item bound to {@code owner}: only they can pick it up, carry it and use it. */
    public ItemStack createFor(Player owner, int amount) {
        ItemStack item = create(amount);
        Bound.bind(item, owner.getUniqueId(), owner.getName());
        return item;
    }

    private TextColor nameColor() {
        return tier == null ? NamedTextColor.YELLOW : tier.color;
    }

    /** Shards for taking one of this item apart in /조각, or 0 when it can't be taken apart. */
    public int shards() {
        return tier == null || this == RETURN_FEATHER ? 0 : tier.shards;
    }

    /** How many of a persistent item one player keeps; any further one pulled turns into shards. */
    public int keepLimit() {
        return this == BACKPACK ? 2 : 1;
    }

    /**
     * Rebuilds the lore from the item's state: usage line, state lines (durability, stored experience, whether
     * a magnet charm is on, what a capture orb holds, the backpack's number), the rest of the description, the grade and the owner.
     */
    public static void refreshLore(ItemStack item) {
        CustomItem custom = of(item);
        if (custom == null) {
            return;
        }
        item.editMeta(meta -> {
            PersistentDataContainer data = meta.getPersistentDataContainer();
            List<Component> lines = new ArrayList<>();
            lines.add(line(custom.description[0], NamedTextColor.WHITE));
            Integer durability = data.get(Keys.TOOL_DURABILITY, PersistentDataType.INTEGER);
            if (durability != null) {
                lines.add(durability <= 0
                        ? line("고장 · 내구도 0/" + TOOL_DURABILITY, NamedTextColor.RED)
                        : line("내구도 " + durability + "/" + TOOL_DURABILITY, NamedTextColor.GREEN));
            }
            if (custom == EXPERIENCE_JAR) {
                lines.add(line("담긴 경험치: " + data.getOrDefault(Keys.STORED_XP, PersistentDataType.INTEGER, 0)
                        + "/" + LEVEL_30_POINTS, NamedTextColor.GREEN));
            }
            if (custom == MAGNET_CHARM) {
                lines.add(data.has(Keys.MAGNET_OFF)
                        ? line("꺼짐", NamedTextColor.RED) : line("켜짐", NamedTextColor.GREEN));
            }
            String captured = data.get(Keys.CAPTURED_NAME, PersistentDataType.STRING);
            if (captured != null) {
                lines.add(line("담긴 동물: " + captured, NamedTextColor.GREEN));
            }
            Integer backpack = data.get(Keys.BACKPACK_SLOT, PersistentDataType.INTEGER);
            if (backpack != null) {
                lines.add(line(backpack + "번 배낭", NamedTextColor.GREEN));
            }
            for (int i = 1; i < custom.description.length; i++) {
                lines.add(line(custom.description[i], NamedTextColor.GRAY));
            }
            lines.add(custom.tier == null
                    ? line("던전·가챠 전용 아이템", NamedTextColor.DARK_PURPLE)
                    : line("가챠 전용 아이템 · " + custom.tier.label + (custom.persistent ? " · 계속 사용" : " · 1회용"),
                    NamedTextColor.DARK_PURPLE));
            String owner = data.get(Keys.OWNER_NAME, PersistentDataType.STRING);
            if (owner != null) {
                lines.add(line((custom == BACKPACK ? "각인: " : "귀속: ") + owner, NamedTextColor.DARK_GRAY));
            }
            meta.lore(lines);
        });
    }

    private static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    public static @Nullable CustomItem of(@Nullable ItemStack item) {
        if (item == null || item.isEmpty()) {
            return null;
        }
        String id = item.getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        return id == null ? null : byId(id);
    }

    public static @Nullable CustomItem byId(String id) {
        String lower = id.toLowerCase(Locale.ROOT);
        for (CustomItem item : values()) {
            if (item.id.equals(lower)) {
                return item;
            }
        }
        return null;
    }

    public boolean is(@Nullable ItemStack item) {
        return of(item) == this;
    }

    // ---- item setup -------------------------------------------------------------------

    private static void glint(ItemMeta meta) {
        meta.setEnchantmentGlintOverride(true);
    }

    private static void unbreakable(ItemMeta meta) {
        meta.setUnbreakable(true);
    }

    /** The hammer and the axe hide the vanilla durability bar and count their own. */
    private static void tool(ItemMeta meta) {
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(Keys.TOOL_DURABILITY, PersistentDataType.INTEGER, TOOL_DURABILITY);
    }

    /** Always edible; the listener adds the potion effects of the foods that have any. */
    private static void food(ItemMeta meta, int nutrition, float saturation) {
        FoodComponent food = meta.getFood();
        food.setNutrition(nutrition);
        food.setSaturation(saturation);
        food.setCanAlwaysEat(true);
        meta.setFood(food);
    }

    private static PotionEffect effect(PotionEffectType type, int amplifier) {
        return new PotionEffect(type, POTION_TICKS, amplifier);
    }

    private static void potion(ItemMeta meta, int rgb, PotionEffect... effects) {
        PotionMeta potion = (PotionMeta) meta;
        potion.setColor(Color.fromRGB(rgb));
        for (PotionEffect effect : effects) {
            potion.addCustomEffect(effect, true);
        }
    }
}
