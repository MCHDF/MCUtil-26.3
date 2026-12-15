package moe.mchdf.util.custom;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Binding of gacha items, seals and shards to the player who received them. A bound item can't be handed to
 * anyone else: the listeners keep other players from picking it up, taking it out of a container or using it.
 * Items of the same kind bound to the same player still stack.
 */
public final class Bound {

    private Bound() {
    }

    public static void bind(ItemStack item, UUID owner, String ownerName) {
        item.editPersistentDataContainer(data -> {
            data.set(Keys.OWNER, PersistentDataType.STRING, owner.toString());
            data.set(Keys.OWNER_NAME, PersistentDataType.STRING, ownerName);
        });
        CustomItem.refreshLore(item);
    }

    /** Takes the binding off: the item belongs to anyone again, as before it was first handed out. */
    public static void unbind(ItemStack item) {
        item.editPersistentDataContainer(data -> {
            data.remove(Keys.OWNER);
            data.remove(Keys.OWNER_NAME);
        });
        CustomItem.refreshLore(item);
    }

    /** The owner of a bound item, or null for an unbound one. */
    public static @Nullable UUID owner(@Nullable ItemStack item) {
        if (item == null || item.isEmpty()) {
            return null;
        }
        String owner = item.getPersistentDataContainer().get(Keys.OWNER, PersistentDataType.STRING);
        try {
            return owner == null ? null : UUID.fromString(owner);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** True when the item belongs to someone other than {@code player}. Unbound items belong to anyone. */
    public static boolean isOthers(@Nullable ItemStack item, Player player) {
        UUID owner = owner(item);
        return owner != null && !owner.equals(player.getUniqueId());
    }
}
