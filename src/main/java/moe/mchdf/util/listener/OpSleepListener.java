package moe.mchdf.util.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Leaves OPs out of the sleep count, so the night is skipped once the non-OP players
 * are in bed. The flag is not saved by the server, so it is set on join and re-synced
 * periodically to follow /op and /deop.
 */
public final class OpSleepListener implements Listener {

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        apply(event.getPlayer());
    }

    public void syncAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            apply(player);
        }
    }

    /** Restores vanilla behaviour, e.g. when the plugin is disabled. */
    public void resetAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.setSleepingIgnored(false);
        }
    }

    private static void apply(Player player) {
        boolean ignored = player.isOp();
        if (player.isSleepingIgnored() != ignored) {
            player.setSleepingIgnored(ignored);
        }
    }
}
