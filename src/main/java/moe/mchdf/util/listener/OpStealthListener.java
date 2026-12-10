package moe.mchdf.util.listener;

import moe.mchdf.util.Stealth;
import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Hides OP players (unless they turned /vanish off) from non-OP players as far as the server can:
 * the player entity and tab list entry, join/quit/death/advancement messages,
 * server list ping, /list and tab completion.
 */
public final class OpStealthListener implements Listener {

    private static final Set<String> LIST_COMMANDS = Set.of("/list", "/minecraft:list");

    private final Plugin plugin;

    public OpStealthListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        if (Stealth.isHidden(event.getPlayer())) {
            event.joinMessage(null);
        }
        syncVisibility();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        if (Stealth.isHidden(event.getPlayer())) {
            event.quitMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        if (Stealth.isHidden(event.getPlayer())) {
            event.deathMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (Stealth.isHidden(event.getPlayer())) {
            event.message(null);
        }
    }

    /** Server list (multiplayer screen): player count and hover sample exclude OPs. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPing(PaperServerListPingEvent event) {
        Set<UUID> opIds = Bukkit.getOnlinePlayers().stream()
                .filter(Stealth::isHidden)
                .map(Player::getUniqueId)
                .collect(Collectors.toSet());
        if (opIds.isEmpty()) {
            return;
        }
        event.getListedPlayers().removeIf(info -> opIds.contains(info.id()));
        event.setNumPlayers(Math.max(0, event.getNumPlayers() - opIds.size()));
    }

    /** Replaces vanilla /list for non-OPs with a version that leaves OPs out. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onListCommand(PlayerCommandPreprocessEvent event) {
        Player sender = event.getPlayer();
        if (sender.isOp()) {
            return;
        }
        String[] parts = event.getMessage().trim().split("\\s+");
        if (!LIST_COMMANDS.contains(parts[0].toLowerCase(Locale.ROOT))) {
            return;
        }
        event.setCancelled(true);

        boolean withUuids = parts.length > 1 && parts[1].equalsIgnoreCase("uuids");
        List<Player> visible = Bukkit.getOnlinePlayers().stream()
                .filter(p -> !Stealth.isHidden(p))
                .collect(Collectors.toList());
        String names = visible.stream()
                .map(p -> withUuids ? p.getName() + " (" + p.getUniqueId() + ")" : p.getName())
                .collect(Collectors.joining(", "));
        sender.sendMessage("There are " + visible.size() + " of a max of "
                + Bukkit.getMaxPlayers() + " players online: " + names);
    }

    /** Removes OP names from server-side tab completion for non-OPs. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTabComplete(TabCompleteEvent event) {
        CommandSender sender = event.getSender();
        if (!(sender instanceof Player) || sender.isOp()) {
            return;
        }
        Set<String> opNames = Bukkit.getOnlinePlayers().stream()
                .filter(Stealth::isHidden)
                .map(p -> p.getName().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (opNames.isEmpty()) {
            return;
        }
        List<String> filtered = event.getCompletions().stream()
                .filter(c -> !opNames.contains(c.toLowerCase(Locale.ROOT)))
                .collect(Collectors.toList());
        event.setCompletions(filtered);
    }

    /**
     * Makes every online player's view match the rule:
     * a target is visible to a viewer unless the target is a hidden OP and the viewer is not OP.
     * Hiding removes the target from the world, the tab list and the client's own
     * player-name suggestions. Called on join and periodically, so /op and /deop
     * take effect without relogging.
     */
    public void syncVisibility() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            for (Player target : Bukkit.getOnlinePlayers()) {
                if (viewer == target) {
                    continue;
                }
                boolean shouldSee = Stealth.canSee(viewer, target);
                if (shouldSee != viewer.canSee(target)) {
                    if (shouldSee) {
                        viewer.showPlayer(plugin, target);
                    } else {
                        viewer.hidePlayer(plugin, target);
                    }
                }
            }
        }
    }
}
