package moe.mchdf.util.dungeon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Creative mode in the practice room: as long as it lasts, the inventory is the player's own and the rules of
 * {@link CoreInventory} rest. The dungeon's items stay where they are and work as before, but anything may be put in
 * their place. They were remembered when creative mode began, so that the dungeon inventory can be put back in order
 * when it ends: what the player took out is gone, and what they covered up is back.
 *
 * <p>In a real entry creative mode changes nothing.
 */
final class CoreCreative implements Listener {

    private static final int OFF_HAND = 40;

    private final DungeonManager manager;
    /** What each player in creative mode carried when it began, by slot. */
    private final Map<UUID, ItemStack[]> kept = new HashMap<>();

    CoreCreative(DungeonManager manager) {
        this.manager = manager;
    }

    /** Whether the player's inventory is their own right now. */
    boolean free(Player player) {
        return kept.containsKey(player.getUniqueId());
    }

    /** The player leaves the room: there is no dungeon inventory to put back any more. */
    void forget(Player player) {
        kept.remove(player.getUniqueId());
    }

    /** Runs last, when the change is certain; the player is still in the mode they are leaving. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        DungeonRun run = manager.run(player);
        PlayerState state = manager.state(player);
        if (run == null || !run.practice || state == null || !state.admitted) {
            return;
        }
        if (event.getNewGameMode() == GameMode.CREATIVE) {
            ItemStack[] items = player.getInventory().getContents();
            for (int slot = 0; slot < items.length; slot++) {
                items[slot] = items[slot] == null ? null : items[slot].clone();
            }
            if (kept.putIfAbsent(player.getUniqueId(), items) == null) {
                manager.info(player, "연습: 크리에이티브 동안은 인벤토리를 마음대로 쓸 수 있어요. 끝내면 꺼낸 아이템은 사라지고 던전 아이템이 돌아와요.");
            }
        } else {
            ItemStack[] before = kept.remove(player.getUniqueId());
            if (before != null) {
                putBack(player, before);
            }
        }
    }

    /**
     * Every slot as it was, but for what the practice menu has handed out meanwhile: consumables and a relic in
     * their own slots stay, and the weapon and the indicator are made anew from what the modules know.
     */
    private void putBack(Player player, ItemStack[] before) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < before.length; slot++) {
            if (slot == DungeonItems.WEAPON_SLOT) {
                inventory.setItem(slot, null);
            } else if (!belongs(slot, inventory.getItem(slot))) {
                inventory.setItem(slot, before[slot]);
            }
        }
        if (Services.weapons != null) {
            try {
                Services.weapons.reissue(player);
            } catch (RuntimeException e) {
                manager.report(Services.weapons, "reissue", e);
            }
        }
        manager.refreshIndicator(player);
    }

    private static boolean belongs(int slot, ItemStack item) {
        return slot == OFF_HAND ? RelicType.of(item) != null
                : CoreInventory.consumableSlot(slot) && DungeonItems.isConsumable(item);
    }

    // ---- blocks -------------------------------------------------------------------------

    /** Only the room itself is emptied when the player leaves: a block outside of it would stay for good. */
    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (event instanceof BlockMultiPlaceEvent many) {
            for (BlockState state : many.getReplacedBlockStates()) {
                keepInside(event.getPlayer(), state.getLocation(), event);
            }
        } else {
            keepInside(event.getPlayer(), event.getBlockPlaced().getLocation(), event);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPour(PlayerBucketEmptyEvent event) {
        keepInside(event.getPlayer(), event.getBlock().getLocation(), event);
    }

    private void keepInside(Player player, Location at, Cancellable event) {
        if (free(player) && !event.isCancelled() && manager.run(player).roomAt(at) == null) {
            event.setCancelled(true);
            manager.error(player, "연습: 방 밖에는 블록을 놓을 수 없어요. 나가도 지워지지 않고 남아요.");
        }
    }
}
