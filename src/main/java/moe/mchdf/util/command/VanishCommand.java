package moe.mchdf.util.command;

import moe.mchdf.util.Stealth;
import moe.mchdf.util.listener.OpStealthListener;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * /vanish (/v, /숨김): toggles whether this OP is hidden from non-OP players.
 * Non-OPs see a normal join message when the OP appears and a quit message when they hide again.
 */
public final class VanishCommand implements TabExecutor {

    private final OpStealthListener stealth;

    public VanishCommand(OpStealthListener stealth) {
        this.stealth = stealth;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        if (!player.isOp()) {
            player.sendMessage("OP만 사용할 수 있습니다.");
            return true;
        }
        boolean nowHidden = !Stealth.isHidden(player);
        Stealth.setRevealed(player, !nowHidden);
        stealth.syncVisibility();

        Component fake = Component.translatable(
                nowHidden ? "multiplayer.player.left" : "multiplayer.player.joined",
                NamedTextColor.YELLOW, player.displayName());
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.isOp()) {
                other.sendMessage(fake);
            }
        }
        player.sendMessage(nowHidden
                ? Component.text("숨김 켜짐: 일반 유저에게 보이지 않습니다.", NamedTextColor.GREEN)
                : Component.text("숨김 꺼짐: 일반 유저에게 보입니다.", NamedTextColor.YELLOW));
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
