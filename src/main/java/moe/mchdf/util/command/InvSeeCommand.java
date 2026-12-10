package moe.mchdf.util.command;

import moe.mchdf.util.offline.OfflineInventoryManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;

/**
 * /isee (/인벤) &lt;player&gt; and /esee (/엔더) &lt;player&gt;
 * Online targets: opens their real inventory or ender chest, so every change is live.
 * Offline targets: opens their saved data, written back when the view is closed.
 */
public final class InvSeeCommand implements TabExecutor {

    public enum Kind {
        INVENTORY("인벤토리"),
        ENDER_CHEST("엔더상자");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    private final Kind kind;
    private final OfflineInventoryManager offline;

    public InvSeeCommand(Kind kind, OfflineInventoryManager offline) {
        this.kind = kind;
        this.offline = offline;
    }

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
        if (target != null) {
            if (kind == Kind.INVENTORY && target.equals(viewer)) {
                viewer.sendMessage("자신의 인벤토리는 열 수 없습니다.");
                return true;
            }
            viewer.openInventory(kind == Kind.INVENTORY ? target.getInventory() : target.getEnderChest());
            return true;
        }
        OfflinePlayer offlineTarget = Bukkit.getOfflinePlayerIfCached(args[0]);
        if (offlineTarget == null) {
            viewer.sendMessage("플레이어를 찾을 수 없습니다: " + args[0]);
            return true;
        }
        offline.open(viewer, offlineTarget, kind);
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
                .map(Player::getName)
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                .toList();
    }
}
