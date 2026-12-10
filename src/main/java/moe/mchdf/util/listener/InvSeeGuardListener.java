package moe.mchdf.util.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;

/**
 * When a player leaves, their data is saved to disk. Close any live /isee or /esee
 * views of their inventory so edits after that point can't be lost or duplicate items.
 */
public final class InvSeeGuardListener implements Listener {

    @EventHandler
    public void onTargetQuit(PlayerQuitEvent event) {
        Player quitting = event.getPlayer();
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(quitting)) {
                continue;
            }
            Inventory top = viewer.getOpenInventory().getTopInventory();
            if (top.equals(quitting.getInventory()) || top.equals(quitting.getEnderChest())) {
                viewer.closeInventory();
            }
        }
    }
}
