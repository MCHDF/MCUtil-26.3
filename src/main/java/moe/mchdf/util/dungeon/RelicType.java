package moe.mchdf.util.dungeon;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.UseCooldown;
import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The relics: a skill with a cooldown, carried one at a time in the off hand and used with the swap-hands key.
 * A row is the id, the name, the vanilla look, the cooldown in seconds, the first depth it appears at, what its
 * lore says, what it says to a player with the MCUtil mod (null when that is the same) and how the mod uses it.
 *
 * <p>The first eight work for everyone: {@link RelicUse} is what they do for a player without the mod, the
 * {@link RelicSkill}s what they do for one with it. The last eight ({@link #modOnly}) need the mod. The row of one
 * that a later version of the mod brought names that version ({@link #since}) before the lore.
 */
enum RelicType {
    // A real goat horn would be blown on right click, so the look is borrowed through the item model.
    CHARGE_HORN("charge_horn", "돌진의 뿔", Material.STICK, "goat_horn", 12, 1,
            lines("바라보는 쪽으로 6블록 돌진해요.", "부딪힌 몹을 밀쳐 내고 무기 공격력 × 1 피해를 줘요."),
            lines("오래 누를수록 멀리 돌진해요. 6블록에서 10블록까지.", "부딪힌 몹을 날리고 무기 공격력 × 1 피해를 줘요."),
            "F를 누르고 있다가 떼기"),
    GUST_ROD("gust_rod", "돌풍 막대", Material.BREEZE_ROD, null, 15, 1,
            lines("반경 5블록 몹을 크게 밀쳐 내요."), lines("바람 벽이 반경 5블록 몹을 띄워 날려요."), "F를 한 번"),
    ECHO_SHARD("echo_shard", "메아리 조각", Material.ECHO_SHARD, null, 20, 1,
            lines("방 안 모든 몹이 10초 동안 발광해요.", "반경 8블록 몹에게 무기 공격력 × 0.8 음파 피해를 줘요."),
            lines("방 안 모든 몹이 10초 동안 보여요.", "반경 8블록 몹에게 무기 공격력 × 0.8 음파 피해를 줘요.",
                    "보이는 몹은 2초마다 함께 울려 × 0.1 피해를 받아요."), "F를 한 번"),
    THORN_SHELL("thorn_shell", "가시 껍데기", Material.NAUTILUS_SHELL, null, 25, 1,
            lines("3초 동안 받는 피해가 50% 줄고,", "막은 만큼 때린 몹에게 되돌려줘요."), null, "F를 한 번"),
    BLOOD_TEAR("blood_tear", "핏빛 눈물", Material.GHAST_TEAR, null, 30, 3,
            lines("5초 동안 주는 피해의 30%만큼 체력을 회복해요."), null, "F를 한 번"),
    GREED_IDOL("greed_idol", "탐욕의 우상", Material.GOLD_BLOCK, null, 0, 3,
            lines("들고 있는 동안 은화 획득 +20%.", "쓰면 은화 30 × 깊이 배율을 내고 체력을 전부 회복해요."),
            lines("지니고 있는 동안 은화 획득 +20%.", "쓰면 은화 30 × 깊이 배율을 바치고 체력을 전부 회복해요."), "F를 한 번"),
    STOPPED_CLOCK("stopped_clock", "멈춘 시계", Material.CLOCK, null, 40, 5,
            lines("반경 8블록 몹이 3초 동안 멈춰요.", "보스는 1초예요."),
            lines("반경 8블록 몹이 3초 동안 멈춰요. 보스는 1초예요.", "멈춘 몹을 때린 피해는 시간이 풀릴 때 한꺼번에 터져요."),
            "F를 한 번"),
    LIGHTNING_ROD("lightning_rod", "벼락 피뢰침", Material.LIGHTNING_ROD, null, 35, 5,
            lines("바라보는 곳에 번개가 3번 떨어져요.", "한 번에 반경 2블록, 무기 공격력 × 2 피해를 줘요."),
            lines("고른 자리에 번개가 3번 떨어져요.", "한 번에 반경 2블록, 무기 공격력 × 2 피해를 줘요."),
            "F를 누르고 있다가 떼기"),

    // ---- only with the mod -------------------------------------------------------------
    CHAIN_HOOK("chain_hook", "갈고리 사슬", Material.IRON_CHAIN, null, 14, 1,
            lines("몹에 걸면 눈앞으로 끌어오고 무기 공격력 × 0.8 피해를 줘요.", "벽에 걸면 그곳으로 날아가요."), "F를 누르고 있다가 떼기"),
    TUMBLING_WEIGHT("tumbling_weight", "뒤집는 추", Material.HEAVY_CORE, null, 22, 1, "1.0.0",
            lines("2초 동안 몹이 튕긴 쪽으로 떨어져요.", "천장에 부딪히고 다시 떨어지거나, 벽에 처박히거나, 바닥에 눌려요."),
            "F를 누른 채 마우스 튕기기"),
    BLOOD_BRUSH("blood_brush", "피의 붓", Material.BRUSH, null, 20, 3,
            lines("동그라미는 묶고, 한 줄은 베고,", "번개 모양은 핏빛 번개를 불러요.", "그리는 동안 둘레의 몹이 느려져요."),
            "F를 누른 채 그리기"),
    REWIND_GLASS("rewind_glass", "되감는 모래시계", Material.RECOVERY_COMPASS, null, 45, 5,
            lines("4초 전의 자리와 체력으로 되돌아가요."), "F를 한 번"),
    PUPPET_STRING("puppet_string", "꼭두각시 실", Material.STRING, null, 40, 5,
            lines("5초 동안 몹의 눈으로 보고 직접 움직여", "다른 몹을 때려요. 실이 다 끊기면 그 몹이 터져요."), "몹을 보고 F를 한 번"),
    BEATING_HEART("beating_heart", "뛰는 심장", Material.HEART_OF_THE_SEA, null, 0, 3,
            lines("박동에 맞춰 때리면 40% 더 아프고 심장이 한 칸 차요.", "다섯 칸이 차면 반경 7블록에 터뜨려요."),
            "박자에 맞춰 공격, 다 차면 F"),
    TORN_MAP("torn_map", "찢어진 지도", Material.PAPER, "map", 60, 3,
            lines("가 본 방을 고르면 그 방으로 건너가요.", "싸우는 동안에는 못 써요."), "F를 누르고 방 고르기"),
    BLACK_STAR("black_star", "검은 별", Material.FIREWORK_STAR, null, 35, 5,
            lines("던진 자리에 3초 동안 떠서 둘레 몹을 빨아들이고,", "마지막에 터뜨려 무기 공격력 × 3 피해를 줘요."),
            "F를 누르고 있다가 떼기");

    /** The value of {@link DungeonItems#TAG} on every relic. */
    static final String TAG = "relic";

    final String id;
    final String label;
    final Material material;
    /** A vanilla item model that replaces the material's own look, or null. */
    final @Nullable String model;
    /** Cooldown in seconds; 0 for the idol, which is limited to once a room, and the heart, which has to fill. */
    final int cooldown;
    final int minDepth;
    private final String[] lore;
    private final String[] modLore;
    /** How a player with the mod uses it. */
    final String key;
    /** Whether only a player with the mod can use it. */
    final boolean modOnly;
    /** The version of the mod that brought it, or null when every version has it. */
    final @Nullable String since;
    /** The relic's own cooldown group, so the vanilla overlay shows on it and on nothing else. */
    final Key group;

    /** A relic for everyone. */
    RelicType(String id, String label, Material material, @Nullable String model, int cooldown, int minDepth,
              String[] lore, String @Nullable [] modLore, String key) {
        this(id, label, material, model, cooldown, minDepth, null, lore, modLore == null ? lore : modLore, key, false);
    }

    /** A relic only for players with the mod. */
    RelicType(String id, String label, Material material, @Nullable String model, int cooldown, int minDepth,
              String[] lore, String key) {
        this(id, label, material, model, cooldown, minDepth, null, lore, lore, key, true);
    }

    /** A relic only for players with the mod in version {@code since} or a later one. */
    RelicType(String id, String label, Material material, @Nullable String model, int cooldown, int minDepth,
              String since, String[] lore, String key) {
        this(id, label, material, model, cooldown, minDepth, since, lore, lore, key, true);
    }

    RelicType(String id, String label, Material material, @Nullable String model, int cooldown, int minDepth,
              @Nullable String since, String[] lore, String[] modLore, String key, boolean modOnly) {
        this.id = id;
        this.label = label;
        this.material = material;
        this.model = model;
        this.cooldown = cooldown;
        this.minDepth = minDepth;
        this.lore = lore;
        this.modLore = modLore;
        this.key = key;
        this.modOnly = modOnly;
        this.since = since;
        this.group = Key.key("mcutil", "dungeon_relic_" + id);
    }

    private static String[] lines(String... lines) {
        return lines;
    }

    /** The relic this item is, or null for anything else. */
    static @Nullable RelicType of(@Nullable ItemStack item) {
        if (item == null || item.isEmpty()
                || !TAG.equals(item.getPersistentDataContainer().get(DungeonItems.TAG, PersistentDataType.STRING))) {
            return null;
        }
        String id = item.getPersistentDataContainer().get(DungeonKeys.ITEM_ID, PersistentDataType.STRING);
        for (RelicType type : values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return null;
    }

    /** Whether the player has the mod, but one from before this relic, which can neither show nor use it. */
    boolean isTooNewFor(Player player) {
        return since != null && ModLink.isOlder(player, since);
    }

    String cooldownText() {
        if (this == GREED_IDOL) {
            return "방마다 1번";
        }
        return cooldown > 0 ? "쿨다운 " + cooldown + "초" : "쿨다운 없음";
    }

    /** What it does, for a player with or without the mod. */
    List<String> lore(boolean mod) {
        return List.of(mod ? modLore : lore);
    }

    /** The relic in the equipment window. */
    Wire.GearPiece gear() {
        return new Wire.GearPiece("RELIC", id, label, "VIOLET", 0, 0, "유물 · " + cooldownText(),
                List.of(GearSheet.note("VIOLET", key, String.join(" ", modLore)), GearSheet.note("유물은 하나만 지닐 수 있어요")));
    }

    /** The item for the off hand, as a player with or without the mod reads it. */
    ItemStack item(boolean mod) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(Component.text(label, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            lines.add(Component.text("유물 · " + cooldownText(), NamedTextColor.DARK_GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            for (String line : lore(mod)) {
                lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            Component how = mod ? Component.text(key, NamedTextColor.YELLOW)
                    : modOnly ? Component.text("MCUtil 모드가 있어야 쓸 수 있어요.", NamedTextColor.RED)
                    : Component.text("F키(손 바꾸기)로 써요.", NamedTextColor.YELLOW);
            lines.add(how.decoration(TextDecoration.ITALIC, false));
            meta.lore(lines);
            meta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(DungeonItems.TAG, PersistentDataType.STRING, TAG);
            meta.getPersistentDataContainer().set(DungeonKeys.ITEM_ID, PersistentDataType.STRING, id);
        });
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        item.setData(DataComponentTypes.USE_COOLDOWN,
                UseCooldown.useCooldown(Math.max(1, cooldown)).cooldownGroup(group).build());
        if (model != null) {
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("minecraft", model));
        }
        return item;
    }
}
