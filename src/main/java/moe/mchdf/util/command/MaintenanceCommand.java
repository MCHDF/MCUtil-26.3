package moe.mchdf.util.command;

import moe.mchdf.util.Maintenance;
import moe.mchdf.util.Maintenance.Feature;
import moe.mchdf.util.dungeon.DungeonManager;
import moe.mchdf.util.shop.ShopManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * /maintenance (/점검): with no arguments, shows what is under maintenance; {@code <기능|전체> <켜기|끄기>} turns it
 * on or off for the dungeon, gacha vaults, shops or the shard window. Turning it on closes the shop and shard
 * windows non-admins have open; dungeon runs already under way go on to their end.
 */
public final class MaintenanceCommand implements TabExecutor {

    private static final String ALL = "전체";
    private static final List<String> ON = List.of("켜기", "시작", "on");
    private static final List<String> OFF = List.of("끄기", "종료", "off");

    private final @Nullable ShopManager shops;
    private final ShardCommand shard;
    private final DungeonManager dungeons;

    public MaintenanceCommand(@Nullable ShopManager shops, ShardCommand shard, DungeonManager dungeons) {
        this.shops = shops;
        this.shard = shard;
        this.dungeons = dungeons;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (args.length == 0) {
            status(sender, label);
            return true;
        }
        Set<Feature> features = EnumSet.noneOf(Feature.class);
        if (args[0].equals(ALL) || args[0].equalsIgnoreCase("all")) {
            features.addAll(Arrays.asList(Feature.values()));
        } else {
            Feature feature = Feature.parse(args[0]);
            if (feature == null) {
                usage(sender, label);
                return true;
            }
            features.add(feature);
        }
        Boolean on = args.length < 2 ? null : ON.contains(args[1].toLowerCase()) ? Boolean.TRUE
                : OFF.contains(args[1].toLowerCase()) ? Boolean.FALSE : null;
        if (on == null) {
            usage(sender, label);
            return true;
        }
        List<String> changed = new ArrayList<>();
        for (Feature feature : features) {
            if (Maintenance.set(feature, on)) {
                changed.add(feature.word);
                if (on) {
                    closeOpen(sender, feature);
                }
            }
        }
        if (changed.isEmpty()) {
            sender.sendMessage(Component.text("이미 " + (on ? "점검 중" : "점검 중이 아님") + "이에요.", NamedTextColor.GRAY));
            return true;
        }
        String names = String.join("·", changed);
        Bukkit.broadcast(Component.text("[점검] ", NamedTextColor.GOLD)
                .append(Component.text(on ? names + " 점검을 시작합니다. 점검 동안은 이용할 수 없어요."
                        : names + " 점검이 끝났습니다. 다시 이용할 수 있어요.", NamedTextColor.YELLOW)));
        Bukkit.getConsoleSender().sendMessage(Component.text(sender.getName() + " turned maintenance "
                + (on ? "on" : "off") + ": " + names));
        return true;
    }

    /** What happens to people already using a feature when it goes under maintenance. */
    private void closeOpen(CommandSender sender, Feature feature) {
        switch (feature) {
            case SHOP -> {
                int closed = shops == null ? 0 : shops.closeForMaintenance();
                if (closed > 0) {
                    sender.sendMessage(Component.text("열려 있던 상점 거래창 " + closed + "개를 닫았어요.", NamedTextColor.GRAY));
                }
            }
            case SHARD -> {
                int closed = shard.closeForMaintenance();
                if (closed > 0) {
                    sender.sendMessage(Component.text("열려 있던 조각 화면 " + closed + "개를 닫았어요(넣은 아이템은 돌려줌).",
                            NamedTextColor.GRAY));
                }
            }
            case DUNGEON -> {
                int runs = dungeons.describeRuns().size();
                if (runs > 0) {
                    sender.sendMessage(Component.text("진행 중인 던전 " + runs + "판은 끝날 때까지 계속돼요. /던전 현황으로 확인하세요.",
                            NamedTextColor.GRAY));
                }
            }
            case GACHA -> {
            }
        }
    }

    private static void status(CommandSender sender, String label) {
        Set<Feature> active = Maintenance.active();
        if (active.isEmpty()) {
            sender.sendMessage(Component.text("점검 중인 기능이 없어요.", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(Component.text("점검 중: " + String.join(", ", active.stream().map(f -> f.word).toList()),
                    NamedTextColor.GOLD));
        }
        usage(sender, label);
    }

    private static void usage(CommandSender sender, String label) {
        sender.sendMessage(Component.text("사용법: /" + label + " <" + String.join("|", words()) + "|전체> <켜기|끄기>",
                NamedTextColor.GRAY));
    }

    private static List<String> words() {
        return Arrays.stream(Feature.values()).map(f -> f.word).toList();
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(words());
            options.add(ALL);
            return options.stream().filter(s -> s.startsWith(args[0])).toList();
        }
        if (args.length == 2) {
            Feature feature = Feature.parse(args[0]);
            // Offer the switch that would change something first.
            boolean active = feature != null && Maintenance.isActive(feature);
            return (active ? List.of("끄기", "켜기") : List.of("켜기", "끄기")).stream()
                    .filter(s -> s.startsWith(args[1])).toList();
        }
        return List.of();
    }
}
