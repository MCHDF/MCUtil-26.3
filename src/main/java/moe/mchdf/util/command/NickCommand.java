package moe.mchdf.util.command;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /nick (/닉네임) &lt;player&gt; &lt;nickname...&gt; sets a nickname; /nick &lt;player&gt; 해제 removes it.
 * The nickname supports MiniMessage colors (e.g. &lt;red&gt;철수) and is shown in chat,
 * join/quit/death messages and the tab list. It is stored on the player, so it survives restarts.
 */
public final class NickCommand implements TabExecutor, Listener {

    private static final NamespacedKey NICK = new NamespacedKey("mcutil", "nickname");
    private static final List<String> RESET_WORDS = List.of("해제", "reset", "off");
    private static final int MAX_VISIBLE_LENGTH = 16;

    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Component.text("사용법: /" + label + " <플레이어> <닉네임> 또는 /" + label
                    + " <플레이어> 해제", NamedTextColor.RED));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            sender.sendMessage(Component.text("접속 중인 플레이어를 찾을 수 없습니다: " + args[0], NamedTextColor.RED));
            return true;
        }

        if (args.length == 2 && RESET_WORDS.contains(args[1].toLowerCase(Locale.ROOT))) {
            target.getPersistentDataContainer().remove(NICK);
            apply(target);
            sender.sendMessage(Component.text(target.getName() + "의 닉네임을 해제했습니다.", NamedTextColor.GREEN));
            if (!target.equals(sender)) {
                target.sendMessage(Component.text("닉네임이 원래 이름으로 돌아왔습니다.", NamedTextColor.YELLOW));
            }
            return true;
        }

        String raw = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        Component nick;
        try {
            nick = miniMessage.deserialize(raw);
        } catch (Exception e) {
            sender.sendMessage(Component.text("닉네임 형식이 올바르지 않습니다.", NamedTextColor.RED));
            return true;
        }
        String plain = PlainTextComponentSerializer.plainText().serialize(nick).strip();
        if (plain.isEmpty() || plain.length() > MAX_VISIBLE_LENGTH) {
            sender.sendMessage(Component.text("닉네임은 1~" + MAX_VISIBLE_LENGTH + "자여야 합니다.", NamedTextColor.RED));
            return true;
        }

        target.getPersistentDataContainer().set(NICK, PersistentDataType.STRING, raw);
        apply(target);
        sender.sendMessage(Component.text(target.getName() + "의 닉네임을 ", NamedTextColor.GREEN)
                .append(nick)
                .append(Component.text("(으)로 바꿨습니다.", NamedTextColor.GREEN)));
        if (!target.equals(sender)) {
            target.sendMessage(Component.text("닉네임이 ", NamedTextColor.YELLOW)
                    .append(nick)
                    .append(Component.text("(으)로 변경되었습니다.", NamedTextColor.YELLOW)));
        }
        return true;
    }

    /** The nickname as plain text (no colors), or {@code null} if the player has none. */
    public static String plainNickname(Player player) {
        String raw = player.getPersistentDataContainer().get(NICK, PersistentDataType.STRING);
        if (raw == null) {
            return null;
        }
        return PlainTextComponentSerializer.plainText().serialize(MiniMessage.miniMessage().deserialize(raw)).strip();
    }

    /** What other players should type to refer to this player: the nickname if set, else the real name. */
    public static String preferredName(Player player) {
        String nick = plainNickname(player);
        return nick != null ? nick : player.getName();
    }

    /**
     * Finds a player by exact real name first, then by nickname (case-insensitive), among the given
     * candidates. Returns {@code null} if nobody matches or the nickname is shared by several players.
     */
    public static Player findByNameOrNickname(String input, Iterable<? extends Player> candidates) {
        String wanted = input.strip();
        for (Player player : candidates) {
            if (player.getName().equalsIgnoreCase(wanted)) {
                return player;
            }
        }
        Player match = null;
        for (Player player : candidates) {
            String nick = plainNickname(player);
            if (nick != null && nick.equalsIgnoreCase(wanted)) {
                if (match != null) {
                    return null; // ambiguous
                }
                match = player;
            }
        }
        return match;
    }

    /** Applies the stored nickname (or the real name if none) to chat and the tab list. */
    private void apply(Player player) {
        String raw = player.getPersistentDataContainer().get(NICK, PersistentDataType.STRING);
        Component name = raw == null ? null : miniMessage.deserialize(raw);
        player.displayName(name);
        player.playerListName(name);
    }

    // LOWEST so the OP stealth listener (HIGHEST) can still remove the message afterwards.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        apply(player);
        // The join message was built before this event with the real name; rebuild it.
        if (event.joinMessage() != null && player.getPersistentDataContainer().has(NICK)) {
            event.joinMessage(Component.translatable("multiplayer.player.joined",
                    NamedTextColor.YELLOW, player.displayName()));
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .toList();
        }
        if (args.length == 2) {
            return List.of("해제");
        }
        return List.of();
    }
}
