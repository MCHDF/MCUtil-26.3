package moe.mchdf.util.dungeon;

import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * What the rest of the plugin needs to know about the dungeon: whether a player or a world is inside it.
 * In the dungeon the charms don't fire, /home and the footstep scroll are refused and the guardian spirit leaves.
 */
public final class Dungeons {

    /** The dedicated void world all dungeon runs are built in. */
    public static final String WORLD_NAME = "mcutil_dungeon";

    private Dungeons() {
    }

    public static boolean isDungeonWorld(World world) {
        return world.getName().equals(WORLD_NAME);
    }

    public static boolean inDungeon(Player player) {
        return isDungeonWorld(player.getWorld());
    }
}
