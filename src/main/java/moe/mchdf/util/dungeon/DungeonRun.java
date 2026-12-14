package moe.mchdf.util.dungeon;

import net.kyori.adventure.bossbar.BossBar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One entry into the dungeon by a party: the slot of the world it is built in, who is still inside, which run
 * (회차) and floor they are on and the rooms of that floor. Runs follow each other inside the same entry for as
 * long as the party chooses to go on.
 */
final class DungeonRun {

    /** Index of the 2000-block-wide strip of the dungeon world this entry builds in. */
    final int slot;
    /** Players still inside. Dying, giving up or quitting takes a player out for good. */
    final List<UUID> members = new ArrayList<>();
    /** Party size at entry; difficulty keeps to it even when someone drops out. */
    final int partySize;
    final Map<UUID, PlayerState> states = new HashMap<>();

    /** Tells this entry's mobs and silver from another party's ({@link DungeonKeys#RUN}); the slot, for now. */
    final int id;
    /** Seeds everything that must not change when it is looked at again (offers, shop stock). */
    final long seed = java.util.concurrent.ThreadLocalRandom.current().nextLong();

    /** 1-based run (회차) and the floor within it. */
    int run = 1;
    int floor = 0;
    int floorsInRun;
    /** Depth D: floors entered in this entry, counted across runs. 1 on the first floor. See {@link Depth}. */
    int depth;
    /** Floors built so far in this entry; its parity picks the Y level, so two floors never overlap. */
    int floorsBuilt;
    List<Room> rooms = new ArrayList<>();
    /** The floor's rooms are being placed or the party is being moved; no room logic runs meanwhile. */
    boolean busy = true;
    /** The last floor's boss is dead and the party is choosing between returning and the next run. */
    boolean runCleared;
    BossBar bossBar;

    DungeonRun(int slot, int partySize) {
        this.slot = slot;
        this.id = slot;
        this.partySize = partySize;
    }

    Room roomAt(org.bukkit.Location location) {
        for (Room room : rooms) {
            if (room.boxContains(location)) {
                return room;
            }
        }
        return null;
    }

    Room start() {
        return rooms.getFirst();
    }
}
