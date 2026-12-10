package moe.mchdf.util.listener;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player sidebar: the overworld's weather, day/night, and the player's own coordinates
 * (one decimal place, green). Each player has their own scoreboard because the coordinates differ.
 */
public final class SidebarListener implements Listener {

    private static final Component TITLE = MiniMessage.miniMessage()
            .deserialize("<bold><gradient:#FFFFFF:#55CCFF>로겜동 야생 서버</gradient></bold>");
    private static final String WEATHER_ENTRY = "weather";
    private static final String TIME_ENTRY = "time";
    private static final String COORDS_ENTRY = "coords";

    private final Map<UUID, Objective> objectives = new HashMap<>();

    /** Refreshes every player's sidebar. Call often enough for the coordinates to feel live. */
    public void update() {
        World overworld = overworld();
        Component weather = overworld == null ? null : Component.text("날씨  ", NamedTextColor.GRAY).append(weather(overworld));
        Component time = overworld == null ? null : Component.text("시간  ", NamedTextColor.GRAY).append(dayNight(overworld));
        for (Player player : Bukkit.getOnlinePlayers()) {
            Objective objective = objectives.get(player.getUniqueId());
            if (objective == null) {
                continue;
            }
            if (weather != null) {
                setLine(objective, WEATHER_ENTRY, weather);
                setLine(objective, TIME_ENTRY, time);
            }
            setLine(objective, COORDS_ENTRY, Component.text("좌표  ", NamedTextColor.GRAY).append(coords(player)));
        }
    }

    private static Component weather(World world) {
        if (world.isThundering()) {
            return Component.text("⚡ 뇌우", NamedTextColor.YELLOW);
        }
        if (world.hasStorm()) {
            return Component.text("☂ 비", NamedTextColor.BLUE);
        }
        return Component.text("☀ 맑음", NamedTextColor.GOLD);
    }

    private static Component dayNight(World world) {
        return world.isDayTime()
                ? Component.text("☀ 낮", NamedTextColor.YELLOW)
                : Component.text("☽ 밤", NamedTextColor.DARK_PURPLE);
    }

    private static Component coords(Player player) {
        Location loc = player.getLocation();
        return Component.text(String.format(Locale.ROOT, "%.1f / %.1f / %.1f", loc.getX(), loc.getY(), loc.getZ()),
                NamedTextColor.GREEN);
    }

    private static void setLine(Objective objective, String entry, Component text) {
        Score score = objective.getScore(entry);
        if (!text.equals(score.customName())) {
            score.customName(text);
        }
    }

    private static World overworld() {
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() == World.Environment.NORMAL) {
                return world;
            }
        }
        return null;
    }

    private void show(Player player) {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective objective = board.registerNewObjective("mcutil_sidebar", Criteria.DUMMY, TITLE);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());
        objective.getScore(WEATHER_ENTRY).setScore(3);
        objective.getScore(TIME_ENTRY).setScore(2);
        objective.getScore(COORDS_ENTRY).setScore(1);
        objectives.put(player.getUniqueId(), objective);
        player.setScoreboard(board);
    }

    public void showToAll() {
        Bukkit.getOnlinePlayers().forEach(this::show);
        update();
    }

    public void hideFromAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Objective objective = objectives.get(player.getUniqueId());
            if (objective != null && player.getScoreboard() == objective.getScoreboard()) {
                player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            }
        }
        objectives.clear();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        show(event.getPlayer());
        update();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        objectives.remove(event.getPlayer().getUniqueId());
    }
}
