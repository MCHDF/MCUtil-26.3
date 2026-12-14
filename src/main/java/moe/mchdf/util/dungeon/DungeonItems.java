package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The items of the dungeon's own inventory. Hotbar: slot 1 the start weapon, 2-6 consumables, 7 the power-up
 * indicator, 8 the reward bag, 9 give up. Every item carries a {@code mcutil:dungeon_item} tag saying what it is;
 * anything but a consumable is fixed in its slot.
 */
final class DungeonItems {

    static final NamespacedKey TAG = new NamespacedKey("mcutil", "dungeon_item");

    static final int WEAPON_SLOT = 0;
    static final int FIRST_CONSUMABLE = 1;
    static final int LAST_CONSUMABLE = 5;
    static final int INDICATOR_SLOT = 6;
    static final int BAG_SLOT = 7;
    static final int GIVE_UP_SLOT = 8;
    /** A locked upper slot holding the one arrow bows and crossbows need. */
    static final int ARROW_SLOT = 9;

    static final List<Material> WEAPONS = List.of(Material.IRON_SWORD, Material.IRON_AXE, Material.BOW,
            Material.CROSSBOW, Material.TRIDENT);
    private static final Map<Material, String> WEAPON_NAMES = Map.of(Material.IRON_SWORD, "모험가의 검",
            Material.IRON_AXE, "모험가의 도끼", Material.BOW, "모험가의 활", Material.CROSSBOW, "모험가의 쇠뇌",
            Material.TRIDENT, "모험가의 삼지창");
    static final List<String> CONSUMABLES = List.of("heal", "apple", "speed");

    private DungeonItems() {
    }

    static @Nullable String kind(@Nullable ItemStack item) {
        return item == null || item.isEmpty() ? null
                : item.getPersistentDataContainer().get(TAG, PersistentDataType.STRING);
    }

    static boolean isConsumable(@Nullable ItemStack item) {
        String kind = kind(item);
        return kind != null && CONSUMABLES.contains(kind);
    }

    static Material randomWeapon() {
        return WEAPONS.get(ThreadLocalRandom.current().nextInt(WEAPONS.size()));
    }

    static ItemStack weapon(Material type) {
        ItemStack item = named(new ItemStack(type), "weapon", WEAPON_NAMES.get(type), NamedTextColor.AQUA,
                "이번 입장의 시작 무기예요. 내구도가 닳지 않아요.");
        item.editMeta(meta -> {
            meta.setUnbreakable(true);
            meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
            if (type == Material.TRIDENT) {
                meta.addEnchant(Enchantment.LOYALTY, 3, true);
            }
        });
        return item;
    }

    static boolean usesArrows(Material weapon) {
        return weapon == Material.BOW || weapon == Material.CROSSBOW;
    }

    static ItemStack arrow() {
        return named(new ItemStack(Material.ARROW), "arrow", "끝없는 화살", NamedTextColor.GRAY, "쏴도 줄지 않아요.");
    }

    static ItemStack indicator(PlayerState state) {
        int total = state.totalPowerUps();
        List<String> lore = new ArrayList<>();
        if (total == 0) {
            lore.add("아직 얻은 강화가 없어요.");
        }
        for (PowerUp powerUp : PowerUp.values()) {
            int count = state.count(powerUp);
            if (count > 0) {
                lore.add(powerUp.label + " ×" + count + " · " + powerUp.description);
            }
        }
        if (state.pendingPicks > 0) {
            lore.add("우클릭: 강화 고르기 (" + state.pendingPicks + "번 남음)");
        }
        ItemStack item = named(new ItemStack(total == 0 ? Material.GRAY_DYE : Material.NETHER_STAR, Math.clamp(total, 1, 64)),
                "indicator", "판 내부 강화 " + total + "개", NamedTextColor.LIGHT_PURPLE, lore.toArray(String[]::new));
        if (state.pendingPicks > 0) {
            item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        }
        return item;
    }

    static ItemStack bag() {
        return named(new ItemStack(Material.CHEST), "bag", "보상 가방", NamedTextColor.GOLD,
                "우클릭하면 보상 보관함을 볼 수 있어요.", "보상은 던전에서 나갈 때 받아요.");
    }

    static ItemStack giveUp() {
        return named(new ItemStack(Material.BARRIER), "giveup", "중도 포기", NamedTextColor.RED,
                "우클릭하면 확인 창이 떠요.", "진행 중인 회차의 보상만 잃고, 끝낸 회차의 보상은 지켜요.");
    }

    static ItemStack consumable(String kind, int amount) {
        ItemStack item = switch (kind) {
            case "apple" -> named(new ItemStack(Material.GOLDEN_APPLE, amount), kind, "황금 사과", NamedTextColor.YELLOW,
                    "먹으면 흡수와 재생을 얻어요.");
            case "speed" -> {
                ItemStack potion = named(new ItemStack(Material.POTION, amount), kind, "신속의 물약", NamedTextColor.AQUA,
                        "마시면 3분 동안 빨라져요.");
                potion.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(PotionType.SWIFTNESS));
                yield potion;
            }
            default -> {
                ItemStack potion = named(new ItemStack(Material.POTION, amount), "heal", "치유 물약", NamedTextColor.RED,
                        "마시면 체력을 4칸 회복해요.");
                potion.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(PotionType.STRONG_HEALING));
                yield potion;
            }
        };
        item.editMeta(meta -> meta.setMaxStackSize(16));
        return item;
    }

    static ItemStack randomConsumable() {
        return consumable(CONSUMABLES.get(ThreadLocalRandom.current().nextInt(CONSUMABLES.size())), 1);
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

    private static ItemStack named(ItemStack item, String kind, String name, TextColor color, String... lore) {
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
