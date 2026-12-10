package moe.mchdf.util.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;

/**
 * /isee (/인벤) &lt;player&gt;
 * Opens the target's real inventory, so every change on either side is live.
 */
public final class InvSeeCommand implements TabExecutor, Listener {

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player viewer)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        if (args.length != 1) {
            viewer.sendMessage("사용법: /" + label + " <플레이어>");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            viewer.sendMessage("접속 중인 플레이어를 찾을 수 없습니다: " + args[0]);
            return true;
        }
        if (target.equals(viewer)) {
            viewer.sendMessage("자신의 인벤토리는 열 수 없습니다.");
            return true;
        }
        viewer.openInventory(target.getInventory());
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return Bukkit.getOnlinePlayers().stream()
                .filter(p -> !p.equals(sender))
                .map(Player::getName)
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                .toList();
    }

    /**
     * When the target leaves, their data is saved to disk. Close any views of their
     * inventory so edits after that point can't be lost or duplicate items.
     */
    @EventHandler
    public void onTargetQuit(PlayerQuitEvent event) {
        Player quitting = event.getPlayer();
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(quitting)) {
                continue;
            }
            InventoryHolder holder = viewer.getOpenInventory().getTopInventory().getHolder();
            if (holder instanceof Player p && p.getUniqueId().equals(quitting.getUniqueId())) {
                viewer.closeInventory();
            }
        }
    }
}
