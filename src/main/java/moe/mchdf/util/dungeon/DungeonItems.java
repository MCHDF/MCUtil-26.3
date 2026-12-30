package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The items of the dungeon's own inventory. Hotbar: slot 1 the weapon, 2-6 consumables (2-5 for a player with
 * the MCUtil mod), 7 the power-up indicator, 8 the reward bag, 9 give up; the off hand holds a relic. Every item
 * carries a {@code mcutil:dungeon_item} tag saying what kind it is ("weapon", "consumable", "relic", "arrow",
 * ...); anything but a consumable is fixed in its slot. The weapon, the consumables, the relic and the indicator
 * are made by their modules; the bag and the give-up item are made here.
 */
final class DungeonItems {

    static final NamespacedKey TAG = new NamespacedKey("mcutil", "dungeon_item");

    static final String CONSUMABLE = "consumable";

    static final int WEAPON_SLOT = 0;
    static final int FIRST_CONSUMABLE = 1;
    static final int LAST_CONSUMABLE = 5;
    /** How many of the consumable slots a player with the MCUtil mod has: its keys 1-4. */
    static final int MOD_CONSUMABLES = 4;
    static final int INDICATOR_SLOT = 6;
    static final int BAG_SLOT = 7;
    static final int GIVE_UP_SLOT = 8;
    /** A locked upper slot holding the one arrow a bow needs. */
    static final int ARROW_SLOT = 9;

    private DungeonItems() {
    }

    static @Nullable String kind(@Nullable ItemStack item) {
        return item == null || item.isEmpty() ? null
                : item.getPersistentDataContainer().get(TAG, PersistentDataType.STRING);
    }

    /** The last hotbar slot this player's consumables go into. */
    static int lastConsumable(Player player) {
        return ModLink.has(player) ? FIRST_CONSUMABLE + MOD_CONSUMABLES - 1 : LAST_CONSUMABLE;
    }

    /** The consumable slots by the keys the player presses for them ("2~6번"). */
    static String consumableKeys(Player player) {
        return ModLink.has(player) ? "1~" + MOD_CONSUMABLES + "번" : "2~6번";
    }

    static boolean isConsumable(@Nullable ItemStack item) {
        return CONSUMABLE.equals(kind(item));
    }

    /** Which consumable or relic the item is ({@link DungeonKeys#ITEM_ID}), or null. */
    static @Nullable String id(@Nullable ItemStack item) {
        return item == null || item.isEmpty() ? null
                : item.getPersistentDataContainer().get(DungeonKeys.ITEM_ID, PersistentDataType.STRING);
    }

    static ItemStack arrow() {
        return named(new ItemStack(Material.ARROW), "arrow", "끝없는 화살", NamedTextColor.GRAY, "쏴도 줄지 않아요.");
    }

    /** What sits in the indicator slot while no power-up module is there to make the real one. */
    static ItemStack emptyIndicator() {
        return named(new ItemStack(Material.GRAY_DYE), "indicator", "파워업 0개", NamedTextColor.LIGHT_PURPLE,
                "아직 얻은 파워업이 없어요.");
    }

    static ItemStack bag() {
        return named(new ItemStack(Material.CHEST), "bag", "보상 가방", NamedTextColor.GOLD,
                "우클릭하면 보상 보관함을 볼 수 있어요.", "보상은 던전에서 나갈 때 받아요.");
    }

    /** Takes the bag's slot in a practice entry: opens the practice menu. */
    static ItemStack practiceMenu() {
        return named(new ItemStack(Material.NETHER_STAR), "practice", "연습 메뉴", NamedTextColor.AQUA,
                "우클릭하면 무기·파워업·소모품을 받고", "보스·몹을 불러낼 수 있어요.");
    }

    static ItemStack giveUp() {
        return named(new ItemStack(Material.BARRIER), "giveup", "중도 포기", NamedTextColor.RED,
                "우클릭하면 확인 창이 떠요.", "끝낸 회차의 보상은 지키고, 진행 중인 회차는",
                "보스를 잡은 층마다 일반 인장 1개를 받아요.");
    }

    /** A plain labelled item for menus (no dungeon tag). */
    static ItemStack icon(Material type, int amount, String name, TextColor color, String... lore) {
        ItemStack item = new ItemStack(type, Math.clamp(amount, 1, 64));
        item.editMeta(meta -> {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lines);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        });
        return item;
    }

    /** Names the item, gives it grey lore lines and tags it as a dungeon item of the given kind. */
    static ItemStack named(ItemStack item, String kind, String name, TextColor color, String... lore) {
        item.editMeta(meta -> {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lines);
            meta.getPersistentDataContainer().set(TAG, PersistentDataType.STRING, kind);
        });
        return item;
    }
}
