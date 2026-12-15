package moe.mchdf.util.dungeon;

import io.papermc.paper.event.entity.EntityLoadCrossbowEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Objects;

/**
 * The rules of the dungeon inventory that hold whatever the items are. Tagged items other than consumables
 * stay where they were put: they can't be moved, dropped or swapped, the off hand (a relic) included.
 * Consumables live in hotbar slots 2-6, stack up to the item's own limit and vanish when dropped. Nothing is
 * picked up from the floor but consumables (and silver, see {@link CoreSilver}), and only the dungeon's own
 * windows open.
 */
final class CoreInventory implements Listener {

    private static final String PACKAGE = CoreInventory.class.getPackageName();

    private final DungeonManager manager;

    CoreInventory(DungeonManager manager) {
        this.manager = manager;
    }

    // ---- the consumable slots -----------------------------------------------------------

    private static boolean consumableSlot(int slot) {
        return slot >= DungeonItems.FIRST_CONSUMABLE && slot <= DungeonItems.LAST_CONSUMABLE;
    }

    /** Whether two consumables are the same one: by {@link DungeonKeys#ITEM_ID}, or by likeness without one. */
    private static boolean sameKind(ItemStack a, ItemStack b) {
        String id = DungeonItems.id(a);
        return id != null ? id.equals(DungeonItems.id(b)) : DungeonItems.id(b) == null && a.isSimilar(b);
    }

    /**
     * Stacks the item onto its own kind in the consumable slots, then fills empty ones, each up to the item's
     * max stack size. Returns how many did not fit; with {@code apply} false nothing is changed.
     */
    private static int place(Player player, ItemStack item, boolean apply) {
        PlayerInventory inventory = player.getInventory();
        int limit = Math.max(1, item.getMaxStackSize());
        int left = item.getAmount();
        if (limit == 1) {
            // A consumable that doesn't stack is one per player (the revive lantern): a second never fits,
            // whichever module hands it out.
            for (int slot = DungeonItems.FIRST_CONSUMABLE; slot <= DungeonItems.LAST_CONSUMABLE; slot++) {
                ItemStack there = inventory.getItem(slot);
                if (there != null && !there.isEmpty() && sameKind(there, item)) {
                    return left;
                }
            }
            left = 1;
        }
        int refused = item.getAmount() - left;
        for (int slot = DungeonItems.FIRST_CONSUMABLE; slot <= DungeonItems.LAST_CONSUMABLE && left > 0; slot++) {
            ItemStack there = inventory.getItem(slot);
            if (there == null || there.isEmpty() || !sameKind(there, item) || there.getAmount() >= limit) {
                continue;
            }
            int moved = Math.min(left, limit - there.getAmount());
            left -= moved;
            if (apply) {
                there.setAmount(there.getAmount() + moved);
                inventory.setItem(slot, there);
            }
        }
        for (int slot = DungeonItems.FIRST_CONSUMABLE; slot <= DungeonItems.LAST_CONSUMABLE && left > 0; slot++) {
            ItemStack there = inventory.getItem(slot);
            if (there != null && !there.isEmpty()) {
                continue;
            }
            int moved = Math.min(left, limit);
            left -= moved;
            if (apply) {
                ItemStack placed = item.clone();
                placed.setAmount(moved);
                inventory.setItem(slot, placed);
            }
        }
        return left + refused;
    }

    boolean canFit(Player player, ItemStack consumable) {
        return consumable.isEmpty() || place(player, consumable, false) == 0;
    }

    int give(Player player, ItemStack consumable) {
        return consumable.isEmpty() ? 0 : place(player, consumable, true);
    }

    /** Puts consumables that ended up outside their slots (a cursor item when a window closed) back in. */
    private void tidy(Player player) {
        if (!manager.inRun(player) || !player.isOnline()) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.isEmpty() || !DungeonItems.isConsumable(item) || consumableSlot(slot)) {
                continue;
            }
            inventory.setItem(slot, null);
            int left = give(player, item);
            if (left > 0) {
                item.setAmount(left);
                player.getWorld().dropItem(player.getLocation(), item);
            }
        }
    }

    // ---- windows ------------------------------------------------------------------------

    /** A window of the dungeon's own: one of the core's, or a module's with a holder from this package or none. */
    private static boolean ownWindow(InventoryHolder holder) {
        return holder == null || Objects.equals(holder.getClass().getPackageName(), PACKAGE);
    }

    /** Chests, ender chests, villagers and the like stay shut inside. */
    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && manager.inRun(player)
                && !ownWindow(event.getInventory().getHolder())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        boolean coreMenu = event.getInventory().getHolder() instanceof DungeonMenus.Holder;
        DungeonRun run = manager.run(player);
        if (run == null) {
            if (coreMenu) {
                event.setCancelled(true);
            }
            return;
        }
        if (coreMenu) {
            event.setCancelled(true);
            if (event.getClickedInventory() == event.getInventory()) {
                manager.menuClick(player, run, (DungeonMenus.Holder) event.getInventory().getHolder(), event.getSlot());
            }
            return;
        }
        if (event.getClickedInventory() != null && event.getClickedInventory() != player.getInventory()) {
            // A module's window: the click is its to judge.
            return;
        }
        // The player's own inventory: only the five consumable slots can be rearranged, one plain click at a
        // time, and not while a window is open that an item could be left in.
        boolean plain = event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT;
        boolean windowOpen = event.getInventory().getType() != InventoryType.CRAFTING;
        if (!plain || windowOpen || event.getClickedInventory() == null || !consumableSlot(event.getSlot())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player
                && (manager.inRun(player) || event.getInventory().getHolder() instanceof DungeonMenus.Holder)) {
            event.setCancelled(true);
        }
    }

    /** An item left on the cursor lands anywhere when the window closes; put consumables back in their slots. */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player && manager.inRun(player) && manager.plugin().isEnabled()) {
            Bukkit.getScheduler().runTask(manager.plugin(), () -> tidy(player));
        }
    }

    // ---- dropping, swapping, picking up -------------------------------------------------

    /** A consumable thrown away is gone, to free its slot; everything else stays in hand. */
    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!manager.inRun(event.getPlayer())) {
            return;
        }
        if (DungeonItems.isConsumable(event.getItemDrop().getItemStack())) {
            event.getItemDrop().remove();
        } else {
            event.setCancelled(true);
        }
    }

    /**
     * The hand-swap key never swaps: the off hand holds the relic, and the key is how it is used. This runs
     * last so the module that owns relics still sees the key press.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (manager.inRun(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Only dungeon consumables are picked up, into the consumable slots, as far as they fit. */
    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            if (Dungeons.isDungeonWorld(event.getEntity().getWorld())) {
                event.setCancelled(true);
            }
            return;
        }
        if (!manager.inRun(player)) {
            return;
        }
        event.setCancelled(true);
        Item drop = event.getItem();
        ItemStack stack = drop.getItemStack();
        if (!DungeonItems.isConsumable(stack) || manager.isDown(player)) {
            return;
        }
        int left = give(player, stack);
        if (left == stack.getAmount()) {
            return;
        }
        player.playSound(Sound.sound(Key.key("entity.item.pickup"), Sound.Source.PLAYER, 0.4f, 1.6f), Sound.Emitter.self());
        if (left <= 0) {
            drop.remove();
        } else {
            stack.setAmount(left);
            drop.setItemStack(stack);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickupArrow(PlayerPickupArrowEvent event) {
        Player player = event.getPlayer();
        if (!manager.inRun(player)) {
            return;
        }
        // A returning trident goes back to the weapon slot; if a replacement was handed out meanwhile, it vanishes.
        ItemStack weapon = player.getInventory().getItem(DungeonItems.WEAPON_SLOT);
        if (event.getArrow() instanceof Trident && (weapon == null || weapon.isEmpty())) {
            return;
        }
        event.setCancelled(true);
        if (event.getArrow() instanceof Trident) {
            event.getArrow().remove();
        }
    }

    /** What a bow shoots can't be collected. The weapon module puts the bow's one arrow back after each shot. */
    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player player && manager.inRun(player)) {
            event.setConsumeItem(false);
            if (event.getProjectile() instanceof AbstractArrow arrow) {
                arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            }
            Bukkit.getScheduler().runTask(manager.plugin(), player::updateInventory);
        }
    }

    /** The Infinity enchantment doesn't work on crossbows, so loading one is kept from taking the arrow here. */
    @EventHandler(ignoreCancelled = true)
    public void onLoadCrossbow(EntityLoadCrossbowEvent event) {
        if (event.getEntity() instanceof Player player && manager.inRun(player)) {
            event.setConsumeItem(false);
            Bukkit.getScheduler().runTask(manager.plugin(), player::updateInventory);
        }
    }

    /** A drunk potion leaves no bottle behind in the consumable slots. */
    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (manager.inRun(event.getPlayer()) && event.getItem().getType() == Material.POTION) {
            event.setReplacement(new ItemStack(Material.AIR));
        }
    }
}
