package moe.mchdf.util.custom;

import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Tag;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;

import java.util.UUID;

/**
 * Keeps bound items (gacha items, seals, shards) with their owner. Only the owner picks one up; it may sit in
 * a chest, but nobody else can take it out or use it; it can't be parked in a bundle, an item frame, an armor
 * stand or an allay. One that still ends up in someone else's inventory is sent to its owner's claim box the
 * next time that inventory is looked at (join, opening or closing a window, using the item).
 *
 * Hoppers are handled by {@link ItemGuardListener}, which keeps them away from every custom item.
 */
public final class BindingListener implements Listener {

    private final Plugin plugin;
    private final PlayerStore store;

    public BindingListener(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    // ---- on the ground ---------------------------------------------------------------

    /** A bound item lying on the ground (thrown, dropped on death, spilled from a broken chest) waits for its owner. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onItemSpawn(ItemSpawnEvent event) {
        UUID owner = Bound.owner(event.getEntity().getItemStack());
        if (owner != null && event.getEntity().getOwner() == null) {
            event.getEntity().setOwner(owner);
        }
    }

    /** Only the owner picks a bound item up; mobs (allays, foxes, zombies) never do. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onPickup(EntityPickupItemEvent event) {
        ItemStack item = event.getItem().getItemStack();
        if (Bound.owner(item) == null) {
            return;
        }
        if (!(event.getEntity() instanceof Player player) || Bound.isOthers(item, player)) {
            event.setCancelled(true);
        }
    }

    // ---- in windows ------------------------------------------------------------------

    /**
     * Another player's bound item can't be moved by any kind of click, and no bound item goes into a bundle.
     * Low priority, so the menus of this plugin see the click already cancelled.
     */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        ItemStack swapped = null;
        if (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0) {
            swapped = player.getInventory().getItem(event.getHotbarButton());
        } else if (event.getClick() == ClickType.SWAP_OFFHAND) {
            swapped = player.getInventory().getItemInOffHand();
        }
        if (Bound.isOthers(current, player) || Bound.isOthers(cursor, player) || Bound.isOthers(swapped, player)) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("다른 사람에게 귀속된 아이템이에요.", NamedTextColor.RED));
            return;
        }
        if ((isBundle(cursor) && Bound.owner(current) != null) || (isBundle(current) && Bound.owner(cursor) != null)) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("귀속된 아이템은 꾸러미에 넣을 수 없어요.", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && Bound.isOthers(event.getOldCursor(), player)) {
            event.setCancelled(true);
        }
    }

    private static boolean isBundle(@Nullable ItemStack item) {
        return item != null && !item.isEmpty() && Tag.ITEMS_BUNDLES.isTagged(item.getType());
    }

    // ---- use -------------------------------------------------------------------------

    /**
     * An item bound to someone else does nothing in this player's hands. Cancelled first of all, so the item
     * handlers (which ignore a denied item use) never run for it; then the item goes back to its owner.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (Bound.isOthers(event.getItem(), player)) {
            event.setCancelled(true);
            event.setUseItemInHand(Event.Result.DENY);
            event.setUseInteractedBlock(Event.Result.DENY);
            Bukkit.getScheduler().runTask(plugin, () -> sweep(player));
        }
    }

    /** No bound item is handed to an allay, and another player's bound item isn't used on any entity. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItem(event.getHand());
        if (Bound.isOthers(item, player)) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(plugin, () -> sweep(player));
        } else if (Bound.owner(item) != null && event.getRightClicked() instanceof Allay) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (Bound.owner(event.getPlayerItem()) != null || Bound.isOthers(event.getArmorStandItem(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.LOW)
    public void onItemFrame(PlayerItemFrameChangeEvent event) {
        boolean placing = event.getAction() == PlayerItemFrameChangeEvent.ItemFrameChangeAction.PLACE;
        if (placing ? Bound.owner(event.getItemStack()) != null : Bound.isOthers(event.getItemStack(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    // ---- strays ----------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        sweep(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) {
            sweep(player);
        }
    }

    /** After the close has put a held item back in the inventory. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            Bukkit.getScheduler().runTask(plugin, () -> sweep(player));
        }
    }

    /** Sends every item in the player's inventory that is bound to someone else to that owner's claim box. */
    public void sweep(Player player) {
        if (!player.isOnline()) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        int moved = 0;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (!Bound.isOthers(item, player)) {
                continue;
            }
            inventory.setItem(slot, null);
            sendHome(player, item);
            moved++;
        }
        ItemStack cursor = player.getItemOnCursor();
        if (Bound.isOthers(cursor, player)) {
            player.setItemOnCursor(null);
            sendHome(player, cursor);
            moved++;
        }
        if (moved > 0) {
            player.sendMessage(Component.text("다른 사람에게 귀속된 아이템 " + moved + "종을 주인의 수령함으로 돌려보냈어요.",
                    NamedTextColor.YELLOW));
        }
    }

    private void sendHome(Player holder, ItemStack item) {
        UUID owner = Bound.owner(item);
        if (owner == null) {
            return;
        }
        store.addClaim(owner, item);
        CustomItem custom = CustomItem.of(item);
        String name = (custom == null ? item.getType().getKey().getKey() : custom.label) + " ×" + item.getAmount();
        plugin.getLogger().info("Bound item " + name + " found on " + holder.getName() + " returned to the claim box of " + owner);
        Player online = Bukkit.getPlayer(owner);
        if (online != null) {
            online.sendMessage(Component.text("내 귀속 아이템 " + name + "이(가) 수령함으로 돌아왔어요. ", NamedTextColor.YELLOW)
                    .append(Component.text("[/수령함]", NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/claim"))));
        }
    }
}
