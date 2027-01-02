package moe.mchdf.util.dungeon;

import org.bukkit.NamespacedKey;

/**
 * Persistent-data keys shared by the dungeon's modules. A module's private keys live in its own files; these
 * are the ones more than one module reads.
 */
final class DungeonKeys {

    /** On every mob the dungeon spawned (wave mobs, bosses, summons, allies): its kind id, a string. */
    static final NamespacedKey MOB = new NamespacedKey("mcutil", "dungeon_mob");
    /** On every dungeon mob and dropped silver: the {@link DungeonRun#id} it belongs to, an int. */
    static final NamespacedKey RUN = new NamespacedKey("mcutil", "dungeon_run");
    /** On a floor boss (and a boss's second body, like a rider): a boolean. */
    static final NamespacedKey BOSS = new NamespacedKey("mcutil", "dungeon_boss");
    /** On an elite mob: a boolean. */
    static final NamespacedKey ELITE = new NamespacedKey("mcutil", "dungeon_elite");
    /** On summons, split pieces and copies: no silver, no drops, no kill effects chained from them. A boolean. */
    static final NamespacedKey NO_REWARD = new NamespacedKey("mcutil", "dungeon_no_reward");
    /** On a mob that fights for the players (wolves, a freed companion): a boolean. */
    static final NamespacedKey ALLY = new NamespacedKey("mcutil", "dungeon_ally");
    /**
     * On a dungeon item next to {@link DungeonItems#TAG}: which one it is (a consumable id, a relic id), a
     * string. The tag says the kind ("consumable", "weapon", "relic", ...); this says which.
     */
    static final NamespacedKey ITEM_ID = new NamespacedKey("mcutil", "dungeon_item_id");
    /**
     * On the unseen arrow a resonance cannon's sound wave hits through (see {@link WeaponResonance}): "wave"
     * for the shot, "echo" for its echo. A string.
     */
    static final NamespacedKey RESONANCE = new NamespacedKey("mcutil", "dungeon_resonance");
    /**
     * On the unseen arrow a dagger hits through (see {@link WeaponDaggers}): "throw" when it was thrown, "back" when it
     * is the first to hit the mob on the way back, "again" for what hits it after that. A string.
     */
    static final NamespacedKey DAGGER = new NamespacedKey("mcutil", "dungeon_dagger");
    /**
     * On a body that stands for something only the MCUtil mod draws ({@link BossFight#ghost}): no mob to anything in
     * the dungeon and unknown to every client, but tridents, daggers and the resonance cannon hit it. A boolean.
     */
    static final NamespacedKey GHOST = new NamespacedKey("mcutil", "dungeon_ghost");

    private DungeonKeys() {
    }
}
