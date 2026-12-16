package moe.mchdf.util.command;

import moe.mchdf.util.custom.CharmListener;
import moe.mchdf.util.custom.CustomItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Set;

/**
 * /charm (/부적): today's remaining immortal soul charm uses and the charms the player carries.
 * /charm 이펙트: turns charm effects on or off on the caller's own screen.
 */
public final class CharmCommand implements TabExecutor {

    private final CharmListener charms;

    public CharmCommand(CharmListener charms) {
        this.charms = charms;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        if (args.length > 0) {
            if (args[0].equals("이펙트") || args[0].equalsIgnoreCase("effect")) {
                boolean on = charms.toggleEffects(player);
                player.sendMessage(Component.text("부적 이펙트를 내 화면에서 " + (on ? "켰어요." : "껐어요."),
                        on ? NamedTextColor.GREEN : NamedTextColor.GRAY));
            } else {
                player.sendMessage(Component.text("사용법: /" + label + " [이펙트]", NamedTextColor.RED));
            }
            return true;
        }
        Set<CustomItem> carried = charms.carried(player);
        player.sendMessage(Component.text("━━ 내 부적", NamedTextColor.GOLD));
        boolean magnetOff = charms.magnetSwitchedOff(player);
        if (carried.isEmpty() && !magnetOff) {
            player.sendMessage(Component.text("  지닌 부적이 없어요.", NamedTextColor.GRAY));
        }
        for (CustomItem charm : carried) {
            Component line = Component.text("  ✦ " + charm.label, NamedTextColor.WHITE);
            if (charm == CustomItem.IMMORTAL_CHARM) {
                int left = charms.immortalLeft(player);
                line = line.append(Component.text(" · 오늘 " + left + "/" + charms.maxUses() + " 남음 (매일 06:00에 돌아와요)",
                        left > 0 ? NamedTextColor.AQUA : NamedTextColor.RED));
            } else {
                line = line.append(Component.text(" · 켜짐", NamedTextColor.GREEN));
            }
            player.sendMessage(line);
        }
        if (magnetOff) {
            player.sendMessage(Component.text("  ✦ " + CustomItem.MAGNET_CHARM.label, NamedTextColor.WHITE)
                    .append(Component.text(" · 꺼짐 (손에 들고 Shift+우클릭하면 켜져요)", NamedTextColor.GRAY)));
        }
        if (!carried.contains(CustomItem.IMMORTAL_CHARM)) {
            player.sendMessage(Component.text("  불멸의 영혼 부적이 있다면 오늘 " + charms.immortalLeft(player) + "/"
                    + charms.maxUses() + "번 발동할 수 있어요.", NamedTextColor.DARK_GRAY));
        }
        player.sendMessage(Component.text("  던전 안에서는 부적이 발동하지 않아요. 이펙트: "
                + (charms.effectsOn(player) ? "켜짐" : "꺼짐") + " (/" + label + " 이펙트)", NamedTextColor.DARK_GRAY));
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        return args.length == 1 && "이펙트".startsWith(args[0]) ? List.of("이펙트") : List.of();
    }
}
