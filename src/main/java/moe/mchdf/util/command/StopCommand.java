package moe.mchdf.util.command;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * /stop (/종료) [메시지]: replaces the vanilla /stop. Every player is disconnected with the message on their
 * screen, then the server stops. The message supports MiniMessage colors (e.g. &lt;red&gt;점검&lt;/red&gt;,
 * &lt;newline&gt;). A /restart countdown in progress is cancelled, and no restart flag is left,
 * so start.sh does not bring the server back.
 */
public final class StopCommand implements TabExecutor {

    private static final Component DEFAULT_MESSAGE = Component.text("잠시 후 다시 접속해 주세요.", NamedTextColor.WHITE);

    private final RestartCommand restart;

    public StopCommand(RestartCommand restart) {
        this.restart = restart;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player player && !player.isOp()) {
            player.sendMessage("OP만 사용할 수 있습니다.");
            return true;
        }
        Component message = args.length == 0
                ? DEFAULT_MESSAGE
                : MiniMessage.miniMessage().deserialize(String.join(" ", args));
        Component screen = Component.text("서버가 종료되었습니다", NamedTextColor.GOLD, TextDecoration.BOLD)
                .appendNewline()
                .appendNewline()
                .append(message.colorIfAbsent(NamedTextColor.WHITE));

        Bukkit.getConsoleSender().sendMessage(Component.text(sender.getName() + " 님이 서버를 종료합니다: "
                + PlainTextComponentSerializer.plainText().serialize(message)));
        restart.stop();
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.kick(screen);
        }
        Bukkit.shutdown();
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
