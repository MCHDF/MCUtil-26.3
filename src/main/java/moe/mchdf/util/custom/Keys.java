package moe.mchdf.util.custom;

import org.bukkit.NamespacedKey;

/** Persistent data keys that more than one class reads. All live in the {@code mcutil} namespace. */
public final class Keys {

    // ---- on items ---------------------------------------------------------------------
    /** UUID (string) of the player a gacha item, seal or shard is bound to. */
    public static final NamespacedKey OWNER = key("owner");
    /** That player's name when the item was bound, for the lore. */
    public static final NamespacedKey OWNER_NAME = key("owner_name");
    /** Integer: what is left of the hammer's or the axe's own durability (0 = broken). */
    public static final NamespacedKey TOOL_DURABILITY = key("tool_durability");
    /** Integer: experience points in an experience jar. */
    public static final NamespacedKey STORED_XP = key("stored_xp");
    /** String: display name of the animal in a capture orb, for the lore; absent when the orb is empty. */
    public static final NamespacedKey CAPTURED_NAME = key("captured_name");
    /** Boolean: a magnet charm its owner switched off; absent while it is on. */
    public static final NamespacedKey MAGNET_OFF = key("magnet_off");
    /** Integer: which of the owner's backpacks this is (1 or 2). */
    public static final NamespacedKey BACKPACK_SLOT = key("backpack_slot");
    /** Integer: the backpack's generation; an item whose generation is behind the store's is void. */
    public static final NamespacedKey BACKPACK_GEN = key("backpack_gen");

    // ---- on entities ------------------------------------------------------------------
    /** Boolean on a mob that was released from a capture orb; the guardian spirit never shoots it. */
    public static final NamespacedKey CAPTURED = key("captured");
    /** UUID (string) on an animal of the player who bred, leashed or named it. */
    public static final NamespacedKey ANIMAL_OWNER = key("animal_owner");

    // ---- on players -------------------------------------------------------------------
    /** String "worldUid;x;y;z;epochMillis": the last death that dropped the player's items (not in the dungeon). */
    public static final NamespacedKey LAST_DEATH = key("last_death");
    /** Boolean: a dungeon blessing was used; the next dungeon entry starts with a power-up pick and clears it. */
    public static final NamespacedKey DUNGEON_BLESSING = key("dungeon_blessing");

    private Keys() {
    }

    private static NamespacedKey key(String name) {
        return new NamespacedKey("mcutil", name);
    }
}
