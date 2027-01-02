package moe.mchdf.util.dungeon;

import com.destroystokyo.paper.event.player.PlayerSetSpawnEvent;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockReceiveGameEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.SculkBloomEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.world.PortalCreateEvent;

/**
 * Keeps the decoration of the rooms ({@link FloorTheme}) decoration: its fires, lava and thorns hurt nobody, and
 * its blocks stay as they were put up, whatever would run, burn, grow, fall or listen. (Rooms are built and changed
 * without block updates, so what stands without support stays as well.) What a boss does with fire is its own
 * damage, not a block's, and is untouched. Nor does anything built in a room reach beyond it: pistons, portals and
 * beds do nothing.
 */
final class CoreDecor implements Listener {

    /** Fire, a campfire, lava, magma, a cactus or a bush: never an attack here, only where somebody stands. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity) || !inside(event.getEntity())) {
            return;
        }
        switch (event.getCause()) {
            case FIRE, CAMPFIRE, LAVA, HOT_FLOOR, CONTACT -> event.setCancelled(true);
            default -> {
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCombust(EntityCombustByBlockEvent event) {
        if (inside(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        keep(event.getBlock(), event);
    }

    /** Sand that would fall, a pot an arrow would break. */
    @EventHandler(ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent event) {
        keep(event.getBlock(), event);
    }

    /** Sculk that would shriek at every step, or bloom where a mob dies. */
    @EventHandler(ignoreCancelled = true)
    public void onListen(BlockReceiveGameEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBloom(SculkBloomEvent event) {
        keep(event.getBlock(), event);
    }

    /** A piston could push blocks out of the room, where nothing clears them away. */
    @EventHandler(ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent event) {
        keep(event.getBlock(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent event) {
        keep(event.getBlock(), event);
    }

    // ---- what a creative player could build ------------------------------------

    /**
     * No portal leads out of the dungeon. The teleport itself is refused anyway, but by then the game has built a
     * portal at the other end, in the real nether. Listeners of the teleport event do not get this one.
     */
    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        if (Dungeons.isDungeonWorld(event.getFrom().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(EntityPortalEvent event) {
        if (inside(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortalLit(PortalCreateEvent event) {
        if (Dungeons.isDungeonWorld(event.getWorld())) {
            event.setCancelled(true);
        }
    }

    /** A bed in a room must not take the place of the player's own: the room is gone when they leave. */
    @EventHandler(ignoreCancelled = true)
    public void onSetSpawn(PlayerSetSpawnEvent event) {
        if (inside(event.getPlayer()) && (event.getCause() == PlayerSetSpawnEvent.Cause.BED
                || event.getCause() == PlayerSetSpawnEvent.Cause.RESPAWN_ANCHOR)) {
            event.setCancelled(true);
        }
    }

    private static boolean inside(Entity entity) {
        return Dungeons.isDungeonWorld(entity.getWorld());
    }

    private static void keep(Block block, Cancellable event) {
        if (Dungeons.isDungeonWorld(block.getWorld())) {
            event.setCancelled(true);
        }
    }
}
