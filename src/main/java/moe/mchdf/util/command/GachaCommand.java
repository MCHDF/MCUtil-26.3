package moe.mchdf.util.command;

import moe.mchdf.util.custom.CustomItem;
import moe.mchdf.util.gacha.GachaManager;
import moe.mchdf.util.gacha.GachaPool;
import moe.mchdf.util.gacha.Prize;
import moe.mchdf.util.gacha.Tier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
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

/**
 * /gacha (/가챠) info [일반|고급]: the odds, and how far the player is from a certain legendary.
 * Admins: register &lt;일반|고급&gt; / unregister (the vault being looked at), key &lt;일반|고급&gt; [수량],
 * item &lt;id&gt; [수량] (a custom item, for testing).
 */
public final class GachaCommand implements TabExecutor {

    /** The players' probability table page (Notion). */
    private static final String TABLE_URL = "https://mchdf.notion.site/gacha-pool";
    private static final List<String> ADMIN_SUBS = List.of("register", "unregister", "key", "item", "simulate");

    private final GachaManager gacha;

    public GachaCommand(GachaManager gacha) {
        this.gacha = gacha;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length > 0 && (args[0].equalsIgnoreCase("simulate") || args[0].equals("시뮬레이션"))) {
            if (sender.hasPermission(GachaManager.ADMIN_PERMISSION)) {
                simulate(sender, label, args);
                return true;
            }
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다. (콘솔은 simulate만 쓸 수 있습니다)");
            return true;
        }
        String sub = args.length == 0 ? "info" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = player.hasPermission(GachaManager.ADMIN_PERMISSION);
        switch (sub) {
            case "info", "확률" -> info(player, args.length > 1 ? GachaPool.byWord(args[1]) : null);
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
            default -> usage(player, label, admin);
        }
        return true;
    }

    private static void usage(Player player, String label, boolean admin) {
        player.sendMessage(Component.text("사용법: /" + label + " info [일반|고급]", NamedTextColor.RED));
        if (admin) {
            player.sendMessage(Component.text("관리: /" + label + " register <일반|고급>, /" + label + " unregister, /"
                    + label + " key <일반|고급> [수량], /" + label + " item <아이템> [수량]", NamedTextColor.GRAY));
        }
    }

    // ---- info ------------------------------------------------------------------------

    private void info(Player player, GachaPool only) {
        for (GachaPool pool : GachaPool.values()) {
            if (only != null && only != pool) {
                continue;
            }
            int left = pool.pity - gacha.pityCount(player, pool);
            int mythicLeft = pool.mythicPity - gacha.mythicPityCount(player, pool);
            player.sendMessage(Component.text("━━ " + pool.label + " ", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("(" + pool.keyName + ")", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false)));
            player.sendMessage(Component.text(String.format("  천장: 전설 %d회째 확정 (내 확정까지 %d회) · 신화 %d회째 확정 (내 확정까지 %d회)",
                    pool.pity, left, pool.mythicPity, mythicLeft), NamedTextColor.GRAY));
            for (Tier tier : Tier.values()) {
                List<Prize> prizes = pool.prizes(tier);
                TextComponent.Builder hover = Component.text();
                for (int i = 0; i < prizes.size(); i++) {
                    Prize prize = prizes.get(i);
                    ItemStack item = prize.create();
                    if (i > 0) {
                        hover.appendNewline();
                    }
                    hover.append(nameOf(item))
                            .append(Prize.LOGS.contains(item.getType())
                                    ? Component.text(" (원목 " + Prize.LOGS.size() + "종 중 무작위)", NamedTextColor.GRAY)
                                    : Component.empty())
                            .append(Component.text(String.format("  %.3f%%", prize.percent()),
                            NamedTextColor.GRAY));
                }
                player.sendMessage(Component.text("  ")
                        .append(Component.text("[" + tier.label + "]", tier.color, TextDecoration.BOLD))
                        .append(Component.text(String.format(" %.3f%%", pool.weight(tier) / 1000.0), NamedTextColor.WHITE))
                        .append(Component.text(" · 경품 " + prizes.size() + "종 (마우스를 올려 보기)", NamedTextColor.GRAY))
                        .hoverEvent(HoverEvent.showText(hover.build())));
            }
        }
        player.sendMessage(Component.text("전설 천장과 신화 천장은 따로 셉니다. 둘이 같은 뽑기에 닿으면 신화가 먼저 나오고 전설은 다음 뽑기로 넘어갑니다.",
                NamedTextColor.DARK_GRAY));
        player.sendMessage(Component.text("[자세한 확률표 보기]", NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.openUrl(TABLE_URL))
                .hoverEvent(HoverEvent.showText(Component.text("클릭하면 확률표 페이지를 열어요\n" + TABLE_URL,
                        NamedTextColor.GRAY))));
    }

    private static Component nameOf(ItemStack item) {
        return GachaManager.prizeName(item);
    }

    // ---- admin -----------------------------------------------------------------------

    /**
     * /gacha simulate &lt;일반|고급&gt; [횟수]: runs the real draw many times without touching anyone's pity,
     * and prints each tier's share next to the table's base odds (legendary comes out higher because of pity).
     */
    private void simulate(CommandSender sender, String label, String[] args) {
        GachaPool pool = args.length > 1 ? GachaPool.byWord(args[1]) : null;
        if (pool == null) {
            sender.sendMessage(Component.text("사용법: /" + label + " simulate <일반|고급> [횟수]", NamedTextColor.RED));
            return;
        }
        int pulls = 100_000;
        if (args.length > 2) {
            try {
                pulls = Math.clamp(Integer.parseInt(args[2]), 1, 1_000_000);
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
        result.legendaries().forEach((item, hits) -> sender.sendMessage(Component.text(String.format(
                "    전설 중 %s  %.1f%%", item, legendaries == 0 ? 0 : 100.0 * hits / legendaries), NamedTextColor.GRAY)));
    }

    private void register(Player player, String label, String[] args) {
        GachaPool pool = args.length > 1 ? GachaPool.byWord(args[1]) : null;
        if (pool == null) {
            player.sendMessage(Component.text("사용법: /" + label + " register <일반|고급> (금고를 바라본 채)", NamedTextColor.RED));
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
            player.sendMessage(Component.text("사용법: /" + label + " key <일반|고급> [수량]", NamedTextColor.RED));
            return;
        }
        int amount = amount(args, 2);
        give(player, pool.key(amount));
        player.sendMessage(Component.text(pool.keyName + " " + amount + "개를 받았습니다. 상점 편집기에 넣어 판매할 수 있습니다.",
                NamedTextColor.GREEN));
    }

    private void giveItem(Player player, String label, String[] args) {
        CustomItem item = args.length > 1 ? CustomItem.byId(args[1]) : null;
        if (item == null) {
            player.sendMessage(Component.text("사용법: /" + label + " item <" + String.join("|",
                    Arrays.stream(CustomItem.values()).map(i -> i.id).toList()) + "> [수량]", NamedTextColor.RED));
            return;
        }
        int amount = amount(args, 2);
        give(player, item.create(amount));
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

    /** Puts the items in the player's inventory, dropping what doesn't fit at their feet. */
    private static void give(Player player, ItemStack items) {
        player.getInventory().addItem(items).values()
                .forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        boolean admin = sender.hasPermission(GachaManager.ADMIN_PERMISSION);
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.add("info");
            if (admin) {
                options.addAll(ADMIN_SUBS);
            }
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("info") || (admin && (sub.equals("register") || sub.equals("key") || sub.equals("simulate")))) {
                options.addAll(List.of("일반", "고급"));
            } else if (admin && sub.equals("item")) {
                Arrays.stream(CustomItem.values()).forEach(i -> options.add(i.id));
            }
        }
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(prefix)).toList();
    }
}
