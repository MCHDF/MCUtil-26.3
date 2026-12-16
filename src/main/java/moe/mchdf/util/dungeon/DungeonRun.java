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
    /** Party size the difficulty is scaled to: the entry's, then the players still inside when someone leaves. */
    int partySize;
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
    /**
     * An admin's practice entry ({@link CorePractice}): one closed room, things given and spawned by hand, no
     * rewards, no exit vote, and a lethal hit only refills the health.
     */
    boolean practice;
    /** The last floor's boss is dead and the party is choosing between returning and the next run. */
    boolean runCleared;
    BossBar bossBar;

    /** Floor bosses beaten in the run in progress: one normal seal each for a player who fails or gives up. */
    int bossesBeaten;
    /** Counts players going down, to revive them in that order. */
    int downCounter;
    /** Batches of rooms of this entry still being emptied; the slot is free only when none is left. */
    int clearing;
    /** The rooms of the floor being built, until the party is moved to it. */
    List<Room> building = List.of();
    /** Chunks of the dungeon world this entry keeps loaded until its slot is free again (x and z packed). */
    final java.util.Set<Long> tickets = new java.util.HashSet<>();
    /** Base silver handed to the party on the current floor, by source, to check the income split. */
    final Map<DungeonApi.SilverSource, Integer> income = new java.util.EnumMap<>(DungeonApi.SilverSource.class);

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
