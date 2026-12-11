package moe.mchdf.util.command;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.UUID;

/**
 * /sethome (/집설정) saves the player's current position as their home; /home (/집) teleports there.
 * One home per player, stored on the player so it survives restarts.
 */
public final class HomeCommand implements TabExecutor {

    private static final NamespacedKey HOME = new NamespacedKey("mcutil", "home");

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        switch (command.getName()) {
            case "sethome" -> setHome(player);
            case "home" -> goHome(player);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void setHome(Player player) {
        Location loc = player.getLocation();
        String value = String.join(";",
                loc.getWorld().getUID().toString(),
                Double.toString(loc.getX()),
                Double.toString(loc.getY()),
                Double.toString(loc.getZ()),
                Float.toString(loc.getYaw()),
                Float.toString(loc.getPitch()));
        player.getPersistentDataContainer().set(HOME, PersistentDataType.STRING, value);
        player.sendMessage(Component.text(String.format("집을 설정했습니다. (%s %d, %d, %d)",
                worldName(loc.getWorld()), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()),
                NamedTextColor.GOLD));
    }

    private void goHome(Player player) {
        String value = player.getPersistentDataContainer().get(HOME, PersistentDataType.STRING);
        if (value == null) {
            player.sendMessage(Component.text("설정된 집이 없습니다. /sethome 으로 먼저 설정하세요.", NamedTextColor.RED));
            return;
        }
        Location home = parse(value);
        if (home == null) {
            player.sendMessage(Component.text("집이 있던 월드를 찾을 수 없습니다. 다시 설정해 주세요.", NamedTextColor.RED));
            return;
        }
        player.sendMessage(Component.text("집으로 이동합니다.", NamedTextColor.GOLD));
        player.teleportAsync(home);
    }

    private static Location parse(String value) {
        String[] parts = value.split(";");
        if (parts.length != 6) {
            return null;
        }
        try {
            World world = Bukkit.getWorld(UUID.fromString(parts[0]));
            if (world == null) {
                return null;
            }
            return new Location(world,
                    Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2]),
                    Double.parseDouble(parts[3]),
                    Float.parseFloat(parts[4]),
                    Float.parseFloat(parts[5]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String worldName(World world) {
        return switch (world.getEnvironment()) {
            case NETHER -> "네더";
            case THE_END -> "엔드";
            default -> world.getName().equals(Bukkit.getWorlds().getFirst().getName()) ? "오버월드" : world.getName();
        };
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }
}
