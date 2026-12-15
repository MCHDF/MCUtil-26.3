package moe.mchdf.util.dungeon;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The sidebar of a player inside a dungeon entry: run, floor, depth zone and silver, then whatever lines the
 * modules add. It is a scoreboard of its own that replaces the server's sidebar for as long as the player is
 * inside; the board they had before is put back when they leave.
 */
final class CoreSidebar {

    private static final Component TITLE = Component.text("던전", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD);
    private static final int MAX_LINES = 15;

    private final DungeonManager manager;
    private final Map<UUID, Objective> objectives = new HashMap<>();
    /** How many lines each player's board shows right now, to take away the ones no longer needed. */
    private final Map<UUID, Integer> shown = new HashMap<>();

    CoreSidebar(DungeonManager manager) {
        this.manager = manager;
    }

    void show(Player player, PlayerState state) {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective objective = board.registerNewObjective("mcutil_dungeon", Criteria.DUMMY, TITLE);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());
        state.previousBoard = player.getScoreboard();
        objectives.put(player.getUniqueId(), objective);
        shown.put(player.getUniqueId(), 0);
        player.setScoreboard(board);
    }

    /** Gives the player back the board they had before; the main one if the plugin is stopping. */
    void hide(Player player, PlayerState state) {
        Objective objective = objectives.remove(player.getUniqueId());
        shown.remove(player.getUniqueId());
        if (objective == null || !player.isOnline()) {
            return;
        }
        if (player.getScoreboard() == objective.getScoreboard()) {
            player.setScoreboard(state.previousBoard != null && manager.plugin().isEnabled()
                    ? state.previousBoard : Bukkit.getScoreboardManager().getMainScoreboard());
        }
        state.previousBoard = null;
    }

    void forget(UUID player) {
        objectives.remove(player);
        shown.remove(player);
    }

    void update(DungeonRun run, Player player, PlayerState state) {
        Objective objective = objectives.get(player.getUniqueId());
        if (objective == null) {
            return;
        }
        List<Component> lines = new ArrayList<>();
        lines.add(line("회차", Component.text(run.run + "회차", NamedTextColor.WHITE)));
        lines.add(line("층", Component.text(run.floor + "/" + run.floorsInRun + "층", NamedTextColor.WHITE)));
        lines.add(line("깊이", Component.text("D" + run.depth + " · " + Depth.zone(run.depth).label, NamedTextColor.AQUA)));
        lines.add(line("은화", Component.text(String.valueOf(state.silver), NamedTextColor.YELLOW)));
        if (state.down) {
            lines.add(Component.text("쓰러짐 · 관전 중", NamedTextColor.RED));
        }
        minimap(run, player, state, lines);
        for (DungeonModule module : manager.modules()) {
            try {
                module.sidebar(run, player, state, lines);
            } catch (RuntimeException e) {
                manager.report(module, "sidebar", e);
            }
        }
        int count = Math.min(lines.size(), MAX_LINES);
        for (int i = 0; i < count; i++) {
            Score score = objective.getScore("line" + i);
            if (!score.isScoreSet() || score.getScore() != MAX_LINES - i) {
                score.setScore(MAX_LINES - i);
            }
            Component text = lines.get(i);
            if (!text.equals(score.customName())) {
                score.customName(text);
            }
        }
        int before = shown.getOrDefault(player.getUniqueId(), 0);
        Scoreboard board = objective.getScoreboard();
        for (int i = count; i < before && board != null; i++) {
            board.resetScores("line" + i);
        }
        shown.put(player.getUniqueId(), count);
    }

    /** Marks the rooms the party stands in as visited and adds the floor's map. */
    private void minimap(DungeonRun run, Player player, PlayerState state, List<Component> lines) {
        Room here = null;
        Set<Room> party = new HashSet<>();
        for (Player member : manager.players(run)) {
            PlayerState other = run.states.get(member.getUniqueId());
            Room room = run.roomAt(member.getLocation());
            if (room == null || other == null) {
                continue;
            }
            if (member.equals(player)) {
                // Someone who is down watches a party member, so "here" is the room they are looking at.
                here = room;
            } else if (!other.down) {
                party.add(room);
            }
            // Inside the walls: a step into the doorway is not a visit yet.
            if (!other.down && room.contains(member.getLocation())) {
                room.visited = true;
            }
        }
        CoreMinimap.render(run, here, party, lines);
    }

    private static Component line(String label, Component value) {
        return Component.text(label + "  ", NamedTextColor.GRAY).append(value);
    }
}
