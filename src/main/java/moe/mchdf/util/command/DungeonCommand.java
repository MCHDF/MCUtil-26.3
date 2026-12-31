package moe.mchdf.util.command;

import moe.mchdf.util.Stealth;
import moe.mchdf.util.dungeon.DungeonManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /dungeon (/던전): 입장 (start a run for the party, or alone), 초대 &lt;플레이어&gt; · 수락 · 거절 · 탈퇴 · 파티
 * (the party of up to three), 포기 (give up the run in progress).
 * Admins: 현황 (runs in progress), 연습 (the practice room, or its menu when already inside).
 */
public final class DungeonCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("입장", "초대", "수락", "거절", "탈퇴", "파티", "스탯", "포기");
    private static final List<String> ADMIN_SUBS = List.of("현황", "연습");

    private final DungeonManager dungeons;

    public DungeonCommand(DungeonManager dungeons) {
        this.dungeons = dungeons;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        boolean admin = player.hasPermission(DungeonManager.ADMIN_PERMISSION);
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "입장", "enter" -> dungeons.enter(player);
            case "초대", "invite" -> {
                Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
                // A hidden admin can't be found by name any more than anywhere else.
                if (target == null || !Stealth.canSee(player, target)) {
                    player.sendMessage(Component.text("사용법: /" + label + " 초대 <접속 중인 플레이어>", NamedTextColor.RED));
                } else {
                    dungeons.invite(player, target);
                }
            }
            case "수락", "accept" -> dungeons.accept(player);
            case "거절", "deny" -> dungeons.deny(player);
            case "탈퇴", "leave" -> dungeons.leaveParty(player);
            case "파티", "party" -> dungeons.partyInfo(player);
            case "스탯", "stats" -> dungeons.showStats(player);
            case "포기", "giveup" -> {
                // "확인" is what the chat question of a downed player (who can't click in a window) runs.
                if (args.length > 1 && args[1].equals("확인")) {
                    dungeons.giveUp(player);
                } else {
                    dungeons.openGiveUp(player);
                }
            }
            case "연습", "practice" -> {
                if (admin) {
                    dungeons.enterPractice(player);
                } else {
                    usage(player, label, false);
                }
            }
            case "현황", "status" -> {
                if (admin) {
                    List<String> lines = dungeons.describeRuns();
                    player.sendMessage(Component.text(lines.isEmpty() ? "진행 중인 던전이 없습니다." : "진행 중인 던전:",
                            NamedTextColor.GOLD));
                    lines.forEach(line -> player.sendMessage(Component.text("  " + line, NamedTextColor.GRAY)));
                } else {
                    usage(player, label, false);
                }
            }
            default -> usage(player, label, admin);
        }
        return true;
    }

    private static void usage(Player player, String label, boolean admin) {
        player.sendMessage(Component.text("사용법: /" + label + " <입장|초대 <플레이어>|수락|거절|탈퇴|파티|포기>", NamedTextColor.RED));
        player.sendMessage(Component.text("혼자 또는 2~4명 파티로 입장해요. 파티장이 /" + label + " 입장을 입력하면 시작해요.",
                NamedTextColor.GRAY));
        if (admin) {
            player.sendMessage(Component.text("관리: /" + label + " 현황, /" + label + " 연습 (연습방 입장 · 안에서는 연습 메뉴)",
                    NamedTextColor.GRAY));
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        boolean admin = sender.hasPermission(DungeonManager.ADMIN_PERMISSION);
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(SUBS);
            if (admin) {
                options.addAll(ADMIN_SUBS);
            }
        } else if (args.length == 2 && args[0].equals("초대") && sender instanceof Player player) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!online.equals(player) && Stealth.canSee(player, online)) {
                    options.add(online.getName());
                }
            }
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
