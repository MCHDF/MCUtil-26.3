package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The merchant's window and the purchase confirmation over the {@link ShopDeals}. Silver is a number, not an
 * item, so this is a chest window of icons with the prices in their lore; {@link ShopModule} cancels every
 * click and passes the slot on. Each player has their own {@link ShopStock}.
 */
final class ShopMenu {

    private static final int SIZE = 27;
    private static final int[] WEAPON_SLOTS = {1, 2, 3};
    private static final int HEAL_SLOT = 5;
    private static final int CONSUMABLE_SLOT = 6;
    private static final int ARMOR_SLOT = 7;
    private static final int POWER_SLOT = 8;
    private static final int CURRENT_SLOT = 18;
    private static final int WORN_SLOT = 19;
    private static final int SILVER_SLOT = 22;
    private static final int REROLL_SLOT = 26;

    private static final int CONFIRM_BUY = 0;
    private static final int CONFIRM_TOKEN = 1;
    private static final int CONFIRM_ITEM = 2;
    private static final int CONFIRM_CANCEL = 4;

    /** The shop window of one player. */
    static final class Holder implements InventoryHolder {
        final ShopStock stock;
        private Inventory inventory;

        Holder(ShopStock stock) {
            this.stock = stock;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    /** The hopper window asking once more before a purchase. */
    static final class ConfirmHolder implements InventoryHolder {
        final ShopStock stock;
        final int entry;
        /** {@link ShopStock#rerolls} when the window opened: the shelf must not have changed since. */
        final int rerolls;
        final boolean tokenOffered;
        private Inventory inventory;

        ConfirmHolder(ShopStock stock, int entry, boolean tokenOffered) {
            this.stock = stock;
            this.entry = entry;
            this.rerolls = stock.rerolls;
            this.tokenOffered = tokenOffered;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private final DungeonApi api;
    private final WeaponArsenal arsenal;
    private final ShopArmor armor;
    private final ShopDeals deals;

    ShopMenu(DungeonApi api, WeaponArsenal arsenal, ShopArmor armor, ShopDeals deals) {
        this.api = api;
        this.arsenal = arsenal;
        this.armor = armor;
        this.deals = deals;
    }

    static boolean isShopWindow(@Nullable InventoryHolder holder) {
        return holder instanceof Holder || holder instanceof ConfirmHolder;
    }

    /**
     * Every purchase is asked about once more, consumables included. (A rule by the share of the player's
     * silver once made the same potion buy at once and then ask, as the silver went down.)
     */
    private boolean needsConfirm(Player player, int entry, int cost) {
        return true;
    }

    // ---- the shop window ----------------------------------------------------------------

    void open(Player player) {
        ShopStock stock = deals.stock(player);
        if (stock == null) {
            return;
        }
        Holder holder = new Holder(stock);
        holder.inventory = Bukkit.createInventory(holder, SIZE, Component.text("던전 상점"));
        render(holder.inventory, player, stock);
        player.openInventory(holder.inventory);
    }

    private void render(Inventory inventory, Player player, ShopStock stock) {
        ItemStack filler = filler();
        for (int slot = 0; slot < SIZE; slot++) {
            inventory.setItem(slot, filler);
        }
        for (int i = 0; i < ShopStock.WEAPONS; i++) {
            inventory.setItem(WEAPON_SLOTS[i], shelf(player, stock, i));
        }
        inventory.setItem(HEAL_SLOT, shelf(player, stock, ShopStock.HEAL));
        inventory.setItem(CONSUMABLE_SLOT, shelf(player, stock, ShopStock.CONSUMABLE));
        inventory.setItem(ARMOR_SLOT, shelf(player, stock, ShopStock.ARMOR));
        inventory.setItem(POWER_SLOT, shelf(player, stock, ShopStock.POWER));
        inventory.setItem(WORN_SLOT, extend(armor.tier(player).icon(), null, List.of(Component.empty(),
                line("지금 입은 갑옷이에요.", NamedTextColor.GRAY))));

        int tradeIn = arsenal.tradeIn(player);
        inventory.setItem(CURRENT_SLOT, extend(arsenal.spec(player).item(), null, List.of(Component.empty(),
                line("지금 쓰는 무기예요.", NamedTextColor.GRAY),
                tradeIn > 0 ? line("새 무기를 사면 반납값 " + tradeIn + "은화를 깎아 드려요.", NamedTextColor.GREEN)
                        : line("이 무기는 반납값이 없어요.", NamedTextColor.GRAY))));
        int silver = api.silver(player);
        inventory.setItem(SILVER_SLOT, icon(Material.IRON_NUGGET, "보유 은화 " + silver, NamedTextColor.WHITE,
                line("몹을 잡고 방을 클리어하면 얻어요.", NamedTextColor.GRAY)));
        int reroll = ShopDeals.rerollPrice(stock, stock.rerolls + 1);
        inventory.setItem(REROLL_SLOT, icon(Material.CLOCK, "다시 뽑기", NamedTextColor.AQUA,
                line("무기 3칸과 무작위 소모품 칸을 새로 뽑아요.", NamedTextColor.GRAY),
                line("회복 물약과 파워업 칸은 그대로예요.", NamedTextColor.GRAY),
                line("가격 " + reroll + "은화", NamedTextColor.GOLD),
                silver < reroll ? line("은화가 " + (reroll - silver) + " 모자라요", NamedTextColor.RED)
                        : line("클릭하면 바로 뽑아요", NamedTextColor.YELLOW)));
    }

    /** The icon of one shelf entry: the goods with price and state, or a pane when there is nothing to sell. */
    private ItemStack shelf(Player player, ShopStock stock, int entry) {
        if (!ShopDeals.available(stock, entry)) {
            return ShopDeals.soldOut(stock, entry) ? icon(Material.GRAY_STAINED_GLASS_PANE, "다 팔렸어요", NamedTextColor.GRAY) : filler();
        }
        boolean sale = stock.discount == entry;
        int price = ShopDeals.price(stock, entry, false);
        int cost = deals.cost(player, stock, entry, false);
        List<Component> lore = new ArrayList<>();
        lore.add(Component.empty());
        ItemStack item;
        if (ShopDeals.isWeapon(entry)) {
            item = stock.weapons[entry].item();
            lore.add(line("핫바 1번 무기와 바뀌어요", NamedTextColor.GRAY));
        } else if (entry == ShopStock.POWER) {
            item = stock.power.icon(player).clone();
            lore.add(line("사면 바로 파워업 목록에 더해져요", NamedTextColor.GRAY));
        } else if (entry == ShopStock.ARMOR) {
            item = stock.armor.icon();
            ShopArmor.Tier worn = armor.tier(player);
            lore.add(line("지금 입은 " + worn.label + "(−" + worn.percent() + "%)과 바뀌어요", NamedTextColor.GRAY));
        } else {
            item = ShopDeals.consumableItem(stock, entry);
            lore.add(line("재고 " + (entry == ShopStock.HEAL ? stock.heal : stock.consumableLeft) + "개", NamedTextColor.GRAY));
        }
        lore.add(line("가격 " + price + "은화" + (sale ? " (원래 " + ShopDeals.listPrice(stock, entry) + "은화)" : ""), NamedTextColor.GOLD));
        if (ShopDeals.isWeapon(entry) && cost != price) {
            lore.add(line("지금 무기 반납 −" + (price - cost) + " → 실제 " + cost + "은화", NamedTextColor.GREEN));
        }
        String blocked = deals.blocked(player, stock, entry, cost);
        if (blocked != null) {
            lore.add(line(blocked, NamedTextColor.RED));
        } else {
            lore.add(line(needsConfirm(player, entry, cost) ? "클릭하면 확인 창이 열려요" : "클릭하면 바로 사요",
                    NamedTextColor.YELLOW));
        }
        return extend(item, sale ? " (30% 할인)" : null, lore);
    }

    private int entryAt(int slot) {
        for (int i = 0; i < ShopStock.WEAPONS; i++) {
            if (WEAPON_SLOTS[i] == slot) {
                return i;
            }
        }
        return switch (slot) {
            case HEAL_SLOT -> ShopStock.HEAL;
            case CONSUMABLE_SLOT -> ShopStock.CONSUMABLE;
            case POWER_SLOT -> ShopStock.POWER;
            case ARMOR_SLOT -> ShopStock.ARMOR;
            default -> -1;
        };
    }

    void click(Player player, Holder holder, int slot) {
        ShopStock stock = holder.stock;
        if (!deals.current(player, stock)) {
            player.closeInventory();
            return;
        }
        if (slot == REROLL_SLOT) {
            refuse(player, deals.reroll(player, stock));
            render(holder.inventory, player, stock);
            return;
        }
        int entry = entryAt(slot);
        if (entry < 0 || !ShopDeals.available(stock, entry)) {
            return;
        }
        int cost = deals.cost(player, stock, entry, false);
        String blocked = deals.blocked(player, stock, entry, cost);
        if (blocked != null) {
            refuse(player, blocked);
        } else if (needsConfirm(player, entry, cost)) {
            openConfirm(player, stock, entry);
            return;
        } else {
            refuse(player, deals.buy(player, stock, entry, false));
        }
        render(holder.inventory, player, stock);
    }

    // ---- the confirmation ---------------------------------------------------------------

    private void openConfirm(Player player, ShopStock stock, int entry) {
        boolean tokenOffered = ShopDeals.takesToken(player, entry);
        ConfirmHolder holder = new ConfirmHolder(stock, entry, tokenOffered);
        Inventory inventory = Bukkit.createInventory(holder, InventoryType.HOPPER, Component.text("살까요?"));
        holder.inventory = inventory;
        int cost = deals.cost(player, stock, entry, false);
        inventory.setItem(CONFIRM_BUY, icon(Material.LIME_STAINED_GLASS_PANE, "구매", NamedTextColor.GREEN,
                line(cost + "은화를 내요.", NamedTextColor.GOLD)));
        if (tokenOffered) {
            int withToken = deals.cost(player, stock, entry, true);
            inventory.setItem(CONFIRM_TOKEN, icon(Material.PAPER, "할인 증표를 쓰고 구매", NamedTextColor.AQUA,
                    line("이 구매만 30% 할인돼요.", NamedTextColor.GRAY),
                    line(withToken + "은화를 내요. (증표 " + ShopDeals.tokens(player) + "장 보유)",
                            NamedTextColor.GOLD)));
        }
        inventory.setItem(CONFIRM_ITEM, shelf(player, stock, entry));
        inventory.setItem(CONFIRM_CANCEL, icon(Material.RED_STAINED_GLASS_PANE, "취소", NamedTextColor.RED));
        player.openInventory(inventory);
    }

    void click(Player player, ConfirmHolder holder, int slot) {
        ShopStock stock = holder.stock;
        if (!deals.current(player, stock)) {
            player.closeInventory();
            return;
        }
        boolean buy = slot == CONFIRM_BUY || (slot == CONFIRM_TOKEN && holder.tokenOffered);
        if (!buy && slot != CONFIRM_CANCEL) {
            return;
        }
        if (buy && holder.rerolls == stock.rerolls && ShopDeals.available(stock, holder.entry)) {
            refuse(player, deals.buy(player, stock, holder.entry, slot == CONFIRM_TOKEN));
        }
        // Back to the shelf, a tick later: a window must not be swapped from inside its own click.
        Bukkit.getScheduler().runTask(api.plugin(), () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == holder) {
                if (deals.current(player, stock)) {
                    open(player);
                } else {
                    player.closeInventory();
                }
            }
        });
    }

    /** Tells the player why something did not work; does nothing for null, when it did. */
    private void refuse(Player player, @Nullable String reason) {
        if (reason != null) {
            api.error(player, reason + ".");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
        }
    }

    // ---- icons --------------------------------------------------------------------------

    private static Component line(String text, TextColor color) {
        return WeaponSpec.line(text, color);
    }

    private static ItemStack icon(Material type, String name, TextColor color, Component... lore) {
        ItemStack item = new ItemStack(type);
        item.editMeta(meta -> {
            meta.displayName(line(name, color));
            meta.lore(List.of(lore));
        });
        return item;
    }

    private static ItemStack filler() {
        ItemStack item = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        item.editMeta(meta -> meta.setHideTooltip(true));
        return item;
    }

    /** Adds a green suffix to the item's name and lines under its lore. */
    private static ItemStack extend(ItemStack item, @Nullable String suffix, List<Component> extra) {
        item.editMeta(meta -> {
            if (suffix != null && meta.hasDisplayName()) {
                Component name = meta.displayName();
                if (name != null) {
                    meta.displayName(name.append(line(suffix, NamedTextColor.GREEN)));
                }
            }
            List<Component> lore = new ArrayList<>();
            List<Component> old = meta.lore();
            if (old != null) {
                lore.addAll(old);
            }
            lore.addAll(extra);
            meta.lore(lore);
        });
        return item;
    }
}
