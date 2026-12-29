package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The floor's map in the sidebar: one coloured square per grid cell, one sidebar line per grid row. Every cell
 * is the same glyph, so the columns line up whatever the colours are.
 *
 * <p>A room shows its kind once someone of the party has stood in it ({@link Room#visited}). A room behind an
 * open doorway of such a room shows as unexplored, and everything else stays dark; a secret room therefore
 * appears only after its wall is broken, or once 탐지의 종 has revealed it ({@link Room#revealed}). The map covers the bounding box of the floor's ordinary rooms, so it
 * does not move while the party explores.
 */
final class CoreMinimap {

    private static final String CELL = "■";

    private static final TextColor EMPTY = TextColor.color(0x2B2B2B);
    private static final TextColor UNEXPLORED = NamedTextColor.GRAY;
    private static final TextColor HERE = NamedTextColor.WHITE;
    private static final TextColor PARTY = NamedTextColor.AQUA;
    private static final TextColor CLEARED = NamedTextColor.DARK_GREEN;
    private static final TextColor FIGHT = NamedTextColor.RED;
    private static final TextColor SHOP = NamedTextColor.YELLOW;
    private static final TextColor TREASURE = NamedTextColor.GOLD;
    private static final TextColor SECRET = NamedTextColor.LIGHT_PURPLE;
    private static final TextColor BOSS = NamedTextColor.DARK_RED;

    private CoreMinimap() {
    }

    /**
     * Adds the map's rows to {@code lines}.
     *
     * @param here  the room the viewer stands in, or null
     * @param party rooms other standing members of the party are in
     */
    static void render(DungeonRun run, @org.jetbrains.annotations.Nullable Room here, Set<Room> party, List<Component> lines) {
        List<Room> rooms = run.rooms;
        if (rooms.isEmpty()) {
            return;
        }
        Set<Room> known = known(rooms);
        Bounds bounds = bounds(rooms, known);
        int width = bounds.columns;
        Room[][] grid = new Room[bounds.rows][width];
        for (Room room : known) {
            grid[room.gz - bounds.z][room.gx - bounds.x] = room;
        }
        for (Room[] row : grid) {
            TextComponent.Builder line = Component.text();
            // Neighbouring cells of one colour go out as one component.
            TextColor runColor = null;
            int runLength = 0;
            for (int x = 0; x <= width; x++) {
                TextColor color = x < width ? color(row[x], here, party) : null;
                if (runLength > 0 && !runColor.equals(color)) {
                    line.append(Component.text(CELL.repeat(runLength), runColor));
                    runLength = 0;
                }
                runColor = color;
                runLength++;
            }
            lines.add(line.build());
        }
    }

    /** The part of the grid the map covers, from its first column and row on. */
    record Bounds(int x, int z, int columns, int rows) {
    }

    /** What the map covers: every ordinary room, explored or not, and the known secret rooms. */
    static Bounds bounds(List<Room> rooms, Set<Room> known) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Room room : rooms) {
            // An undiscovered secret room must not give itself away by widening the map.
            if (room.type == RoomType.SECRET && !known.contains(room)) {
                continue;
            }
            minX = Math.min(minX, room.gx);
            maxX = Math.max(maxX, room.gx);
            minZ = Math.min(minZ, room.gz);
            maxZ = Math.max(maxZ, room.gz);
        }
        return new Bounds(minX, minZ, maxX - minX + 1, maxZ - minZ + 1);
    }

    /**
     * Where the party is on the viewer's map.
     *
     * @param here  the room the viewer stands in, or looks at while down; null outside of any
     * @param party the rooms other standing members are in
     */
    record Positions(@org.jetbrains.annotations.Nullable Room here, Set<Room> party) {
    }

    /** Finds everyone on the floor and marks the rooms the party stands in as visited. */
    static Positions locate(DungeonRun run, Player viewer, List<Player> members) {
        Room here = null;
        Set<Room> party = new HashSet<>();
        for (Player member : members) {
            PlayerState state = run.states.get(member.getUniqueId());
            Room room = run.roomAt(member.getLocation());
            if (room == null || state == null) {
                continue;
            }
            if (member.equals(viewer)) {
                // Someone who is down watches a party member, so "here" is the room they are looking at.
                here = room;
            } else if (!state.down) {
                party.add(room);
            }
            // Inside the walls: a step into the doorway is not a visit yet.
            if (!state.down && room.contains(member.getLocation())) {
                room.visited = true;
            }
        }
        return new Positions(here, party);
    }

    /** The rooms the party has stood in and the ones behind their open doorways. */
    static Set<Room> known(List<Room> rooms) {
        Set<Room> known = new HashSet<>();
        for (Room room : rooms) {
            if (room.revealed) {
                known.add(room);
            }
            if (!room.visited) {
                continue;
            }
            known.add(room);
            for (Dir dir : room.doors) {
                if (room.hidden.contains(dir)) {
                    continue;
                }
                for (Room other : rooms) {
                    if (other.gx == room.gx + dir.dx && other.gz == room.gz + dir.dz) {
                        known.add(other);
                    }
                }
            }
        }
        return known;
    }

    private static TextColor color(@org.jetbrains.annotations.Nullable Room room, @org.jetbrains.annotations.Nullable Room here,
                                   Set<Room> party) {
        if (room == null) {
            return EMPTY;
        }
        if (room == here) {
            return HERE;
        }
        if (party.contains(room)) {
            return PARTY;
        }
        if (!room.visited) {
            return room.revealed ? SECRET : UNEXPLORED;
        }
        return switch (room.type) {
            case SHOP -> SHOP;
            case TREASURE -> TREASURE;
            case SECRET -> SECRET;
            case BOSS -> room.state == Room.State.CLEARED ? CLEARED : BOSS;
            case COMBAT -> room.state == Room.State.CLEARED ? CLEARED : FIGHT;
            case START -> CLEARED;
        };
    }
}
