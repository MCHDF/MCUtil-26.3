package moe.mchdf.util.dungeon;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers;
import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The armour of a dungeon entry. Everyone walks in wearing leather; a shop sells the next tier, one step
 * per shop. The pieces are only the look: their vanilla armour points are taken off, and the protection is
 * the tier's share of damage taken, kept in {@link Stats} outside the reduction cap of the power-ups. All
 * numbers are starting points to tune.
 */
final class ShopArmor {

    /** The tiers in the order they are bought. */
    enum Tier {
        LEATHER("가죽 갑옷", 0.25, 0, 1, Material.LEATHER_HELMET, Material.LEATHER_CHESTPLATE,
                Material.LEATHER_LEGGINGS, Material.LEATHER_BOOTS),
        CHAINMAIL("사슬 갑옷", 0.35, 60, 1, Material.CHAINMAIL_HELMET, Material.CHAINMAIL_CHESTPLATE,
                Material.CHAINMAIL_LEGGINGS, Material.CHAINMAIL_BOOTS),
        IRON("철 갑옷", 0.45, 110, 3, Material.IRON_HELMET, Material.IRON_CHESTPLATE,
                Material.IRON_LEGGINGS, Material.IRON_BOOTS),
        DIAMOND("다이아몬드 갑옷", 0.55, 170, 5, Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE,
                Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS);

        final String label;
        /** The share of damage taken that the tier takes off (0.25 = 25% less). */
        final double reduction;
        /** Shop price before {@link Depth#price}; 0 for the tier everyone starts in. */
        final int price;
        /** The first depth whose shops sell it. */
        final int firstDepth;
        private final Material helmet;
        private final Material chest;
        private final Material legs;
        private final Material boots;

        Tier(String label, double reduction, int price, int firstDepth, Material helmet, Material chest, Material legs,
             Material boots) {
            this.label = label;
            this.reduction = reduction;
            this.price = price;
            this.firstDepth = firstDepth;
            this.helmet = helmet;
            this.chest = chest;
            this.legs = legs;
            this.boots = boots;
        }

        int percent() {
            return (int) Math.round(reduction * 100);
        }

        /** The chestplate as an icon, named and described. */
        ItemStack icon() {
            return piece(chest);
        }

        private ItemStack piece(Material type) {
            ItemStack item = new ItemStack(type);
            // No vanilla armour points: the tier's reduction is the whole protection.
            item.setData(DataComponentTypes.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.itemAttributes().build());
            item.editMeta(meta -> {
                meta.displayName(WeaponSpec.line(label, NamedTextColor.WHITE));
                meta.lore(List.of(WeaponSpec.line("받는 피해 −" + percent() + "%", NamedTextColor.GRAY)));
                meta.setUnbreakable(true);
            });
            return item;
        }
    }

    static final String SOURCE = "shop:armor";

    private final DungeonApi api;
    private final Map<UUID, Tier> worn = new HashMap<>();

    ShopArmor(DungeonApi api) {
        this.api = api;
    }

    /** What the player wears, for the equipment window. */
    Wire.GearPiece gear(Player player, int depth) {
        Tier tier = tier(player);
        Tier[] tiers = Tier.values();
        List<Wire.GearNote> notes = new ArrayList<>();
        notes.add(GearSheet.note("TEXT", "네 부위가 한 벌이에요", "상점에서 한 단계씩 올려요"));
        if (tier.ordinal() + 1 < tiers.length) {
            Tier better = tiers[tier.ordinal() + 1];
            notes.add(GearSheet.note("SOFT", "다음 단계", better.label + " −" + better.percent() + "%"
                    + (better.firstDepth > depth ? ", D" + better.firstDepth + "부터 팔아요" : "")));
        }
        return new Wire.GearPiece("ARMOR", tier.chest.getKey().getKey(), tier.label, null, tier.ordinal() + 1, tiers.length,
                "받는 피해 −" + tier.percent() + "%", notes);
    }

    Tier tier(Player player) {
        return worn.getOrDefault(player.getUniqueId(), Tier.LEATHER);
    }

    /** The tier a shop at the depth sells this player: one above what they wear, or null when there is none yet. */
    @Nullable Tier next(Player player, int depth) {
        Tier[] tiers = Tier.values();
        int index = tier(player).ordinal() + 1;
        return index < tiers.length && tiers[index].firstDepth <= depth ? tiers[index] : null;
    }

    /** Dresses the player in the tier and sets its protection. */
    void equip(Player player, Tier tier) {
        worn.put(player.getUniqueId(), tier);
        PlayerInventory inventory = player.getInventory();
        inventory.setHelmet(tier.piece(tier.helmet));
        inventory.setChestplate(tier.piece(tier.chest));
        inventory.setLeggings(tier.piece(tier.legs));
        inventory.setBoots(tier.piece(tier.boots));
        PlayerState state = api.state(player);
        if (state != null) {
            state.stats.set(SOURCE, Stats.Stat.TAKEN_MULT, 1 - tier.reduction);
        }
    }

    void forget(Player player) {
        worn.remove(player.getUniqueId());
    }

    void clear() {
        worn.clear();
    }
}
