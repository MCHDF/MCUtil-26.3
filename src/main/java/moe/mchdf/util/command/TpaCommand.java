package moe.mchdf.util.command;

import moe.mchdf.util.Stealth;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * /tpa &lt;player&gt;: ask to teleport to a player.
 * /tpaccept (/수락) [player] and /tpdeny (/거절) [player]: answer the newest (or the named) request.
 * Players can be named by real name or by nickname (spaces allowed). Messages show nicknames.
 * Requests expire after 60 seconds. Hidden admins can't be found by non-OPs.
 */
public final class TpaCommand implements TabExecutor, Listener {

    private static final long EXPIRE_TICKS = 60 * 20L;

    private final Plugin plugin;
    /** target -> (requester -> request id), newest last. */
    private final Map<UUID, LinkedHashMap<UUID, Long>> requests = new HashMap<>();
    private long nextId;

    public TpaCommand(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        String name = String.join(" ", args).strip();
        switch (command.getName()) {
            case "tpa" -> request(player, label, name);
            case "tpaccept" -> answer(player, name, true);
            case "tpdeny" -> answer(player, name, false);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void request(Player requester, String label, String name) {
        if (name.isEmpty()) {
            error(requester, text("사용법: /" + label + " <이름 또는 닉네임>"));
            return;
        }
        List<Player> visible = Bukkit.getOnlinePlayers().stream()
                .filter(p -> Stealth.canSee(requester, p))
                .map(p -> (Player) p)
                .toList();
        Player target = NickCommand.findByNameOrNickname(name, visible);
        if (target == null) {
            error(requester, text("접속 중인 플레이어를 찾을 수 없습니다: " + name));
            return;
        }
        if (target.equals(requester)) {
            error(requester, text("자신에게는 요청할 수 없습니다."));
            return;
        }
        long id = ++nextId;
        LinkedHashMap<UUID, Long> pending = requests.computeIfAbsent(target.getUniqueId(), k -> new LinkedHashMap<>());
        pending.remove(requester.getUniqueId()); // re-requesting moves it to newest
        pending.put(requester.getUniqueId(), id);

        info(requester, target.displayName(), text(" 님에게 텔레포트 요청을 보냈습니다. (60초)"));
        target.sendMessage(Component.empty().color(NamedTextColor.GOLD)
                .append(requester.displayName())
                .append(text(" 님이 당신에게 텔레포트하려고 합니다. "))
                .append(button("[수락]", NamedTextColor.GREEN, "/tpaccept " + requester.getName()))
                .append(Component.space())
                .append(button("[거절]", NamedTextColor.RED, "/tpdeny " + requester.getName())));

        UUID requesterId = requester.getUniqueId();
        UUID targetId = target.getUniqueId();
        Component requesterName = requester.displayName();
        Component targetName = target.displayName();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (remove(targetId, requesterId, id)) {
                Player r = Bukkit.getPlayer(requesterId);
                Player t = Bukkit.getPlayer(targetId);
                if (r != null) info(r, targetName, text(" 님에게 보낸 텔레포트 요청이 만료되었습니다."));
                if (t != null) info(t, requesterName, text(" 님의 텔레포트 요청이 만료되었습니다."));
            }
        }, EXPIRE_TICKS);
    }

    private void answer(Player target, String name, boolean accept) {
        LinkedHashMap<UUID, Long> pending = requests.get(target.getUniqueId());
        if (pending == null || pending.isEmpty()) {
            error(target, text("받은 텔레포트 요청이 없습니다."));
            return;
        }
        UUID requesterId;
        if (!name.isEmpty()) {
            List<Player> requesters = pending.keySet().stream()
                    .map(Bukkit::getPlayer)
                    .filter(p -> p != null)
                    .toList();
            Player named = NickCommand.findByNameOrNickname(name, requesters);
            if (named == null) {
                error(target, text(name + " 님의 요청이 없습니다."));
                return;
            }
            requesterId = named.getUniqueId();
        } else {
            requesterId = new ArrayList<>(pending.keySet()).getLast();
        }
        pending.remove(requesterId);
        if (pending.isEmpty()) {
            requests.remove(target.getUniqueId());
        }

        Player requester = Bukkit.getPlayer(requesterId);
        if (requester == null) {
            error(target, text("요청한 플레이어가 접속 중이 아닙니다."));
            return;
        }
        if (!accept) {
            info(target, requester.displayName(), text(" 님의 요청을 거절했습니다."));
            error(requester, target.displayName(), text(" 님이 텔레포트 요청을 거절했습니다."));
            return;
        }
        info(target, requester.displayName(), text(" 님의 요청을 수락했습니다."));
        info(requester, target.displayName(), text(" 님에게 이동합니다."));
        requester.teleportAsync(target.getLocation());
    }

    private boolean remove(UUID targetId, UUID requesterId, long id) {
        LinkedHashMap<UUID, Long> pending = requests.get(targetId);
        if (pending == null || !Long.valueOf(id).equals(pending.get(requesterId))) {
            return false;
        }
        pending.remove(requesterId);
        if (pending.isEmpty()) {
            requests.remove(targetId);
        }
        return true;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        requests.remove(id);
        requests.values().forEach(pending -> pending.remove(id));
        requests.values().removeIf(Map::isEmpty);
    }

    private static Component button(String label, NamedTextColor color, String command) {
        return Component.text(label, color, TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(command)));
    }

    private static Component text(String text) {
        return Component.text(text);
    }

    private static void info(Player player, Component... parts) {
        player.sendMessage(Component.empty().color(NamedTextColor.GOLD).append(parts));
    }

    private static void error(Player player, Component... parts) {
        player.sendMessage(Component.empty().color(NamedTextColor.RED).append(parts));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (!(sender instanceof Player player) || args.length == 0) {
            return List.of();
        }
        // Nicknames may contain spaces, so match against everything typed so far.
        String typed = String.join(" ", args).toLowerCase(Locale.ROOT);
        List<String> names = new ArrayList<>();
        if (command.getName().equals("tpa")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!p.equals(player) && Stealth.canSee(player, p)) {
                    names.add(NickCommand.preferredName(p));
                }
            }
        } else {
            for (UUID id : requests.getOrDefault(player.getUniqueId(), new LinkedHashMap<>()).keySet()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    names.add(NickCommand.preferredName(p));
                }
            }
        }
        // Suggest only the part of the name for the word currently being typed.
        int wordStart = typed.lastIndexOf(' ') + 1;
        return names.stream()
                .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(typed))
                .map(n -> n.substring(Math.min(wordStart, n.length())))
                .toList();
    }
}
