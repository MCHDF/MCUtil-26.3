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
 * Admins: 템플릿 틀 (build a blank room shell here), 템플릿 미리보기 &lt;종류&gt; [이름|층] (build a saved
 * template or the built-in room here, markers kept, to edit and save again), 템플릿 치우기 [전부] (put back what a shell or preview overwrote), 템플릿 저장 &lt;종류&gt; &lt;이름&gt; [층|전체] (save the room
 * around you, for some floors of a run or all), 템플릿 목록 [종류], 템플릿 삭제 &lt;종류&gt; &lt;이름&gt;, 현황 (runs in progress), 템플릿 도구 (the workshop's template item again),
 * 연습 (the practice room, or its menu when already inside).
 */
public final class DungeonCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("입장", "초대", "수락", "거절", "탈퇴", "파티", "스탯", "포기");
    private static final List<String> ADMIN_SUBS = List.of("템플릿", "현황", "연습");
    private static final List<String> TEMPLATE_SUBS = List.of("틀", "미리보기", "치우기", "저장", "목록", "삭제", "도구");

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
            case "템플릿", "template" -> {
                if (admin) {
                    template(player, label, args);
                } else {
                    usage(player, label, false);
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
            player.sendMessage(Component.text("관리: /" + label + " 템플릿 <틀|미리보기 <종류> [이름|층]|치우기 [전부]|저장 <종류> <이름> [층|전체]|목록 [종류]|삭제 <종류> <이름>|도구>, /"
                    + label + " 현황, /" + label + " 연습 (연습방 입장 · 안에서는 연습 메뉴)", NamedTextColor.GRAY));
        }
    }

    private void template(Player player, String label, String[] args) {
        String action = args.length > 1 ? args[1] : "";
        switch (action) {
            case "틀", "shell" -> dungeons.buildShell(player);
            case "도구", "tool" -> dungeons.giveTemplateTool(player);
            case "저장", "save" -> {
                if (args.length < 4) {
                    player.sendMessage(Component.text("사용법: /" + label + " 템플릿 저장 <"
                            + String.join("|", dungeons.roomTypeWords()) + "> <이름> [층|전체] (방 가운데 바닥에 서서 · 층은 3 또는 3-4)",
                            NamedTextColor.RED));
                } else {
                    dungeons.saveTemplate(player, args[2], args[3], args.length > 4 ? args[4] : null);
                }
            }
            case "미리보기", "preview" -> {
                if (args.length < 3) {
                    player.sendMessage(Component.text("사용법: /" + label + " 템플릿 미리보기 <"
                            + String.join("|", dungeons.roomTypeWords()) + "> [이름|층(1~4)] (지을 자리 가운데에 서서)",
                            NamedTextColor.RED));
                } else if (args.length > 3 && args[3].matches("[1-4]")) {
                    // A bare number is a floor look of the built-in room, not a template name.
                    dungeons.previewTemplate(player, args[2], null, Integer.parseInt(args[3]));
                } else {
                    dungeons.previewTemplate(player, args[2], args.length > 3 ? args[3] : null, 1);
                }
            }
            case "치우기", "clear" -> dungeons.clearPreview(player, args.length > 2 && args[2].equals("전부"));
            case "목록", "list" -> {
                for (String type : dungeons.roomTypeWords()) {
                    if (args.length > 2 && !args[2].equals(type)) {
                        continue;
                    }
                    List<String> names = dungeons.templateLabels(type);
                    player.sendMessage(Component.text(type + " (" + names.size() + "): ", NamedTextColor.GOLD)
                            .append(Component.text(names.isEmpty() ? "없음 · 기본 방 사용" : String.join(", ", names),
                                    NamedTextColor.GRAY)));
                }
            }
            case "삭제", "delete" -> {
                if (args.length < 4 || !dungeons.deleteTemplate(args[2], args[3])) {
                    player.sendMessage(Component.text("사용법: /" + label + " 템플릿 삭제 <종류> <이름> (목록에 있는 이름)",
                            NamedTextColor.RED));
                } else {
                    player.sendMessage(Component.text("템플릿 '" + args[3] + "'을(를) 삭제했습니다.", NamedTextColor.GREEN));
                }
            }
            default -> usage(player, label, true);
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
        } else if (admin && args[0].equals("템플릿")) {
            if (args.length == 2) {
                options.addAll(TEMPLATE_SUBS);
            } else if (args.length == 3 && args[1].equals("치우기")) {
                options.add("전부");
            } else if (args.length == 3 && !args[1].equals("틀")) {
                options.addAll(dungeons.roomTypeWords());
            } else if (args.length == 4 && (args[1].equals("삭제") || args[1].equals("미리보기"))) {
                options.addAll(dungeons.templateNames(args[2]));
            } else if (args.length == 5 && args[1].equals("저장")) {
                options.addAll(List.of("전체", "1", "2", "3", "4", "5"));
            }
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
