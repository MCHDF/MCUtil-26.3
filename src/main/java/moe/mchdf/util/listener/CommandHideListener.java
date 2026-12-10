package moe.mchdf.util.listener;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.util.Locale;

/**
 * Non-OPs never see commands they aren't allowed to use: they're removed from the
 * client's command list (no tab completion, no syntax hints), and running one answers
 * with the vanilla "unknown command" error instead of a permission message.
 */
public final class CommandHideListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandSend(PlayerCommandSendEvent event) {
        Player player = event.getPlayer();
        if (player.isOp()) {
            return;
        }
        event.getCommands().removeIf(label -> isForbidden(player, label));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (player.isOp()) {
            return;
        }
        String message = event.getMessage();
        String label = message.substring(1).split(" ", 2)[0];
        if (!label.isEmpty() && isForbidden(player, label)) {
            event.setCancelled(true);
            player.sendMessage(Component.translatable("command.unknown.command", NamedTextColor.RED));
        }
    }

    /** True if the command exists and the player lacks permission for it. */
    private static boolean isForbidden(Player player, String label) {
        Command command = Bukkit.getCommandMap().getCommand(label.toLowerCase(Locale.ROOT));
        return command != null && !command.testPermissionSilent(player);
    }
}
