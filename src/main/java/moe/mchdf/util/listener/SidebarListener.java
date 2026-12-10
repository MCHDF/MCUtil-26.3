package moe.mchdf.util.listener;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

/**
 * Sidebar shown to everyone with the overworld's current weather and whether it is day or night.
 * Refreshed every second.
 */
public final class SidebarListener implements Listener {

    private static final String WEATHER_ENTRY = "weather";
    private static final String TIME_ENTRY = "time";

    private final Scoreboard board;
    private final Objective objective;

    public SidebarListener() {
        board = Bukkit.getScoreboardManager().getNewScoreboard();
        objective = board.registerNewObjective("mcutil_sidebar", Criteria.DUMMY, MiniMessage.miniMessage()
                .deserialize("<bold><gradient:#FFFFFF:#55CCFF>로겜동 야생 서버</gradient></bold>"));
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());
        objective.getScore(WEATHER_ENTRY).setScore(2);
        objective.getScore(TIME_ENTRY).setScore(1);
        update();
    }

    public void update() {
        World overworld = overworld();
        if (overworld == null) {
            return;
        }
        Component weather;
        if (overworld.isThundering()) {
            weather = Component.text("⚡ 뇌우", NamedTextColor.YELLOW);
        } else if (overworld.hasStorm()) {
            weather = Component.text("☂ 비", NamedTextColor.BLUE);
        } else {
            weather = Component.text("☀ 맑음", NamedTextColor.GOLD);
        }
        Component time = overworld.isDayTime()
                ? Component.text("☀ 낮", NamedTextColor.YELLOW)
                : Component.text("☽ 밤", NamedTextColor.DARK_PURPLE);

        setLine(WEATHER_ENTRY, Component.text("날씨  ", NamedTextColor.GRAY).append(weather));
        setLine(TIME_ENTRY, Component.text("시간  ", NamedTextColor.GRAY).append(time));
    }

    private void setLine(String entry, Component text) {
        var score = objective.getScore(entry);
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

    public void showToAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.setScoreboard(board);
        }
    }

    public void hideFromAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getScoreboard() == board) {
                player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        event.getPlayer().setScoreboard(board);
    }
}
