package moe.mchdf.util.command;

import moe.mchdf.util.shop.Shop;
import moe.mchdf.util.shop.ShopManager;
import moe.mchdf.util.shop.ShopMenus;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /shop (/상점) &lt;이름&gt; opens a shop's trade window from anywhere.
 * /shop admin (관리) opens the shop list for admins; /shop move (이동) &lt;이름&gt; brings a shop's villager to you.
 */
public final class ShopCommand implements TabExecutor {

    private static final String ADMIN_PERMISSION = "mcutil.shop.admin";

    private final ShopManager shops;
    private final ShopMenus menus;

    public ShopCommand(ShopManager shops, ShopMenus menus) {
        this.shops = shops;
        this.menus = menus;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        if (args.length == 0) {
            listShops(player, label);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        boolean admin = player.hasPermission(ADMIN_PERMISSION);
        if (admin && (sub.equals("admin") || sub.equals("관리"))) {
            menus.openList(player, 0);
            return true;
        }
        if (admin && (sub.equals("move") || sub.equals("이동"))) {
            move(player, label, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            return true;
        }
        String name = String.join(" ", args);
        Shop shop = shops.byName(name);
        if (shop == null) {
            player.sendMessage(Component.text("그런 이름의 상점이 없습니다: " + name, NamedTextColor.RED));
            return true;
        }
        shops.open(player, shop);
        return true;
    }

    private void listShops(Player player, String label) {
        List<String> names = shops.shops().stream().map(Shop::name).toList();
        if (names.isEmpty()) {
            player.sendMessage(Component.text("아직 상점이 없습니다.", NamedTextColor.GRAY));
        } else {
            player.sendMessage(Component.text("상점: " + String.join(", ", names), NamedTextColor.GOLD));
            player.sendMessage(Component.text("사용법: /" + label + " <이름>", NamedTextColor.GRAY));
        }
        if (player.hasPermission(ADMIN_PERMISSION)) {
            player.sendMessage(Component.text("관리: /" + label + " admin, /" + label + " move <이름>", NamedTextColor.GRAY));
        }
    }

    private void move(Player player, String label, String name) {
        Shop shop = shops.byName(name);
        if (shop == null) {
            player.sendMessage(Component.text("사용법: /" + label + " move <이름>", NamedTextColor.RED));
            return;
        }
        shops.move(shop, player.getLocation());
        player.sendMessage(Component.text("'" + shop.name() + "' 상점 주민을 내 위치로 옮겼습니다.", NamedTextColor.GREEN));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        boolean admin = sender.hasPermission(ADMIN_PERMISSION);
        List<String> options = new ArrayList<>();
        String typed;
        if (admin && args.length >= 2 && (args[0].equalsIgnoreCase("move") || args[0].equals("이동"))) {
            typed = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        } else {
            typed = String.join(" ", args);
            if (admin && args.length == 1) {
                options.add("admin");
                options.add("move");
            }
        }
        shops.shops().forEach(shop -> options.add(shop.name()));
        String prefix = typed.toLowerCase(Locale.ROOT);
        // Names can contain spaces; complete only the word being typed.
        int skip = typed.lastIndexOf(' ') + 1;
        return options.stream()
                .filter(o -> o.toLowerCase(Locale.ROOT).startsWith(prefix))
                .map(o -> o.substring(skip))
                .toList();
    }
}
