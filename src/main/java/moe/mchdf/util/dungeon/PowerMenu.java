package moe.mchdf.util.dungeon;

import moe.mchdf.util.dungeon.PowerType.Rarity;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * The pick window: a three-row chest only its owner sees. Top middle the depth zone and its chances, the
 * options spread over the middle row, the reroll and the way out in the bottom row. One click on an option
 * takes it.
 */
final class PowerMenu implements InventoryHolder {

    static final int SIZE = 27;
    static final int INFO_SLOT = 4;
    static final int REROLL_SLOT = 21;
    static final int CLOSE_SLOT = 23;
    private static final int MIDDLE_ROW = 9;
    private static final int ROW = 9;

    final UUID owner;
    /** The {@link Services.PickSpec#key()} of the offer this window shows. */
    final String key;
    private final Inventory inventory;
    /** How many option positions the last {@link #render} laid out. */
    private int shown;

    PowerMenu(Player owner, String key, int picks) {
        this.owner = owner.getUniqueId();
        this.key = key;
        this.inventory = Bukkit.createInventory(this, SIZE,
                Component.text(picks > 1 ? "파워업 고르기 · " + picks + "개" : "파워업 고르기"));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    /** The slot of the option at {@code index} of {@code count}: centred with a gap, or side by side past five. */
    private static int optionSlot(int index, int count) {
        if (count > 5) {
            return MIDDLE_ROW + Math.min(index, ROW - 1);
        }
        return MIDDLE_ROW + ROW / 2 - (count - 1) + index * 2;
    }

    /** The option index shown in the slot, or -1. */
    int optionAt(int slot) {
        for (int index = 0; index < shown; index++) {
            if (optionSlot(index, shown) == slot) {
                return index;
            }
        }
        return -1;
    }

    void render(PowerDisplay display, Player player, PowerState.Pick pick, int depth, int rerollCost, int silver) {
        inventory.clear();
        ItemStack filler = PowerDisplay.icon(Material.BLACK_STAINED_GLASS_PANE, 1, " ", NamedTextColor.DARK_GRAY);
        for (int slot = 0; slot < SIZE; slot++) {
            inventory.setItem(slot, filler);
        }
        inventory.setItem(INFO_SLOT, info(pick, depth));
        shown = Math.min(pick.options.size(), ROW);
        for (int index = 0; index < shown; index++) {
            PowerType type = pick.options.get(index);
            inventory.setItem(optionSlot(index, shown), type == null
                    ? PowerDisplay.icon(Material.GRAY_STAINED_GLASS_PANE, 1, "이미 골랐어요", NamedTextColor.GRAY)
                    : display.optionIcon(player, type, "클릭하면 바로 골라요."));
        }
        if (pick.spec.reroll()) {
            inventory.setItem(REROLL_SLOT, pick.rerolled
                    ? PowerDisplay.icon(Material.GRAY_DYE, 1, "다시 굴리기", NamedTextColor.GRAY, "여기서는 이미 다시 굴렸어요.")
                    : PowerDisplay.icon(Material.ENDER_EYE, 1, "다시 굴리기 · 은화 " + rerollCost, NamedTextColor.AQUA,
                    "은화를 내고 후보를 다시 굴려요.", "한 곳에서 한 번만 할 수 있어요.", "지금 은화: " + silver));
        }
        inventory.setItem(CLOSE_SLOT, PowerDisplay.icon(Material.BARRIER, 1, "그만두기", NamedTextColor.RED,
                "고르지 않고 떠나도 돼요.", "다시 열면 같은 후보가 그대로 있어요."));
    }

    private static ItemStack info(PowerState.Pick pick, int depth) {
        Depth.Zone zone = pick.zone;
        String rarities = switch (Math.clamp(pick.spec.minRarity(), 0, 2)) {
            case 1 -> "귀함 " + PowerType.percent(1 - PowerRoller.MIN_RARE_MYSTIC_CHANCE) + " · 신비 "
                    + PowerType.percent(PowerRoller.MIN_RARE_MYSTIC_CHANCE);
            case 2 -> "신비만 나와요";
            default -> "보통 " + PowerType.percent(PowerRoller.chance(zone, Rarity.COMMON)) + " · 귀함 "
                    + PowerType.percent(PowerRoller.chance(zone, Rarity.RARE)) + " · 신비 "
                    + PowerType.percent(PowerRoller.chance(zone, Rarity.MYSTIC));
        };
        String trade = pick.spec.allowTrade() && PowerRoller.chance(zone, Rarity.TRADE) > 0
                ? "거래 칸 " + PowerType.percent(PowerRoller.chance(zone, Rarity.TRADE)) : "거래 칸 없음";
        String picks = pick.picksLeft > 1 ? pick.picksLeft + "개를 골라요." : "하나를 골라요.";
        return PowerDisplay.icon(Material.COMPASS, 1, "깊이 D" + depth + " · " + zone.label + " 확률", NamedTextColor.GOLD,
                rarities, trade, picks);
    }
}
