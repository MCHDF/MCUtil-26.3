package moe.mchdf.util.dungeon;

import java.util.ArrayList;
import java.util.List;

/**
 * The dungeon's modules, in the order their hooks are called. Each module's constructor takes the
 * {@link DungeonApi}, sets its part of {@link Services} and its {@link RoomHandler}s.
 */
final class DungeonModules {

    private DungeonModules() {
    }

    /** Called once by {@link DungeonManager} when the dungeon starts. */
    static List<DungeonModule> create(DungeonApi api) {
        List<DungeonModule> modules = new ArrayList<>();
        return modules;
    }
}
