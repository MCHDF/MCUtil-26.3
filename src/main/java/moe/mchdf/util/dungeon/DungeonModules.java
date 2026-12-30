package moe.mchdf.util.dungeon;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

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
        modules.add(new ModHud(api));
        modules.add(new ModMap(api));
        modules.add(new ModGear(api));
        // Last: it records what the others have settled. Without dungeon.db the dungeon still runs, unrecorded.
        try {
            modules.add(new RecordModule(api));
        } catch (RuntimeException e) {
            api.plugin().getLogger().log(Level.SEVERE, "Dungeon records are off: dungeon.db could not be opened", e);
        }
        return modules;
    }
}
