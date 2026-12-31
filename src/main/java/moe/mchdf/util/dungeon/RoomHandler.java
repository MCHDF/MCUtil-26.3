package moe.mchdf.util.dungeon;

import org.bukkit.entity.Player;

import java.util.List;

/**
 * What stands and happens in the rooms of one {@link RoomType}. One handler per type, set in
 * {@link Services#handlers}: combat rooms belong to the mob module, the boss room to the boss module,
 * treasure, shop and secret rooms to theirs. The core builds the room's blocks (walls, floor, doors, the
 * decoration of the floor's theme) and drives the calls below.
 *
 * Entities a handler spawns for a room go through {@link DungeonApi#track}, so the core removes them when
 * the floor is cleared. A handler may place blocks strictly inside the room's walls; the core wipes the
 * whole box afterwards.
 */
interface RoomHandler {

    /**
     * The floor has been laid out but nothing is built yet. Choose what this room will be (its
     * {@link Room#kind}, anything in {@link Room#data}). Called once per room of the handler's type, in
     * layout order, so a handler can keep two rooms of a floor different.
     */
    default void plan(DungeonRun run, Room room) {
    }

    /** The room's blocks stand. Furnish it: displays, interactions, an NPC, a few blocks. */
    default void built(DungeonRun run, Room room) {
    }

    /**
     * Every 10 ticks while the floor stands and the room is not in a fight.
     *
     * @param inside the players on their feet who are inside the room's walls right now
     */
    default void tick(DungeonRun run, Room room, List<Player> inside, int now) {
    }

    /**
     * Fight rooms only (combat and boss): the party is inside and the doors have just locked. Spawn the
     * first wave or the boss; add the mobs that must die to {@link Room#mobs}.
     */
    default void fightStart(DungeonRun run, Room room, List<Player> players) {
    }

    /**
     * Fight rooms only: every 10 ticks while the room is locked. Run waves, pull stuck mobs back, drive the
     * boss. Return true once the fight is won; the core then opens the doors and calls
     * {@link DungeonModule#onRoomCleared} (and {@link DungeonModule#onBossDefeated} for the boss room).
     */
    default boolean fightTick(DungeonRun run, Room room, List<Player> players, int now) {
        return true;
    }

    /**
     * The room is going away (next floor, or the entry ended). Tracked entities are removed by the core
     * right after; cancel tasks and forget records here.
     */
    default void removed(DungeonRun run, Room room) {
    }
}
