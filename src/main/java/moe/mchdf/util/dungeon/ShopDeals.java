package moe.mchdf.util.dungeon;

import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * What the merchant sells to whom and for how much, and the sale itself. Each player has their own
 * {@link ShopStock}. {@link ShopMenu} shows it as a chest window, {@link ModShop} to players with the mod.
 */
final class ShopDeals {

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

    /** Why something can't be sold, apart from the silver. */
    enum Block {
        /** The current weapon is a trident on its way: there is nothing to trade in. */
        THROWN("삼지창이 돌아온 뒤에 살 수 있어요"),
        FULL("소모품 칸이 꽉 찼어요 (회복 물약 같은 종류는 겹쳐져요)");

        final String text;

        Block(String text) {
            this.text = text;
        }
    }

    private final DungeonApi api;
    private final WeaponArsenal arsenal;
    private final ShopArmor armor;
    private final Map<UUID, ShopStock> stocks = new HashMap<>();

    ShopDeals(DungeonApi api, WeaponArsenal arsenal, ShopArmor armor) {
        this.api = api;
        this.arsenal = arsenal;
        this.armor = armor;
    }

    // ---- stock --------------------------------------------------------------------------

    void forget(UUID player) {
        stocks.remove(player);
    }

    void clear() {
        stocks.clear();
    }

    /** The player's stock for the floor they are on, rolled on first use, or null while they can't buy. */
    @Nullable ShopStock stock(Player player) {
        DungeonRun run = api.run(player);
        if (run == null || run.busy || api.isDown(player)) {
            return null;
        }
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
        Arrays.fill(stock.weaponSold, false);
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

    /** Whether this is still the player's stock of the floor they stand on, and they can buy. */
    boolean current(Player player, ShopStock stock) {
        DungeonRun run = api.run(player);
        return run != null && !run.busy && !api.isDown(player) && stocks.get(player.getUniqueId()) == stock
                && stock.runSeed == run.seed && stock.depth == run.depth;
    }

    // ---- prices -------------------------------------------------------------------------

    static boolean isWeapon(int entry) {
        return entry >= 0 && entry < ShopStock.WEAPONS;
    }

    /** Whether the entry still has something to sell. */
    static boolean available(ShopStock stock, int entry) {
        if (isWeapon(entry)) {
            return !stock.weaponSold[entry];
        }
        return switch (entry) {
            case ShopStock.HEAL -> Services.consumables != null && stock.heal > 0;
            case ShopStock.CONSUMABLE -> Services.consumables != null && stock.consumable != null && stock.consumableLeft > 0;
            case ShopStock.POWER -> Services.powerUps != null && stock.power != null && !stock.powerSold;
            case ShopStock.ARMOR -> stock.armor != null && !stock.armorSold;
            default -> false;
        };
    }

    /** Whether the entry has sold what it had, as opposed to never having had anything. */
    static boolean soldOut(ShopStock stock, int entry) {
        return isWeapon(entry) ? stock.weaponSold[entry] : switch (entry) {
            case ShopStock.HEAL -> Services.consumables != null && stock.heal <= 0;
            case ShopStock.CONSUMABLE -> stock.consumable != null && stock.consumableLeft <= 0;
            case ShopStock.POWER -> stock.powerSold;
            case ShopStock.ARMOR -> stock.armorSold;
            default -> false;
        };
    }

    /** The entry's price at the stock's depth, before any discount. Only for an {@link #available} entry. */
    static int listPrice(ShopStock stock, int entry) {
        if (isWeapon(entry)) {
            return stock.weapons[entry].price(stock.depth);
        }
        return switch (entry) {
            // The healing potion keeps its price at every depth.
            case ShopStock.HEAL -> HEAL_PRICE;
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
    static int price(ShopStock stock, int entry, boolean token) {
        int price = listPrice(stock, entry);
        if (stock.discount == entry) {
            price = reduced(price, SALE_OFF);
        }
        return token ? reduced(price, TOKEN_OFF) : price;
    }

    /** What the player actually pays: for a weapon the trade-in of the current one comes off. */
    int cost(Player player, ShopStock stock, int entry, boolean token) {
        int price = price(stock, entry, token);
        return isWeapon(entry) ? Math.max(0, price - arsenal.tradeIn(player)) : price;
    }

    /** What the {@code number}th reroll of this stock costs, counted from 1. */
    static int rerollPrice(ShopStock stock, int number) {
        return Depth.price(REROLL_PRICE, stock.depth) * number;
    }

    /** Whether the player has a discount token to use for the entry: they are for weapons, armour and power-ups. */
    static boolean takesToken(Player player, int entry) {
        return tokenEntry(entry) && tokens(player) > 0;
    }

    static boolean tokenEntry(int entry) {
        return isWeapon(entry) || entry == ShopStock.POWER || entry == ShopStock.ARMOR;
    }

    static int tokens(Player player) {
        return Services.treasures == null ? 0 : Services.treasures.discountTokens(player);
    }

    /** The id of what a consumable entry sells. */
    static String consumable(ShopStock stock, int entry) {
        return entry == ShopStock.HEAL ? Services.Consumables.HEAL : stock.consumable;
    }

    static ItemStack consumableItem(ShopStock stock, int entry) {
        return Services.consumables.item(consumable(stock, entry), 1);
    }

    /** What keeps the player from buying the entry, however much silver they have, or null. */
    @Nullable Block block(Player player, ShopStock stock, int entry) {
        if (isWeapon(entry)) {
            return arsenal.holdsWeapon(player) ? null : Block.THROWN;
        }
        boolean consumable = entry == ShopStock.HEAL || entry == ShopStock.CONSUMABLE;
        return consumable && !api.canFit(player, consumableItem(stock, entry)) ? Block.FULL : null;
    }

    /** Why the player can't buy the entry right now, or null. */
    @Nullable String blocked(Player player, ShopStock stock, int entry, int cost) {
        Block block = block(player, stock, entry);
        if (block != null) {
            return block.text;
        }
        int silver = api.silver(player);
        return silver < cost ? "은화가 " + (cost - silver) + " 모자라요" : null;
    }

    // ---- buying -------------------------------------------------------------------------

    /** Rolls new weapons and a new random consumable. Returns why not, or null once it is done. */
    @Nullable String reroll(Player player, ShopStock stock) {
        int price = rerollPrice(stock, stock.rerolls + 1);
        if (!api.spendSilver(player, price)) {
            return "은화가 " + Math.max(0, price - api.silver(player)) + " 모자라요";
        }
        stock.rerolls++;
        Random random = new Random(stock.seed + stock.rerolls * 0x632BE59BD9B4E019L);
        rollWeapons(player, stock, random);
        rollConsumable(stock, random);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
        return null;
    }

    /**
     * Checks everything again at the moment of purchase, takes the silver and hands the goods over. Returns why
     * not, or null once it is done.
     */
    @Nullable String buy(Player player, ShopStock stock, int entry, boolean token) {
        if (!available(stock, entry)) {
            return "다 팔렸어요";
        }
        // The token is only checked here and used up once the goods have changed hands: a purchase that is
        // refunded further down must not cost one.
        if (token && !takesToken(player, entry)) {
            return "할인 증표를 쓸 수 없어요";
        }
        int cost = cost(player, stock, entry, token);
        String blocked = blocked(player, stock, entry, cost);
        if (blocked != null) {
            return blocked;
        }
        if (!api.spendSilver(player, cost)) {
            return "은화가 모자라요";
        }
        String paid = cost + "은화" + (token ? ", 할인 증표 1장" : "");
        if (isWeapon(entry)) {
            WeaponSpec weapon = stock.weapons[entry];
            stock.weaponSold[entry] = true;
            arsenal.equip(player, weapon, price(stock, entry, token));
            api.info(player, "새 무기: " + weapon.name() + " (" + paid + ")");
        } else if (entry == ShopStock.POWER) {
            Services.PowerOffer offer = stock.power;
            stock.powerSold = true;
            if (!Services.powerUps.grant(player, offer)) {
                api.addSilver(player, cost);
                return "이 파워업은 더 받을 수 없어서 은화를 돌려드렸어요";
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
                return "소모품 칸이 꽉 차서 은화를 돌려드렸어요";
            }
            if (entry == ShopStock.HEAL) {
                stock.heal--;
            } else {
                stock.consumableLeft--;
            }
            api.info(player, Services.consumables.name(consumable(stock, entry)) + " 구매 (" + paid + ")");
        }
        if (token) {
            Services.treasures.useDiscountToken(player);
        }
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        return null;
    }
}
