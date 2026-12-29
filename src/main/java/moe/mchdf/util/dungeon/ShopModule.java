package moe.mchdf.util.dungeon;

import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Trident;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.UUID;

/**
 * The shop: the merchant's room, the shop window and the weapon pool with its traits. The weapon side
 * ({@link WeaponArsenal}) serves the other modules as {@link Services#weapons}; the window is {@link ShopMenu},
 * or {@link ModShop} for players with the mod, both over the same {@link ShopDeals}.
 */
final class ShopModule implements DungeonModule, Listener {

    /** On the merchant: right-clicking it opens the shop window. A boolean. */
    private static final NamespacedKey SHOPKEEPER = new NamespacedKey("mcutil", "dungeon_shopkeeper");
    private static final String MERCHANT_NAME = "던전 상인";
    private static final String MERCHANT_HINT = "우클릭해서 거래";

    /** The middle of a wall, and where the stall moves to when every wall has a door. */
    private static final int WALL_MIDDLE = Room.SIZE / 2;
    private static final int WALL_CORNER = 5;

    private final DungeonApi api;
    private final WeaponArsenal arsenal;
    private final ShopArmor armor;
    private final ShopDeals deals;
    private final ShopMenu menu;
    private final ModShop window;
    private final WeaponResonance resonance;

    ShopModule(DungeonApi api) {
        this.api = api;
        this.arsenal = new WeaponArsenal(api);
        this.armor = new ShopArmor(api);
        this.deals = new ShopDeals(api, arsenal, armor);
        this.menu = new ShopMenu(api, arsenal, armor, deals);
        this.window = new ModShop(api, arsenal, armor, deals);
        this.resonance = new WeaponResonance(api);
        Services.weapons = arsenal;
        Services.handlers.put(RoomType.SHOP, new RoomHandler() {
            @Override
            public void built(DungeonRun run, Room room) {
                furnish(room);
            }
        });
    }

    // ---- the room -----------------------------------------------------------------------

    /**
     * The stall against a wall without a door (the north one if it is free): the merchant behind a spruce
     * counter with a lantern on each end and a barrel on each side. The middle of the room stays empty. A
     * template that marked the merchant's place ({@link RoomSpot#MERCHANT}) has built its own stall: only the
     * merchant goes there, looking at the middle of the room.
     */
    private void furnish(Room room) {
        if (room.origin == null) {
            return;
        }
        Location marked = room.marked(RoomSpot.MERCHANT);
        if (marked != null) {
            spawnMerchant(room, room.facingMiddle(marked));
            return;
        }
        Dir side = null;
        for (Dir dir : new Dir[]{Dir.NORTH, Dir.EAST, Dir.WEST, Dir.SOUTH}) {
            if (!room.doors.contains(dir)) {
                side = dir;
                break;
            }
        }
        int middle = WALL_MIDDLE;
        if (side == null) {
            side = Dir.NORTH;
            middle = WALL_CORNER;
        }
        for (int along = middle - 2; along <= middle + 2; along++) {
            place(room, side, along, 3, 1, Material.SPRUCE_PLANKS);
        }
        place(room, side, middle - 2, 3, 2, Material.LANTERN);
        place(room, side, middle + 2, 3, 2, Material.LANTERN);
        place(room, side, middle - 3, 1, 1, Material.BARREL);
        place(room, side, middle + 3, 1, 1, Material.BARREL);

        Location at = block(room, side, middle, 2, 1).getLocation().add(0.5, 0, 0.5);
        at.setYaw(switch (side) {
            case NORTH -> 0f;
            case SOUTH -> 180f;
            case WEST -> -90f;
            case EAST -> 90f;
        });
        spawnMerchant(room, at);
    }

    /** The merchant and the hint above it, standing at {@code at} and facing its way. */
    private void spawnMerchant(Room room, Location at) {
        api.track(room, at.getWorld().spawn(at, WanderingTrader.class, trader -> {
            trader.setAI(false);
            trader.setInvulnerable(true);
            trader.setSilent(true);
            trader.setCollidable(false);
            trader.setCanPickupItems(false);
            trader.setDespawnDelay(0);
            // A wandering trader drinks invisibility at night and milk at dawn, even with its AI off.
            trader.setCanDrinkPotion(false);
            trader.setCanDrinkMilk(false);
            trader.setRemoveWhenFarAway(false);
            trader.setPersistent(false);
            trader.customName(Component.text(MERCHANT_NAME, NamedTextColor.GOLD));
            trader.setCustomNameVisible(true);
            trader.getPersistentDataContainer().set(SHOPKEEPER, PersistentDataType.BOOLEAN, true);
        }));
        api.track(room, at.getWorld().spawn(at.clone().add(0, 2.6, 0), TextDisplay.class, display -> {
            display.text(Component.text(MERCHANT_HINT, NamedTextColor.YELLOW));
            display.setBillboard(Display.Billboard.CENTER);
            display.setPersistent(false);
        }));
    }

    /** The block {@code along} a wall of the room and {@code depth} blocks in from it, {@code y} above the room's floor level. */
    private static Block block(Room room, Dir side, int along, int depth, int y) {
        int x = switch (side) {
            case WEST -> depth;
            case EAST -> Room.SIZE - 1 - depth;
            default -> along;
        };
        int z = switch (side) {
            case NORTH -> depth;
            case SOUTH -> Room.SIZE - 1 - depth;
            default -> along;
        };
        return room.origin.getWorld().getBlockAt(room.origin.getBlockX() + x, room.origin.getBlockY() + y,
                room.origin.getBlockZ() + z);
    }

    /** Decoration only goes where the room (a hand-built template, perhaps) has left air. */
    private static void place(Room room, Dir side, int along, int depth, int y, Material type) {
        Block block = block(room, side, along, depth, y);
        if (block.getType().isAir()) {
            block.setType(type, false);
        }
    }

    private static boolean isShopkeeper(org.bukkit.entity.Entity entity) {
        return entity.getPersistentDataContainer().has(SHOPKEEPER);
    }

    /** A right click on the merchant opens the shop window instead of the vanilla trade. */
    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!isShopkeeper(event.getRightClicked())) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND
                && (Services.powerUps == null || !Services.powerUps.choosing(event.getPlayer()))) {
            if (ModLink.has(event.getPlayer())) {
                window.open(event.getPlayer(), event.getRightClicked());
            } else {
                menu.open(event.getPlayer());
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onShopkeeperDamage(EntityDamageEvent event) {
        if (isShopkeeper(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** The merchant stays as it is: no invisibility at night, nor anything else that lands on it. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onShopkeeperEffect(org.bukkit.event.entity.EntityPotionEffectEvent event) {
        if (isShopkeeper(event.getEntity()) && event.getAction() != org.bukkit.event.entity.EntityPotionEffectEvent.Action.REMOVED
                && event.getAction() != org.bukkit.event.entity.EntityPotionEffectEvent.Action.CLEARED) {
            event.setCancelled(true);
        }
    }

    // ---- the windows --------------------------------------------------------------------

    /** The shop's own windows open for a player in the dungeon even where other windows are kept shut. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onOpen(InventoryOpenEvent event) {
        if (event.isCancelled() && ShopMenu.isShopWindow(event.getInventory().getHolder())
                && event.getPlayer() instanceof Player player && api.run(player) != null && !api.isDown(player)) {
            event.setCancelled(false);
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (!ShopMenu.isShopWindow(holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || event.getClickedInventory() != event.getInventory()) {
            return;
        }
        if (holder instanceof ShopMenu.Holder shop) {
            menu.click(player, shop, event.getSlot());
        } else if (holder instanceof ShopMenu.ConfirmHolder confirm) {
            menu.click(player, confirm, event.getSlot());
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (ShopMenu.isShopWindow(event.getInventory().getHolder())) {
            event.setCancelled(true);
        }
    }

    private void closeWindow(Player player) {
        window.close(player);
        if (ShopMenu.isShopWindow(player.getOpenInventory().getTopInventory().getHolder())) {
            player.closeInventory();
        }
    }

    // ---- bows, tridents and the resonance cannon ---------------------------------------

    /** Letting go of a charging resonance cannon fires it. */
    @EventHandler
    public void onStopUsing(PlayerStopUsingItemEvent event) {
        resonance.release(event);
    }

    /**
     * Bows never use up the one arrow, and what they shoot carries the weapon's tier and traits.
     * A bow has taken its arrow before this event and the server never reads {@code setConsumeItem} for it,
     * so the arrow is put back here; a cancelled shot has taken it as well.
     */
    @EventHandler
    public void onShoot(EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player player && api.run(player) != null) {
            arsenal.refillArrow(player);
            if (event.isCancelled()) {
                return;
            }
            event.setConsumeItem(false);
            arsenal.shot(player, event.getBow(), event.getProjectile());
            resend(player);
        }
    }

    /** The client has already taken the arrow away on its side; show it the real inventory again. */
    private void resend(Player player) {
        Bukkit.getScheduler().runTask(api.plugin(), () -> {
            if (player.isOnline()) {
                player.updateInventory();
            }
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof Trident trident && trident.getShooter() instanceof Player player
                && api.run(player) != null) {
            arsenal.thrown(player, trident);
        }
    }

    /**
     * A player's arrow or thrown trident flies through the party and the players' allies (wolves and the like)
     * instead of stopping on them: friendly hits do no damage anyway, and a shot lost on a member's back in a
     * crowded room only punished ranged weapons. First, so nothing else treats it as a hit.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFriendlyHit(ProjectileHitEvent event) {
        org.bukkit.entity.Entity hit = event.getHitEntity();
        if (hit == null || !(event.getEntity() instanceof AbstractArrow)
                || !(event.getEntity().getShooter() instanceof Player shooter) || api.run(shooter) == null) {
            return;
        }
        if (hit instanceof Player || hit.getPersistentDataContainer().has(DungeonKeys.ALLY)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event) {
        if (event.getEntity() instanceof Trident trident) {
            arsenal.tridentHit(event, trident);
        }
    }

    /**
     * Vanilla sends an arrow back off a target that took no damage from it: a boss (whose hit goes into its
     * health pool and is cancelled) or a mob in its half second of grace. A player's arrow that is flying
     * backwards the tick after hitting something is removed instead of bouncing about.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onArrowLanded(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof AbstractArrow arrow) || arrow instanceof Trident
                || !(event.getHitEntity() instanceof LivingEntity) || event.getHitEntity() instanceof Player
                || !(arrow.getShooter() instanceof Player player) || api.run(player) == null) {
            return;
        }
        Vector before = arrow.getVelocity();
        Bukkit.getScheduler().runTask(api.plugin(), () -> {
            if (arrow.isValid() && !arrow.isInBlock() && arrow.getVelocity().dot(before) < 0) {
                arrow.remove();
            }
        });
    }

    // ---- hooks --------------------------------------------------------------------------

    @Override
    public void onHit(Hit hit) {
        arsenal.onHit(hit);
    }

    @Override
    public void afterHit(Hit hit) {
        arsenal.afterHit(hit);
    }

    @Override
    public void onKill(Kill kill) {
        arsenal.onKill(kill);
    }

    /** A new floor has new shops: everyone's stock is rolled again when they first open one. */
    @Override
    public void onFloorStart(DungeonRun run) {
        for (UUID member : run.members) {
            deals.forget(member);
        }
        for (Player player : api.players(run)) {
            closeWindow(player);
        }
    }

    /** Everyone starts an entry in the first armour tier. */
    @Override
    public void gear(DungeonRun run, Player player, PlayerState state, GearSheet sheet) {
        sheet.spec = arsenal.current(player);
        sheet.weapon = sheet.spec.gear();
        sheet.armor = armor.gear(player, run.depth);
    }

    @Override
    public void onEnter(DungeonRun run, Player player, PlayerState state) {
        armor.equip(player, ShopArmor.Tier.LEATHER);
    }

    @Override
    public void onDown(DungeonRun run, Player player, PlayerState state) {
        closeWindow(player);
        resonance.cancel(player);
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        closeWindow(player);
        deals.forget(player.getUniqueId());
        resonance.cancel(player);
        arsenal.forget(player);
        armor.forget(player);
    }

    @Override
    public void view(DungeonRun run, Player player, PlayerState state) {
        window.view(player);
    }

    @Override
    public void shutdown() {
        window.clear();
        deals.clear();
        arsenal.shutdown();
        resonance.shutdown();
        armor.clear();
    }
}
