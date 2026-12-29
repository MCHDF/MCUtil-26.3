package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The floor's map, the lines about the run and the cards of floors for players who have the MCUtil mod: the same
 * facts the sidebar ({@link CoreSidebar}, {@link CoreMinimap}) and the floor titles give everyone else, no more.
 */
final class ModMap implements DungeonModule {

    private final DungeonApi api;
    /** The last room each player was really in, for as long as they stand in the doorway of one nobody knows. */
    private final Map<UUID, Room> last = new HashMap<>();

    ModMap(DungeonApi api) {
        this.api = api;
    }

    /**
     * Shows the player the mod's card for a floor in place of the title: {@code kind} as in {@link Wire.Card}. False
     * if they don't have the mod and need the title.
     */
    static boolean card(Player player, DungeonRun run, String kind, String sub) {
        if (!ModLink.has(player)) {
            return false;
        }
        boolean awakened = kind.equals("floor") && run.floor == 1 && BossModule.awakenedRun(run);
        // Takes away the title that said the floor is being built.
        player.clearTitle();
        ModLink.send(player, new Wire.Card(kind, run.run, run.floor, run.floorsInRun, run.depth, awakened,
                awakened ? BossModule.awakenedLine(run) : sub));
        return true;
    }

    @Override
    public void view(DungeonRun run, Player player, PlayerState state) {
        // While a floor is being built the run already counts it, but the party still stands on the one before.
        if (run.busy || run.rooms.isEmpty()) {
            return;
        }
        ModLink.state(player, floor(run, player));
        Services.Treasures treasures = Services.treasures;
        ModLink.state(player, new Wire.Info(run.run, run.floor, run.floorsInRun, run.depth,
                treasures == null ? null : treasures.boon(player), treasures == null ? null : treasures.curse(player),
                treasures == null ? 0 : treasures.discountTokens(player), state.down));
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        last.remove(player.getUniqueId());
    }

    private Wire.Floor floor(DungeonRun run, Player player) {
        CoreMinimap.Positions positions = CoreMinimap.locate(run, player, api.players(run));
        Set<Room> seen = CoreMinimap.known(run.rooms);
        List<Room> known = new ArrayList<>(seen);
        // Always in the floor's order, so that the same map makes the same message.
        known.sort(Comparator.comparingInt(run.rooms::indexOf));
        Room here = positions.here();
        if (here != null && here.visited) {
            last.put(player.getUniqueId(), here);
        } else {
            here = last.get(player.getUniqueId());
        }
        CoreMinimap.Bounds bounds = CoreMinimap.bounds(run.rooms, seen);
        List<Wire.Room> rooms = new ArrayList<>();
        for (Room room : known) {
            rooms.add(room(run, room));
        }
        List<Integer> party = positions.party().stream().map(known::indexOf).filter(index -> index >= 0).sorted().toList();
        return new Wire.Floor(run.floorsBuilt, bounds.x(), bounds.z(), bounds.columns(), bounds.rows(), rooms, known.indexOf(here), party);
    }

    /** What the party may know of a room: of one nobody has been in only that it is there, or that the bell found it. */
    private static Wire.Room room(DungeonRun run, Room room) {
        StringBuilder doors = new StringBuilder();
        StringBuilder shut = new StringBuilder();
        for (Dir dir : room.doors) {
            if (room.hidden.contains(dir) || !room.visited && !leadsBack(run, room, dir)) {
                continue;
            }
            char letter = dir.name().charAt(0);
            doors.append(letter);
            if (room.visited && (room.state == Room.State.FIGHTING || room.sealed.contains(dir))) {
                shut.append(letter);
            }
        }
        String type = room.visited || room.revealed ? room.type.name() : null;
        return new Wire.Room(room.gx, room.gz, type, room.visited, room.state == Room.State.CLEARED, doors.toString(), shut.toString());
    }

    /** Whether the doorway leads to a room somebody has been in; any other would tell what lies farther on. */
    private static boolean leadsBack(DungeonRun run, Room room, Dir dir) {
        Room beyond = FloorPlan.at(run.rooms, room.gx + dir.dx, room.gz + dir.dz);
        return beyond != null && beyond.visited;
    }
}
