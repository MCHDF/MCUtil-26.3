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
        // The order matters for onLethal (the first to save the player wins): a power-up's free second wind
        // goes before a fate card's, and both before the revive lantern, which is used up.
        modules.add(new PowerModule(api));
        modules.add(new SecretModule(api));
        modules.add(new TreasureModule(api));
        modules.add(new ShopModule(api));
        modules.add(new MobModule(api));
        modules.add(new BossModule(api));
        return modules;
    }
}
