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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The merchant's window and the purchase confirmation. Silver is a number, not an item, so this is a chest
 * window of icons with the prices in their lore; {@link ShopModule} cancels every click and passes the slot
 * on. Each player has their own {@link ShopStock}.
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

    /**
     * Base prices, before {@link Depth#price}. A floor pays one player about 100 silver at D1 (combat rooms 66,
     * the boss 20, the rest from treasure and secret rooms), and the shop is usually met halfway through it.
     */
    private static final int HEAL_PRICE = 15;
    /** By {@link Services.Consumables.Rarity}: 흔함, 드묾, 희귀. */
    private static final int[] CONSUMABLE_PRICE = {15, 25, 40};
    private static final int POWER_PRICE = 80;
    /** A power-up costs this much more per rarity step. */
    private static final double POWER_RARITY_FACTOR = 1.5;
    /** The first reroll; every further one in the same shop costs this much more. */
    private static final int REROLL_PRICE = 10;
    /** Chance that one weapon or consumable entry of a shop is on sale, and how much is taken off. */
    private static final double SALE_CHANCE = 0.3;
    private static final double SALE_OFF = 0.3;
    /** What a discount token takes off one purchase. */
    private static final double TOKEN_OFF = 0.3;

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
    private final Map<UUID, ShopStock> stocks = new HashMap<>();

    ShopMenu(DungeonApi api, WeaponArsenal arsenal, ShopArmor armor) {
        this.api = api;
        this.arsenal = arsenal;
        this.armor = armor;
    }

    static boolean isShopWindow(@Nullable InventoryHolder holder) {
        return holder instanceof Holder || holder instanceof ConfirmHolder;
    }

    // ---- stock --------------------------------------------------------------------------

    void forget(UUID player) {
        stocks.remove(player);
    }

    void clear() {
        stocks.clear();
    }

    /** The player's stock for the floor they are on, rolled on first use. */
    private ShopStock stock(Player player, DungeonRun run) {
        UUID id = player.getUniqueId();
        ShopStock stock = stocks.get(id);
        if (stock != null && stock.runSeed == run.seed && stock.depth == run.depth) {
            return stock;
        }
        long seed = run.seed ^ (run.depth * 0x9E3779B97F4A7C15L) ^ id.getMostSignificantBits()
                ^ Long.rotateLeft(id.getLeastSignificantBits(), 32);
        stock = new ShopStock(run.seed, run.depth, seed);
        Random random = new Random(seed);
        rollWeapons(player, stock, random);
        rollConsumable(stock, random);
        stock.armor = armor.next(player, stock.depth);
        if (Services.powerUps != null) {
            stock.power = Services.powerUps.rollOffer(player, random, stock.depth);
        }
        if (random.nextDouble() < SALE_CHANCE) {
            List<Integer> entries = new ArrayList<>();
            for (int entry = 0; entry <= ShopStock.CONSUMABLE; entry++) {
                if (available(stock, entry)) {
                    entries.add(entry);
                }
            }
            if (!entries.isEmpty()) {
                stock.discount = entries.get(random.nextInt(entries.size()));
            }
        }
        stocks.put(id, stock);
        return stock;
    }

    /** One weapon of the family in the player's hand, two of other families that differ from each other. */
    private void rollWeapons(Player player, ShopStock stock, Random random) {
        WeaponFamily held = arsenal.spec(player).family;
        List<WeaponFamily> others = new ArrayList<>(List.of(WeaponFamily.values()));
        others.remove(held);
        Collections.shuffle(others, random);
        stock.weapons[0] = arsenal.rollSpec(player, random, stock.depth, held);
        for (int i = 1; i < ShopStock.WEAPONS; i++) {
            stock.weapons[i] = arsenal.rollSpec(player, random, stock.depth, others.get(i - 1));
        }
    }

    private void rollConsumable(ShopStock stock, Random random) {
        stock.consumable = null;
        stock.consumableLeft = 0;
        Services.Consumables consumables = Services.consumables;
        if (consumables == null) {
            return;
        }
        // The healing potion has its own entry; a few tries keep the random one different.
        String id = null;
        for (int tries = 0; tries < 8 && (id == null || id.equals(Services.Consumables.HEAL)); tries++) {
            id = consumables.random(random, stock.depth, Services.Consumables.Rarity.COMMON,
                    Services.Consumables.Rarity.RARE);
        }
        stock.consumable = id;
        stock.consumableLeft = id == null ? 0 : ShopStock.CONSUMABLE_STOCK;
    }

    // ---- prices -------------------------------------------------------------------------

    private static boolean isWeapon(int entry) {
        return entry >= 0 && entry < ShopStock.WEAPONS;
    }

    /** Whether the entry still has something to sell. */
    private static boolean available(ShopStock stock, int entry) {
        if (isWeapon(entry)) {
            return stock.weapons[entry] != null;
        }
        return switch (entry) {
            case ShopStock.HEAL -> Services.consumables != null && stock.heal > 0;
            case ShopStock.CONSUMABLE -> Services.consumables != null && stock.consumable != null && stock.consumableLeft > 0;
            case ShopStock.POWER -> Services.powerUps != null && stock.power != null && !stock.powerSold;
            case ShopStock.ARMOR -> stock.armor != null && !stock.armorSold;
            default -> false;
        };
    }

    /** The entry's price at the stock's depth, before any discount. Only for an {@link #available} entry. */
    private static int listPrice(ShopStock stock, int entry) {
        if (isWeapon(entry)) {
            return stock.weapons[entry].price(stock.depth);
        }
        return switch (entry) {
            case ShopStock.HEAL -> Depth.price(HEAL_PRICE, stock.depth);
            case ShopStock.CONSUMABLE -> Depth.price(
                    CONSUMABLE_PRICE[Services.consumables.rarity(stock.consumable).ordinal()], stock.depth);
            case ShopStock.ARMOR -> Depth.price(stock.armor.price, stock.depth);
            default -> Depth.price(POWER_PRICE * Math.pow(POWER_RARITY_FACTOR, stock.power.rarityStep()), stock.depth);
        };
    }

    private static int reduced(int price, double off) {
        int step = WeaponArsenal.PRICE_STEP;
        return Math.max(step, (int) Math.round(price * (1 - off) / step) * step);
    }

    /** The price with the shop's sale and, if used, a discount token. A weapon remembers this as what it cost. */
    private static int price(ShopStock stock, int entry, boolean token) {
        int price = listPrice(stock, entry);
        if (stock.discount == entry) {
            price = reduced(price, SALE_OFF);
        }
        return token ? reduced(price, TOKEN_OFF) : price;
    }

    /** What the player actually pays: for a weapon the trade-in of the current one comes off. */
    private int cost(Player player, ShopStock stock, int entry, boolean token) {
        int price = price(stock, entry, token);
        return isWeapon(entry) ? Math.max(0, price - arsenal.tradeIn(player)) : price;
    }

    private static int rerollPrice(ShopStock stock) {
        return Depth.price(REROLL_PRICE, stock.depth) * (stock.rerolls + 1);
    }

    private ItemStack consumableItem(ShopStock stock, int entry) {
        return Services.consumables.item(entry == ShopStock.HEAL ? Services.Consumables.HEAL : stock.consumable, 1);
    }

    /** Why the player can't buy the entry right now, or null. */
    private @Nullable String blocked(Player player, ShopStock stock, int entry, int cost) {
        if (isWeapon(entry) && !arsenal.holdsWeapon(player)) {
            return "삼지창이 돌아온 뒤에 살 수 있어요";
        }
        if ((entry == ShopStock.HEAL || entry == ShopStock.CONSUMABLE) && !api.canFit(player, consumableItem(stock, entry))) {
            return "소모품 칸이 꽉 찼어요 (회복 물약 같은 종류는 겹쳐져요)";
        }
        int silver = api.silver(player);
        return silver < cost ? "은화가 " + (cost - silver) + " 모자라요" : null;
    }

    /**
     * Weapons, armour and power-ups are asked about once more; consumables never are. (A rule by the share of
     * the player's silver made the same potion buy at once and then ask, as the silver went down.)
     */
    private boolean needsConfirm(Player player, int entry, int cost) {
        return isWeapon(entry) || entry == ShopStock.POWER || entry == ShopStock.ARMOR;
    }

    // ---- the shop window ----------------------------------------------------------------

    void open(Player player) {
        DungeonRun run = api.run(player);
        if (run == null || run.busy || api.isDown(player)) {
            return;
        }
        Holder holder = new Holder(stock(player, run));
        holder.inventory = Bukkit.createInventory(holder, SIZE, Component.text("던전 상점"));
        render(holder.inventory, player, holder.stock);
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
        int reroll = rerollPrice(stock);
        inventory.setItem(REROLL_SLOT, icon(Material.CLOCK, "다시 뽑기", NamedTextColor.AQUA,
                line("무기 3칸과 무작위 소모품 칸을 새로 뽑아요.", NamedTextColor.GRAY),
                line("회복 물약과 파워업 칸은 그대로예요.", NamedTextColor.GRAY),
                line("가격 " + reroll + "은화", NamedTextColor.GOLD),
                silver < reroll ? line("은화가 " + (reroll - silver) + " 모자라요", NamedTextColor.RED)
                        : line("클릭하면 바로 뽑아요", NamedTextColor.YELLOW)));
    }

    /** The icon of one shelf entry: the goods with price and state, or a pane when there is nothing to sell. */
    private ItemStack shelf(Player player, ShopStock stock, int entry) {
        if (!available(stock, entry)) {
            boolean soldOut = isWeapon(entry) || (entry == ShopStock.HEAL && Services.consumables != null)
                    || (entry == ShopStock.CONSUMABLE && stock.consumable != null)
                    || (entry == ShopStock.POWER && stock.powerSold)
                    || (entry == ShopStock.ARMOR && stock.armorSold);
            return soldOut ? icon(Material.GRAY_STAINED_GLASS_PANE, "다 팔렸어요", NamedTextColor.GRAY) : filler();
        }
        boolean sale = stock.discount == entry;
        int price = price(stock, entry, false);
        int cost = cost(player, stock, entry, false);
        List<Component> lore = new ArrayList<>();
        lore.add(Component.empty());
        ItemStack item;
        if (isWeapon(entry)) {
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
            item = consumableItem(stock, entry);
            lore.add(line("재고 " + (entry == ShopStock.HEAL ? stock.heal : stock.consumableLeft) + "개", NamedTextColor.GRAY));
        }
        lore.add(line("가격 " + price + "은화" + (sale ? " (원래 " + listPrice(stock, entry) + "은화)" : ""), NamedTextColor.GOLD));
        if (isWeapon(entry) && cost != price) {
            lore.add(line("지금 무기 반납 −" + (price - cost) + " → 실제 " + cost + "은화", NamedTextColor.GREEN));
        }
        String blocked = blocked(player, stock, entry, cost);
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

    /** Whether the window still shows the player's stock of the floor they stand on. */
    private boolean current(Player player, ShopStock stock) {
        DungeonRun run = api.run(player);
        return run != null && !run.busy && !api.isDown(player) && stocks.get(player.getUniqueId()) == stock
                && stock.runSeed == run.seed && stock.depth == run.depth;
    }

    void click(Player player, Holder holder, int slot) {
        ShopStock stock = holder.stock;
        if (!current(player, stock)) {
            player.closeInventory();
            return;
        }
        if (slot == REROLL_SLOT) {
            reroll(player, stock);
            render(holder.inventory, player, stock);
            return;
        }
        int entry = entryAt(slot);
        if (entry < 0 || !available(stock, entry)) {
            return;
        }
        int cost = cost(player, stock, entry, false);
        String blocked = blocked(player, stock, entry, cost);
        if (blocked != null) {
            refuse(player, blocked + ".");
        } else if (needsConfirm(player, entry, cost)) {
            openConfirm(player, stock, entry);
            return;
        } else {
            buy(player, stock, entry, false);
        }
        render(holder.inventory, player, stock);
    }

    private void reroll(Player player, ShopStock stock) {
        int price = rerollPrice(stock);
        if (!api.spendSilver(player, price)) {
            refuse(player, "은화가 " + Math.max(0, price - api.silver(player)) + " 모자라요.");
            return;
        }
        stock.rerolls++;
        Random random = new Random(stock.seed + stock.rerolls * 0x632BE59BD9B4E019L);
        rollWeapons(player, stock, random);
        rollConsumable(stock, random);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
    }

    // ---- the confirmation ---------------------------------------------------------------

    private void openConfirm(Player player, ShopStock stock, int entry) {
        // Discount tokens are for weapons, armour and power-ups.
        boolean tokenOffered = (isWeapon(entry) || entry == ShopStock.POWER || entry == ShopStock.ARMOR)
                && Services.treasures != null
                && Services.treasures.discountTokens(player) > 0;
        ConfirmHolder holder = new ConfirmHolder(stock, entry, tokenOffered);
        Inventory inventory = Bukkit.createInventory(holder, InventoryType.HOPPER, Component.text("살까요?"));
        holder.inventory = inventory;
        int cost = cost(player, stock, entry, false);
        inventory.setItem(CONFIRM_BUY, icon(Material.LIME_STAINED_GLASS_PANE, "구매", NamedTextColor.GREEN,
                line(cost + "은화를 내요.", NamedTextColor.GOLD)));
        if (tokenOffered) {
            int withToken = cost(player, stock, entry, true);
            inventory.setItem(CONFIRM_TOKEN, icon(Material.PAPER, "할인 증표를 쓰고 구매", NamedTextColor.AQUA,
                    line("이 구매만 30% 할인돼요.", NamedTextColor.GRAY),
                    line(withToken + "은화를 내요. (증표 " + Services.treasures.discountTokens(player) + "장 보유)",
                            NamedTextColor.GOLD)));
        }
        inventory.setItem(CONFIRM_ITEM, shelf(player, stock, entry));
        inventory.setItem(CONFIRM_CANCEL, icon(Material.RED_STAINED_GLASS_PANE, "취소", NamedTextColor.RED));
        player.openInventory(inventory);
    }

    void click(Player player, ConfirmHolder holder, int slot) {
        ShopStock stock = holder.stock;
        if (!current(player, stock)) {
            player.closeInventory();
            return;
        }
        boolean buy = slot == CONFIRM_BUY || (slot == CONFIRM_TOKEN && holder.tokenOffered);
        if (!buy && slot != CONFIRM_CANCEL) {
            return;
        }
        if (buy && holder.rerolls == stock.rerolls && available(stock, holder.entry)) {
            buy(player, stock, holder.entry, slot == CONFIRM_TOKEN);
        }
        // Back to the shelf, a tick later: a window must not be swapped from inside its own click.
        Bukkit.getScheduler().runTask(api.plugin(), () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == holder) {
                if (current(player, stock)) {
                    open(player);
                } else {
                    player.closeInventory();
                }
            }
        });
    }

    // ---- buying -------------------------------------------------------------------------

    /** Checks everything again at the moment of purchase, takes the silver and hands the goods over. */
    private boolean buy(Player player, ShopStock stock, int entry, boolean token) {
        int cost = cost(player, stock, entry, token);
        String blocked = blocked(player, stock, entry, cost);
        if (blocked != null) {
            refuse(player, blocked + ".");
            return false;
        }
        // The token is only checked here and used up once the goods have changed hands: a purchase that is
        // refunded further down must not cost one.
        if (token && (Services.treasures == null || Services.treasures.discountTokens(player) <= 0)) {
            refuse(player, "할인 증표가 없어요.");
            return false;
        }
        if (!api.spendSilver(player, cost)) {
            refuse(player, "은화가 모자라요.");
            return false;
        }
        String paid = cost + "은화" + (token ? ", 할인 증표 1장" : "");
        if (isWeapon(entry)) {
            WeaponSpec weapon = stock.weapons[entry];
            stock.weapons[entry] = null;
            arsenal.equip(player, weapon, price(stock, entry, token, weapon));
            api.info(player, "새 무기: " + weapon.name() + " (" + paid + ")");
        } else if (entry == ShopStock.POWER) {
            Services.PowerOffer offer = stock.power;
            stock.powerSold = true;
            if (!Services.powerUps.grant(player, offer)) {
                api.addSilver(player, cost);
                refuse(player, "이 파워업은 더 받을 수 없어서 은화를 돌려드렸어요.");
                return false;
            }
            api.refreshIndicator(player);
            api.info(player, "파워업: " + offer.name() + " (" + paid + ")");
        } else if (entry == ShopStock.ARMOR) {
            ShopArmor.Tier tier = stock.armor;
            stock.armorSold = true;
            armor.equip(player, tier);
            api.info(player, "새 갑옷: " + tier.label + ", 받는 피해 −" + tier.percent() + "% (" + paid + ")");
        } else {
            int left = api.giveConsumable(player, consumableItem(stock, entry));
            if (left > 0) {
                api.addSilver(player, cost);
                refuse(player, "소모품 칸이 꽉 차서 은화를 돌려드렸어요.");
                return false;
            }
            String id = entry == ShopStock.HEAL ? Services.Consumables.HEAL : stock.consumable;
            if (entry == ShopStock.HEAL) {
                stock.heal--;
            } else {
                stock.consumableLeft--;
            }
            api.info(player, Services.consumables.name(id) + " 구매 (" + paid + ")");
        }
        if (token) {
            Services.treasures.useDiscountToken(player);
        }
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        return true;
    }

    /** The price of a weapon that has just left the shelf (the entry is already empty). */
    private static int price(ShopStock stock, int entry, boolean token, WeaponSpec weapon) {
        int price = weapon.price(stock.depth);
        if (stock.discount == entry) {
            price = reduced(price, SALE_OFF);
        }
        return token ? reduced(price, TOKEN_OFF) : price;
    }

    private void refuse(Player player, String reason) {
        api.error(player, reason);
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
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
