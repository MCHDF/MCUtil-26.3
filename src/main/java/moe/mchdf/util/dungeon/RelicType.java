package moe.mchdf.util.dungeon;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.UseCooldown;
import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The eight relics: a skill with a cooldown, carried one at a time in the off hand and used with the
 * swap-hands key. A row is the id, the name, the vanilla look, the cooldown in seconds and the first depth
 * it appears at; what it does is in {@link RelicUse}.
 */
enum RelicType {
    // A real goat horn would be blown on right click, so the look is borrowed through the item model.
    CHARGE_HORN("charge_horn", "돌진의 뿔", Material.STICK, "goat_horn", 12, 1,
            "바라보는 쪽으로 6블록 돌진해요.", "부딪힌 몹을 밀쳐 내고 무기 공격력 × 1 피해를 줘요."),
    GUST_ROD("gust_rod", "돌풍 막대", Material.BREEZE_ROD, null, 15, 1, "반경 5블록 몹을 크게 밀쳐 내요."),
    ECHO_SHARD("echo_shard", "메아리 조각", Material.ECHO_SHARD, null, 20, 1,
            "방 안 모든 몹이 10초 동안 발광해요.", "반경 8블록 몹에게 무기 공격력 × 0.8 음파 피해를 줘요."),
    THORN_SHELL("thorn_shell", "가시 껍데기", Material.NAUTILUS_SHELL, null, 25, 1,
            "3초 동안 받는 피해가 50% 줄고,", "막은 만큼 때린 몹에게 되돌려줘요."),
    BLOOD_TEAR("blood_tear", "핏빛 눈물", Material.GHAST_TEAR, null, 30, 3,
            "5초 동안 주는 피해의 30%만큼 체력을 회복해요."),
    GREED_IDOL("greed_idol", "탐욕의 우상", Material.GOLD_BLOCK, null, 0, 3,
            "들고 있는 동안 은화 획득 +20%.", "쓰면 은화 30 × 깊이 배율을 내고 체력을 전부 회복해요."),
    STOPPED_CLOCK("stopped_clock", "멈춘 시계", Material.CLOCK, null, 40, 5,
            "반경 8블록 몹이 3초 동안 멈춰요.", "보스는 1초예요."),
    LIGHTNING_ROD("lightning_rod", "벼락 피뢰침", Material.LIGHTNING_ROD, null, 35, 5,
            "바라보는 곳에 번개가 3번 떨어져요.", "한 번에 반경 2블록, 무기 공격력 × 2 피해를 줘요.");

    /** The value of {@link DungeonItems#TAG} on every relic. */
    static final String TAG = "relic";

    final String id;
    final String label;
    final Material material;
    /** A vanilla item model that replaces the material's own look, or null. */
    final @Nullable String model;
    /** Cooldown in seconds; 0 for the idol, which is limited to once a room instead. */
    final int cooldown;
    final int minDepth;
    final String[] lore;
    /** The relic's own cooldown group, so the vanilla overlay shows on it and on nothing else. */
    final Key group;

    RelicType(String id, String label, Material material, @Nullable String model, int cooldown, int minDepth,
              String... lore) {
        this.id = id;
        this.label = label;
        this.material = material;
        this.model = model;
        this.cooldown = cooldown;
        this.minDepth = minDepth;
        this.lore = lore;
        this.group = Key.key("mcutil", "dungeon_relic_" + id);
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

    String cooldownText() {
        return cooldown > 0 ? "쿨다운 " + cooldown + "초" : "방마다 1번";
    }

    /** The relic in the equipment window. */
    Wire.GearPiece gear() {
        String text = String.join(" ", lore);
        // The idol also does something while it is only held.
        Wire.GearNote effect = cooldown > 0 ? GearSheet.note("VIOLET", "F를 누르면", text) : GearSheet.note(text);
        return new Wire.GearPiece("RELIC", id, label, "VIOLET", 0, 0, "유물 · " + cooldownText(),
                List.of(effect, GearSheet.note("유물은 하나만 지닐 수 있어요")));
    }

    /** The item for the off hand. */
    ItemStack item() {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(Component.text(label, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            lines.add(Component.text("유물 · " + cooldownText(), NamedTextColor.DARK_GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            for (String line : lore) {
                lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            lines.add(Component.text("F키(손 바꾸기)로 써요.", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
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
