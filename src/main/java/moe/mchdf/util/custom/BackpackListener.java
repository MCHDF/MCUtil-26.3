package moe.mchdf.util.custom;

import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Opens a backpack's 36 slots. The stacks live in the owner's {@link PlayerStore} file ({@link Backpacks}), not
 * in the item, so only the engraved owner can open one and only while the item is the slot's current generation.
 *
 * While a backpack is open it is locked: backpacks and shulker boxes can't be moved at all (which also keeps
 * them out of the backpack), and it closes when the player drops something, dies, changes world or quits.
 * The contents are written back after every click as well as on close, so a crash loses nothing.
 */
public final class BackpackListener implements Listener {

    private static final Sound OPEN_SOUND = Sound.sound(Key.key("item.bundle.drop_contents"), Sound.Source.PLAYER, 1f, 1f);
    private static final Sound CLOSE_SOUND = Sound.sound(Key.key("item.bundle.insert"), Sound.Source.PLAYER, 1f, 0.9f);

    /** An open backpack: whose it is and which of their slots. */
    private static final class View implements InventoryHolder {
        final UUID owner;
        final int slot;
        Inventory inventory;

        View(UUID owner, int slot) {
            this.owner = owner;
            this.slot = slot;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private final Plugin plugin;
    private final PlayerStore store;

    public BackpackListener(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    /** Saves and closes every open backpack (plugin shutdown). */
    public void shutdown() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (view(player) != null) {
                player.closeInventory();
            }
        }
    }

    private static @Nullable View view(Player player) {
        return player.getOpenInventory().getTopInventory().getHolder(false) instanceof View view ? view : null;
    }

    private void save(View view) {
        Backpacks.setContents(store, view.owner, view.slot, view.inventory.getContents());
    }

    // ---- opening ----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if ((event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)
                || event.getHand() == null) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItem(event.getHand());
        if (!CustomItem.BACKPACK.is(item)) {
            return;
        }
        boolean denied = event.useItemInHand() == Event.Result.DENY;
        event.setCancelled(true);
        if (denied || Bound.isOthers(item, player) || view(player) != null) {
            return;
        }
        if (Bound.owner(item) == null) {
            player.sendActionBar(Component.text("각인되지 않은 배낭이에요. 가챠에서 뽑은 배낭만 열 수 있어요.", NamedTextColor.RED));
            return;
        }
        if (!Backpacks.isCurrent(store, item)) {
            player.sendActionBar(Component.text("무효가 된 배낭이에요.", NamedTextColor.RED));
            return;
        }
        View view = new View(player.getUniqueId(), Backpacks.slot(item));
        view.inventory = Bukkit.createInventory(view, Backpacks.SIZE, Component.text(view.slot + "번 배낭"));
        view.inventory.setContents(Backpacks.contents(store, view.owner, view.slot));
        player.openInventory(view.inventory);
        player.playSound(OPEN_SOUND, Sound.Emitter.self());
    }

    // ---- while open -------------------------------------------------------------------

    private static boolean forbidden(@Nullable ItemStack item) {
        return item != null && !item.isEmpty()
                && (CustomItem.BACKPACK.is(item) || Tag.SHULKER_BOXES.isTagged(item.getType()));
    }

    /** Any click that would move a backpack or a shulker box is refused, wherever it starts or ends. */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof View view)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        boolean blocked = forbidden(event.getCurrentItem()) || forbidden(event.getCursor());
        if (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0) {
            blocked |= forbidden(player.getInventory().getItem(event.getHotbarButton()));
        }
        if (event.getClick() == ClickType.SWAP_OFFHAND) {
            blocked |= forbidden(player.getInventory().getItemInOffHand());
        }
        if (blocked) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("배낭이 열린 동안에는 배낭과 셜커 상자를 옮길 수 없어요.", NamedTextColor.YELLOW));
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> saveIfOpen(player, view));
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof View view)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (forbidden(event.getOldCursor())) {
            event.setCancelled(true);
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> saveIfOpen(player, view));
    }

    private void saveIfOpen(Player player, View view) {
        if (view(player) == view) {
            save(view);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof View view) {
            save(view);
            if (event.getPlayer() instanceof Player player) {
                player.playSound(CLOSE_SOUND, Sound.Emitter.self());
            }
        }
    }

    // ---- forced close -----------------------------------------------------------------

    private void forceClose(Player player) {
        if (view(player) != null) {
            player.closeInventory();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (view(event.getPlayer()) == null) {
            return;
        }
        // A backpack never leaves the hand while one is open; anything else dropped just closes it.
        if (forbidden(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
        Bukkit.getScheduler().runTask(plugin, () -> forceClose(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        forceClose(event.getEntity());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        forceClose(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        View view = view(event.getPlayer());
        if (view != null) {
            save(view);
            List.copyOf(view.inventory.getViewers()).forEach(viewer -> viewer.closeInventory());
        }
    }
}
