package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The merchant's window of players who have the MCUtil mod, in place of the {@link ShopMenu}. The mod draws it and
 * asks to buy; whether that is possible is decided by the {@link ShopDeals}, as for a click.
 */
final class ModShop {

    /** The entries in the order they lie on the counter. */
    private static final int[] COUNTER = {0, 1, 2, ShopStock.HEAL, ShopStock.CONSUMABLE, ShopStock.ARMOR, ShopStock.POWER};

    /** For this many ticks a second right click on the merchant is the first one still being held. */
    private static final int HELD_TICKS = 20;

    /** One player's open window. It stays open as long as they are in the merchant's room. */
    private record Window(int id, int openedAt, ShopStock stock, Entity merchant, @Nullable Room room) {
    }

    private final DungeonApi api;
    private final WeaponArsenal arsenal;
    private final ShopArmor armor;
    private final ShopDeals deals;
    private final Map<UUID, Window> windows = new HashMap<>();
    private int lastId;

    ModShop(DungeonApi api, WeaponArsenal arsenal, ShopArmor armor, ShopDeals deals) {
        this.api = api;
        this.arsenal = arsenal;
        this.armor = armor;
        this.deals = deals;
        ModLink.on(Wire.Buy.class, this::buy);
        ModLink.on(Wire.Reroll.class, this::reroll);
        ModLink.on(Wire.ShopClose.class, (player, message) ->
                windows.computeIfPresent(player.getUniqueId(), (key, window) -> window.id == message.id() ? null : window));
    }

    void open(Player player, Entity merchant) {
        ShopStock stock = deals.stock(player);
        Window before = window(player);
        int now = Bukkit.getCurrentTick();
        if (stock == null || before != null && now - before.openedAt < HELD_TICKS) {
            return;
        }
        windows.put(player.getUniqueId(), new Window(++lastId, now, stock, merchant, api.room(player)));
        view(player);
    }

    void close(Player player) {
        Window window = windows.remove(player.getUniqueId());
        if (window != null) {
            ModLink.send(player, new Wire.Shop(false, window.id, 0, 0, 0, 0, 0, List.of(), null, null));
        }
    }

    void clear() {
        windows.clear();
    }

    /** Keeps an open window up to date, and closes it once the player may no longer buy there. */
    void view(Player player) {
        Window window = window(player);
        if (window != null) {
            ModLink.state(player, shop(player, window));
        }
    }

    private @Nullable Window window(Player player) {
        Window window = windows.get(player.getUniqueId());
        if (window != null && !(deals.current(player, window.stock) && window.merchant.isValid() && api.room(player) == window.room)) {
            close(player);
            return null;
        }
        return window;
    }

    // ---- what the player wants ------------------------------------------------------------

    private void buy(Player player, Wire.Buy wish) {
        Window window = window(player);
        if (window != null && window.id == wish.id() && window.stock.rerolls == wish.rerolls()) {
            answer(player, wish.entry(), deals.buy(player, window.stock, wish.entry(), wish.token()));
        }
    }

    private void reroll(Player player, Wire.Reroll wish) {
        Window window = window(player);
        if (window != null && window.id == wish.id() && window.stock.rerolls == wish.rerolls()) {
            answer(player, -1, deals.reroll(player, window.stock));
        }
    }

    private void answer(Player player, int entry, @Nullable String refusal) {
        if (refusal != null) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
        }
        ModLink.send(player, new Wire.ShopResult(refusal == null, entry, refusal == null ? null : refusal + "."));
        view(player);
    }

    // ---- what the window shows ------------------------------------------------------------

    private Wire.Shop shop(Player player, Window window) {
        ShopStock stock = window.stock;
        List<Wire.Good> goods = new ArrayList<>();
        for (int entry : COUNTER) {
            goods.add(good(player, stock, entry));
        }
        return new Wire.Shop(true, window.id, stock.rerolls, ShopDeals.rerollPrice(stock, stock.rerolls + 1),
                ShopDeals.rerollPrice(stock, stock.rerolls + 2), api.silver(player), ShopDeals.tokens(player), goods,
                weapon(arsenal.spec(player)), armor(armor.tier(player)));
    }

    private Wire.Good good(Player player, ShopStock stock, int entry) {
        boolean available = ShopDeals.available(stock, entry);
        boolean offered = available || ShopDeals.soldOut(stock, entry);
        String kind = ShopDeals.isWeapon(entry) ? "WEAPON" : switch (entry) {
            case ShopStock.HEAL -> "HEAL";
            case ShopStock.CONSUMABLE -> "CONSUMABLE";
            case ShopStock.ARMOR -> "ARMOR";
            default -> "POWER";
        };
        String name = null;
        Wire.Weapon weapon = null;
        Wire.Armor piece = null;
        Wire.Supply supply = null;
        int left = 1;
        if (offered) {
            switch (kind) {
                case "WEAPON" -> {
                    weapon = weapon(stock.weapons[entry]);
                    name = weapon.name();
                }
                case "ARMOR" -> {
                    piece = armor(stock.armor);
                    name = piece.name();
                }
                case "POWER" -> {
                    supply = stock.power.supply(player);
                    name = stock.power.name();
                }
                default -> {
                    supply = Services.consumables.supply(player, ShopDeals.consumable(stock, entry));
                    name = Services.consumables.name(supply.icon());
                    left = entry == ShopStock.HEAL ? stock.heal : stock.consumableLeft;
                }
            }
        }
        if (!available) {
            return new Wire.Good(entry, kind, name, offered ? 0 : -1, false, 0, 0, 0, 0, -1, null, weapon, piece, supply);
        }
        int price = ShopDeals.price(stock, entry, false);
        int cost = deals.cost(player, stock, entry, false);
        ShopDeals.Block block = deals.block(player, stock, entry);
        return new Wire.Good(entry, kind, name, left, stock.discount == entry, ShopDeals.listPrice(stock, entry), price, price - cost, cost,
                ShopDeals.tokenEntry(entry) ? deals.cost(player, stock, entry, true) : -1, block == null ? null : block.name(),
                weapon, piece, supply);
    }

    private static Wire.Weapon weapon(WeaponSpec spec) {
        double speed = switch (spec.family) {
            case RESONANCE -> spec.family.chargeTicks(spec.tier) / 20.0;
            case DAGGER -> WeaponDaggers.THROW_TICKS / 20.0;
            default -> spec.family.attackSpeed;
        };
        // One dagger's whole way, there and back.
        double damage = spec.family == WeaponFamily.DAGGER
                ? Math.round(spec.power() * (WeaponDaggers.THROWN + WeaponDaggers.BACK) * 10) / 10.0 : spec.power();
        List<Wire.Trait> traits = new ArrayList<>();
        for (WeaponTrait trait : spec.traits) {
            traits.add(new Wire.Trait(trait.id, trait.label, spec.strength(), trait.effect(spec.strength())));
        }
        return new Wire.Weapon(spec.family.id, spec.tier, spec.title(), damage, speed, traits);
    }

    private static Wire.Armor armor(ShopArmor.Tier tier) {
        return new Wire.Armor(tier.ordinal(), tier.label, tier.reduction);
    }
}
