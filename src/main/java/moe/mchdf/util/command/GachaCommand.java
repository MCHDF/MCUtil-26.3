package moe.mchdf.util.command;

import moe.mchdf.util.custom.Backpacks;
import moe.mchdf.util.custom.CustomItem;
import moe.mchdf.util.gacha.GachaManager;
import moe.mchdf.util.gacha.GachaPool;
import moe.mchdf.util.gacha.Prize;
import moe.mchdf.util.gacha.Tier;
import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /gacha (/가챠) [info [일반|상위]]: the odds, and how far the player is from a certain legendary and mythic.
 * /가챠 기록 [쪽]: the player's own pull record.
 * Admins: register &lt;일반|상위&gt; / unregister (the vault being looked at), key &lt;일반|상위&gt; [수량],
 * item &lt;id&gt; [수량] (a custom item, bound to the admin), 지급 &lt;닉네임|전원&gt; &lt;일반|상위&gt; &lt;개수&gt;
 * (event keys, recorded), 기록 &lt;닉네임&gt; [쪽], simulate &lt;일반|상위&gt; [횟수].
 */
public final class GachaCommand implements TabExecutor {

    /** The players' probability table page (Notion). */
    private static final String TABLE_URL = "https://mchdf.notion.site/gacha-pool";
    private static final List<String> ADMIN_SUBS = List.of("register", "unregister", "key", "item", "지급", "simulate", "귀속", "보유");
    private static final List<String> POOL_WORDS = List.of("일반", "상위");
    private static final int RECORDS_PER_PAGE = 8;

    private final GachaManager gacha;
    private final PlayerStore store;

    public GachaCommand(GachaManager gacha, PlayerStore store) {
        this.gacha = gacha;
        this.store = store;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        String sub = args.length == 0 ? "info" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission(GachaManager.ADMIN_PERMISSION);
        // These work from the console too.
        if (admin && (sub.equals("simulate") || sub.equals("시뮬레이션"))) {
            simulate(sender, label, args);
            return true;
        }
        if (admin && (sub.equals("지급") || sub.equals("grant"))) {
            grant(sender, label, args);
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다. (콘솔은 simulate와 지급만 쓸 수 있습니다)");
            return true;
        }
        switch (sub) {
            case "info", "확률" -> info(player, args.length > 1 ? GachaPool.byWord(args[1]) : null);
            case "기록", "record", "log" -> records(player, args, admin);
            case "register", "등록" -> {
                if (admin) {
                    register(player, label, args);
                } else {
                    usage(player, label, false);
                }
            }
            case "unregister", "해제" -> {
                if (admin) {
                    unregister(player);
                } else {
                    usage(player, label, false);
                }
            }
            case "key", "열쇠" -> {
                if (admin) {
                    giveKey(player, label, args);
                } else {
                    usage(player, label, false);
                }
            }
            case "item", "아이템" -> {
                if (admin) {
                    giveItem(player, label, args);
                } else {
                    usage(player, label, false);
                }
            }
            case "귀속", "bind" -> {
                if (admin) {
                    rebind(player, label, args);
                } else {
                    usage(player, label, false);
                }
            }
            case "보유", "owned" -> {
                if (admin) {
                    owned(player, label, args);
                } else {
                    usage(player, label, false);
                }
            }
            default -> usage(player, label, admin);
        }
        return true;
    }

    private static void usage(Player player, String label, boolean admin) {
        player.sendMessage(Component.text("사용법: /" + label + " info [일반|상위], /" + label + " 기록 [쪽]", NamedTextColor.RED));
        if (admin) {
            player.sendMessage(Component.text("관리: /" + label + " register <일반|상위>, /" + label + " unregister, /"
                    + label + " key <일반|상위> [수량], /" + label + " item <아이템> [수량], /" + label
                    + " 지급 <닉네임|전원> <일반|상위> <개수>, /" + label + " 기록 <닉네임> [쪽], /" + label
                    + " simulate <일반|상위> [횟수], /" + label + " 귀속 <해제|닉네임>, /" + label
                    + " 보유 <닉네임> [삭제 <아이템|전체>]", NamedTextColor.GRAY));
        }
    }

    /**
     * /가챠 보유 <닉네임> [삭제 <아이템|전체>]: the record of persistent items a player holds, which decides when
     * a pull is a duplicate (turned into shards). Without 삭제 it lists the record with a delete button per line;
     * 삭제 takes one item's record, or all of them, off the player, online or not. Logged.
     */
    private void owned(Player admin, String label, String[] args) {
        if (args.length < 2) {
            admin.sendMessage(Component.text("사용법: /" + label + " 보유 <닉네임> [삭제 <아이템|전체>]", NamedTextColor.RED));
            return;
        }
        Player online = Bukkit.getPlayerExact(args[1]);
        OfflinePlayer target = online != null ? online : Bukkit.getOfflinePlayerIfCached(args[1]);
        if (target == null || target.getName() == null) {
            admin.sendMessage(Component.text("그런 플레이어를 찾지 못했어요: " + args[1], NamedTextColor.RED));
            return;
        }
        UUID id = target.getUniqueId();
        String name = target.getName();
        if (args.length >= 4 && (args[2].equals("삭제") || args[2].equalsIgnoreCase("delete"))) {
            List<CustomItem> items = new ArrayList<>();
            if (args[3].equals("전체") || args[3].equalsIgnoreCase("all")) {
                for (CustomItem item : CustomItem.values()) {
                    if (store.owned(id, item) > 0) {
                        items.add(item);
                    }
                }
            } else {
                CustomItem item = Arrays.stream(CustomItem.values()).filter(i -> i.id.equals(args[3])).findFirst().orElse(null);
                if (item == null || store.owned(id, item) <= 0) {
                    admin.sendMessage(Component.text(name + "님에게 그 아이템의 보유 기록이 없어요: " + args[3], NamedTextColor.RED));
                    return;
                }
                items.add(item);
            }
            if (items.isEmpty()) {
                admin.sendMessage(Component.text(name + "님은 지울 보유 기록이 없어요.", NamedTextColor.GRAY));
                return;
            }
            for (CustomItem item : items) {
                int count = store.owned(id, item);
                store.setOwned(id, item, 0);
                Bukkit.getLogger().info("[util] " + admin.getName() + " cleared the owned record of " + item.id
                        + " (" + count + ") from " + name);
            }
            admin.sendMessage(Component.text(name + "님의 보유 기록 " + items.size() + "종을 지웠어요. 이제 그 아이템을 뽑으면 중복이 아니에요.",
                    NamedTextColor.GREEN));
            return;
        }
        admin.sendMessage(Component.text("━━ " + name + "님의 보유 기록 (중복 판정용) ━━", NamedTextColor.GOLD));
        int shown = 0;
        for (CustomItem item : CustomItem.values()) {
            int count = store.owned(id, item);
            if (count <= 0) {
                continue;
            }
            shown++;
            String delete = "/" + label + " 보유 " + name + " 삭제 " + item.id;
            admin.sendMessage(Component.text(" " + item.label + " ×" + count, NamedTextColor.WHITE)
                    .append(Component.text(" (" + item.id + ") ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("[삭제]", NamedTextColor.RED)
                            .clickEvent(ClickEvent.suggestCommand(delete))
                            .hoverEvent(HoverEvent.showText(Component.text("클릭하면 명령이 입력돼요. 엔터로 실행", NamedTextColor.GRAY)))));
        }
        if (shown == 0) {
            admin.sendMessage(Component.text(" 보유 기록이 없어요.", NamedTextColor.GRAY));
        } else {
            admin.sendMessage(Component.text(" [전부 삭제]", NamedTextColor.RED)
                    .clickEvent(ClickEvent.suggestCommand("/" + label + " 보유 " + name + " 삭제 전체"))
                    .hoverEvent(HoverEvent.showText(Component.text("클릭하면 명령이 입력돼요. 엔터로 실행", NamedTextColor.GRAY))));
        }
    }

    // ---- binding (admins) ------------------------------------------------------------

    /**
     * /가챠 귀속 해제|<닉네임>: resets the binding of the plugin item in the admin's main hand (the whole stack):
     * "해제" takes it off so the item belongs to anyone, a name binds it to that player instead. An item in
     * someone else's inventory is taken out with /isee first.
     */
    private void rebind(Player player, String label, String[] args) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (args.length < 2) {
            player.sendMessage(Component.text("사용법: /" + label + " 귀속 <해제|닉네임> (손에 든 가챠 아이템·인장·조각에 써요)",
                    NamedTextColor.RED));
            return;
        }
        if (CustomItem.of(item) == null) {
            player.sendMessage(Component.text("손에 가챠 아이템·인장·조각을 들고 써 주세요.", NamedTextColor.RED));
            return;
        }
        UUID before = moe.mchdf.util.custom.Bound.owner(item);
        String name = item.getAmount() > 1 ? item.getAmount() + "개" : "1개";
        if (args[1].equals("해제") || args[1].equalsIgnoreCase("clear")) {
            if (before == null) {
                player.sendMessage(Component.text("이 아이템은 귀속되어 있지 않아요.", NamedTextColor.GRAY));
                return;
            }
            moe.mchdf.util.custom.Bound.unbind(item);
            player.getInventory().setItemInMainHand(item);
            player.sendMessage(Component.text("손에 든 아이템 " + name + "의 귀속을 풀었어요. 이제 누구나 가질 수 있어요.",
                    NamedTextColor.GREEN));
            Bukkit.getLogger().info("[util] " + player.getName() + " unbound " + item.getAmount() + "x "
                    + CustomItem.of(item).id + " (was " + before + ")");
            return;
        }
        Player online = Bukkit.getPlayerExact(args[1]);
        OfflinePlayer target = online != null ? online : Bukkit.getOfflinePlayerIfCached(args[1]);
        if (target == null || target.getName() == null) {
            player.sendMessage(Component.text("그런 플레이어를 찾지 못했어요: " + args[1], NamedTextColor.RED));
            return;
        }
        moe.mchdf.util.custom.Bound.bind(item, target.getUniqueId(), target.getName());
        player.getInventory().setItemInMainHand(item);
        player.sendMessage(Component.text("손에 든 아이템 " + name + "를 " + target.getName() + "님에게 귀속했어요.",
                NamedTextColor.GREEN));
        Bukkit.getLogger().info("[util] " + player.getName() + " bound " + item.getAmount() + "x "
                + CustomItem.of(item).id + " to " + target.getName() + " (was " + before + ")");
    }

    // ---- info ------------------------------------------------------------------------

    private void info(Player player, GachaPool only) {
        for (GachaPool pool : GachaPool.values()) {
            if (only != null && only != pool) {
                continue;
            }
            int count = gacha.pityCount(player, pool);
            int left = pool.pity - count;
            int mythicLeft = pool.mythicPity - gacha.mythicPityCount(player, pool);
            player.sendMessage(Component.text("━━ " + pool.label + " ", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("(" + pool.keyName + " · " + pool.vaultName + ")", NamedTextColor.GRAY)
                            .decoration(TextDecoration.BOLD, false)));
            player.sendMessage(Component.text(String.format("  천장: 전설 %,d회째 확정 (내 확정까지 %,d회) · 신화 %,d회째 확정 (내 확정까지 %,d회)",
                    pool.pity, left, pool.mythicPity, mythicLeft), NamedTextColor.GRAY));
            if (pool.softPityStep > 0) {
                player.sendMessage(Component.text(String.format("  전설은 %d회째부터 뽑을 때마다 +%d%%p", pool.softPityStart + 1,
                        pool.softPityStep / 1000), NamedTextColor.GRAY)
                        .append(pool.rising(count + 1)
                                ? Component.text(String.format(" · 지금 내 전설 확률 %.1f%%", pool.legendaryWeight(count + 1) / 1000.0),
                                NamedTextColor.GOLD)
                                : Component.empty()));
            }
            for (Tier tier : Tier.values()) {
                if (pool.weight(tier) == 0) {
                    continue;
                }
                List<Prize> prizes = GachaPool.prizes(tier);
                TextComponent.Builder hover = Component.text();
                for (int i = 0; i < prizes.size(); i++) {
                    Prize prize = prizes.get(i);
                    if (i > 0) {
                        hover.appendNewline();
                    }
                    hover.append(GachaManager.prizeName(prize.create()))
                            .append(Component.text(String.format("  등급 안 %d%% · %.3f%%", prize.share(), pool.percent(prize)),
                                    NamedTextColor.GRAY));
                }
                player.sendMessage(Component.text("  ")
                        .append(Component.text("[" + tier.label + "]", tier.color, TextDecoration.BOLD))
                        .append(Component.text(String.format(" %.2f%%", pool.weight(tier) / 1000.0), NamedTextColor.WHITE))
                        .append(Component.text(" · 경품 " + prizes.size() + "종 (마우스를 올려 보기)", NamedTextColor.GRAY))
                        .hoverEvent(HoverEvent.showText(hover.build())));
            }
        }
        player.sendMessage(Component.text("전설 천장과 신화 천장은 따로 세요. 둘이 같은 뽑기에 닿으면 신화가 먼저 나오고 전설은 다음 뽑기로 넘어가요. "
                + "이미 가진 계속형 아이템이 나오면 같은 값의 조각으로 바뀌어요.", NamedTextColor.DARK_GRAY));
        player.sendMessage(Component.text("[자세한 확률표 보기]", NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.openUrl(TABLE_URL))
                .hoverEvent(HoverEvent.showText(Component.text("클릭하면 확률표 페이지를 열어요\n" + TABLE_URL,
                        NamedTextColor.GRAY)))
                .append(Component.text("  ").decoration(TextDecoration.UNDERLINED, false))
                .append(Component.text("[내 뽑기 기록]", NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.runCommand("/gacha 기록"))));
    }

    // ---- records ---------------------------------------------------------------------

    /** /가챠 기록 [쪽], and for admins /가챠 기록 &lt;닉네임&gt; [쪽]. Newest first. */
    private void records(Player viewer, String[] args, boolean admin) {
        UUID target = viewer.getUniqueId();
        String name = viewer.getName();
        int pageArg = 1;
        if (args.length > 1 && !args[1].matches("\\d+")) {
            if (!admin) {
                viewer.sendMessage(Component.text("내 기록만 볼 수 있어요. /가챠 기록 [쪽]", NamedTextColor.RED));
                return;
            }
            OfflinePlayer other = Bukkit.getOfflinePlayerIfCached(args[1]);
            if (other == null) {
                viewer.sendMessage(Component.text("그런 플레이어를 찾을 수 없습니다.", NamedTextColor.RED));
                return;
            }
            target = other.getUniqueId();
            name = other.getName() == null ? args[1] : other.getName();
            pageArg = 2;
        }
        List<String> records = store.records(target).reversed();
        if (records.isEmpty()) {
            viewer.sendMessage(Component.text(name + "님의 뽑기 기록이 없어요.", NamedTextColor.GRAY));
            return;
        }
        int pages = (records.size() + RECORDS_PER_PAGE - 1) / RECORDS_PER_PAGE;
        int page = 1;
        if (args.length > pageArg) {
            try {
                page = Math.clamp(Integer.parseInt(args[pageArg]), 1, pages);
            } catch (NumberFormatException ignored) {
                // first page
            }
        }
        viewer.sendMessage(Component.text("━━ " + name + "님의 뽑기 기록 ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("(" + page + "/" + pages + "쪽 · 최근 " + records.size() + "건)", NamedTextColor.GRAY)
                        .decoration(TextDecoration.BOLD, false)));
        for (String line : records.subList((page - 1) * RECORDS_PER_PAGE, Math.min(records.size(), page * RECORDS_PER_PAGE))) {
            viewer.sendMessage(recordLine(line));
        }
        if (page < pages) {
            String next = "/gacha 기록 " + (pageArg == 2 ? name + " " : "") + (page + 1);
            viewer.sendMessage(Component.text("[다음 쪽]", NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand(next)));
        }
    }

    /** time|pool|table version|grade|prize|converted|legendary pity|mythic pity|note|serial */
    private static Component recordLine(String line) {
        String[] f = Arrays.copyOf(line.split("\\|", -1), 10);
        for (int i = 0; i < f.length; i++) {
            f[i] = f[i] == null ? "" : f[i];
        }
        NamedTextColor color = NamedTextColor.WHITE;
        for (Tier tier : Tier.values()) {
            if (tier.label.equals(f[3]) && tier.color instanceof NamedTextColor named) {
                color = named;
            }
        }
        Component hover = Component.text(String.join("\n", "확률표 버전: " + f[2], f[6], f[7],
                "아이템 번호: " + f[9]), NamedTextColor.GRAY);
        return Component.text("  " + f[0] + "  ", NamedTextColor.DARK_GRAY)
                .append(Component.text(f[1] + " ", NamedTextColor.GRAY))
                .append(Component.text("[" + f[3] + "] ", color))
                .append(Component.text(f[4], NamedTextColor.WHITE))
                .append(Component.text((f[5].isEmpty() ? "" : " → " + f[5]) + (f[8].isEmpty() ? "" : " (" + f[8] + ")"),
                        NamedTextColor.YELLOW))
                .hoverEvent(HoverEvent.showText(hover));
    }

    // ---- admin -----------------------------------------------------------------------

    /**
     * /gacha simulate &lt;일반|상위&gt; [횟수]: runs the real draw many times without touching anyone's pity,
     * and prints each tier's share next to the table's base odds (legendary comes out higher because of pity).
     */
    private void simulate(CommandSender sender, String label, String[] args) {
        GachaPool pool = args.length > 1 ? GachaPool.byWord(args[1]) : null;
        if (pool == null) {
            sender.sendMessage(Component.text("사용법: /" + label + " simulate <일반|상위> [횟수]", NamedTextColor.RED));
            return;
        }
        int pulls = 100_000;
        if (args.length > 2) {
            try {
                pulls = Math.clamp(Integer.parseInt(args[2]), 1, 5_000_000);
            } catch (NumberFormatException ignored) {
                // keep the default
            }
        }
        GachaManager.Simulation result = gacha.simulate(pool, pulls);
        sender.sendMessage(Component.text(pool.label + " " + pulls + "회 시뮬레이션 (실제 뽑기와 같은 코드, 천장 포함)",
                NamedTextColor.GOLD));
        for (Tier tier : Tier.values()) {
            int hits = result.tiers().getOrDefault(tier, 0);
            sender.sendMessage(Component.text(String.format("  %s  %.3f%%  (표의 기본 확률 %.3f%%)  %d회", tier.label,
                    100.0 * hits / pulls, pool.weight(tier) / 1000.0, hits), tier.color));
        }
        int legendaries = result.tiers().getOrDefault(Tier.LEGENDARY, 0);
        if (legendaries > 0) {
            sender.sendMessage(Component.text(String.format("  전설 1개까지 평균 %.1f회 · 가장 길었던 간격 %d회",
                    (double) pulls / legendaries, result.longestDrought()), NamedTextColor.GRAY));
        }
        result.legendaries().forEach((item, hits) -> sender.sendMessage(Component.text(String.format(
                "    전설 중 %s  %.1f%%", item, 100.0 * hits / legendaries), NamedTextColor.GRAY)));
    }

    /** /가챠 지급 &lt;닉네임|전원&gt; &lt;일반|상위&gt; &lt;개수&gt;: event keys for one online player or everyone online. */
    private void grant(CommandSender sender, String label, String[] args) {
        GachaPool pool = args.length > 2 ? GachaPool.byWord(args[2]) : null;
        int amount;
        try {
            amount = args.length > 3 ? Integer.parseInt(args[3]) : 0;
        } catch (NumberFormatException e) {
            amount = 0;
        }
        if (pool == null || amount < 1 || amount > 64) {
            sender.sendMessage(Component.text("사용법: /" + label + " 지급 <닉네임|전원> <일반|상위> <개수(1~64)>", NamedTextColor.RED));
            return;
        }
        List<Player> targets = new ArrayList<>();
        if (args[1].equals("전원") || args[1].equalsIgnoreCase("all")) {
            targets.addAll(Bukkit.getOnlinePlayers());
        } else {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("접속 중인 플레이어가 아닙니다: " + args[1], NamedTextColor.RED));
                return;
            }
            targets.add(target);
        }
        for (Player target : targets) {
            gacha.grantKeys(target, pool, amount, sender.getName());
            target.sendMessage(Component.text("이벤트로 " + pool.keyName + " " + amount + "개를 받았어요!", NamedTextColor.GOLD));
        }
        sender.sendMessage(Component.text(targets.size() + "명에게 " + pool.keyName + " " + amount + "개씩 지급했습니다. (기록에 \"이벤트\"로 남습니다)",
                NamedTextColor.GREEN));
    }

    private void register(Player player, String label, String[] args) {
        GachaPool pool = args.length > 1 ? GachaPool.byWord(args[1]) : null;
        if (pool == null) {
            player.sendMessage(Component.text("사용법: /" + label + " register <일반|상위> (금고를 바라본 채)", NamedTextColor.RED));
            return;
        }
        Block block = targetVault(player);
        if (block == null) {
            return;
        }
        gacha.register(block, pool);
        player.sendMessage(Component.text("이 금고를 " + pool.label + " 금고로 등록했습니다. " + pool.keyName + "로 열립니다.",
                NamedTextColor.GREEN));
    }

    private void unregister(Player player) {
        Block block = targetVault(player);
        if (block == null) {
            return;
        }
        if (gacha.poolOf(block) == null) {
            player.sendMessage(Component.text("가챠 금고가 아닙니다.", NamedTextColor.RED));
            return;
        }
        gacha.unregister(block);
        player.sendMessage(Component.text("가챠 금고 등록을 해제했습니다. 이제 일반 시련 열쇠로 열립니다.", NamedTextColor.GREEN));
    }

    private static Block targetVault(Player player) {
        Block block = player.getTargetBlockExact(6);
        if (block == null || block.getType() != org.bukkit.Material.VAULT) {
            player.sendMessage(Component.text("6블록 안의 금고를 바라보고 입력하세요.", NamedTextColor.RED));
            return null;
        }
        return block;
    }

    private void giveKey(Player player, String label, String[] args) {
        GachaPool pool = args.length > 1 ? GachaPool.byWord(args[1]) : null;
        if (pool == null) {
            player.sendMessage(Component.text("사용법: /" + label + " key <일반|상위> [수량]", NamedTextColor.RED));
            return;
        }
        int amount = amount(args, 2);
        store.give(player, pool.key(amount));
        player.sendMessage(Component.text(pool.keyName + " " + amount + "개를 받았습니다. 상점 편집기에 넣어 판매할 수 있습니다.",
                NamedTextColor.GREEN));
    }

    /**
     * A custom item for testing or for a shop listing. It is bound to the admin (a shop shows it bound to
     * whoever opens the shop); a backpack takes one of the admin's two engraving slots.
     */
    private void giveItem(Player player, String label, String[] args) {
        CustomItem item = args.length > 1 ? CustomItem.byId(args[1]) : null;
        if (item == null) {
            player.sendMessage(Component.text("사용법: /" + label + " item <" + String.join("|",
                    Arrays.stream(CustomItem.values()).map(i -> i.id).toList()) + "> [수량]", NamedTextColor.RED));
            return;
        }
        int amount = Math.min(amount(args, 2), item.maxStack);
        ItemStack stack;
        if (item == CustomItem.BACKPACK) {
            stack = Backpacks.issue(store, player);
            if (stack == null) {
                player.sendMessage(Component.text("배낭은 한 사람이 2개까지 가질 수 있습니다. /조각에서 분해하면 자리가 납니다.",
                        NamedTextColor.RED));
                return;
            }
            amount = 1;
        } else {
            stack = item.createFor(player, amount);
        }
        store.give(player, stack);
        player.sendMessage(Component.text(item.label + " " + amount + "개를 받았습니다.", NamedTextColor.GREEN));
    }

    private static int amount(String[] args, int index) {
        if (args.length <= index) {
            return 1;
        }
        try {
            return Math.clamp(Integer.parseInt(args[index]), 1, 64);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        boolean admin = sender.hasPermission(GachaManager.ADMIN_PERMISSION);
        List<String> options = new ArrayList<>();
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (args.length == 1) {
            options.addAll(List.of("info", "기록"));
            if (admin) {
                options.addAll(ADMIN_SUBS);
            }
        } else if (args.length == 2) {
            if (sub.equals("info") || (admin && (sub.equals("register") || sub.equals("key") || sub.equals("simulate")))) {
                options.addAll(POOL_WORDS);
            } else if (admin && sub.equals("item")) {
                Arrays.stream(CustomItem.values()).forEach(i -> options.add(i.id));
            } else if (admin && sub.equals("지급")) {
                options.add("전원");
                Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            } else if (admin && sub.equals("귀속")) {
                options.add("해제");
                Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            } else if (admin && sub.equals("보유")) {
                Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            }
        } else if (args.length == 3 && admin && sub.equals("지급")) {
            options.addAll(POOL_WORDS);
        } else if (args.length == 3 && admin && sub.equals("보유")) {
            options.add("삭제");
        } else if (args.length == 4 && admin && sub.equals("보유") && args[2].equals("삭제")) {
            options.add("전체");
            Arrays.stream(CustomItem.values()).forEach(i -> options.add(i.id));
        }
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
