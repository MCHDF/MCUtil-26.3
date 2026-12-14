package moe.mchdf.util.custom;

import moe.mchdf.util.store.PlayerStore;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.Base64;
import java.util.UUID;

/**
 * The backpacks' server-side state. A backpack item holds only its owner, its slot (1 or 2) and a generation;
 * the 36 stacks live in the owner's {@link PlayerStore} file under {@code backpack.<slot>}. Issuing a backpack
 * into a slot raises the slot's generation, so an older item of that slot (a copy, a lost one) opens nothing.
 */
public final class Backpacks {

    public static final int SLOTS = 2;
    public static final int SIZE = 36;

    private Backpacks() {
    }

    /** A new backpack engraved to {@code owner} in their first free slot, or null when both are taken. */
    public static @Nullable ItemStack issue(PlayerStore store, Player owner) {
        YamlConfiguration data = store.data(owner.getUniqueId());
        for (int slot = 1; slot <= SLOTS; slot++) {
            if (data.getBoolean("backpack." + slot + ".active")) {
                continue;
            }
            int generation = data.getInt("backpack." + slot + ".gen") + 1;
            data.set("backpack." + slot + ".gen", generation);
            data.set("backpack." + slot + ".active", true);
            data.set("backpack." + slot + ".items", null);
            store.save(owner.getUniqueId());
            ItemStack item = CustomItem.BACKPACK.create(1);
            int finalSlot = slot;
            item.editPersistentDataContainer(pdc -> {
                pdc.set(Keys.BACKPACK_SLOT, PersistentDataType.INTEGER, finalSlot);
                pdc.set(Keys.BACKPACK_GEN, PersistentDataType.INTEGER, generation);
            });
            Bound.bind(item, owner.getUniqueId(), owner.getName());
            return item;
        }
        return null;
    }

    public static int slot(ItemStack backpack) {
        return backpack.getPersistentDataContainer().getOrDefault(Keys.BACKPACK_SLOT, PersistentDataType.INTEGER, 0);
    }

    /** Whether this item is the current backpack of its slot (not a void older generation). */
    public static boolean isCurrent(PlayerStore store, ItemStack backpack) {
        UUID owner = Bound.owner(backpack);
        int slot = slot(backpack);
        if (owner == null || slot < 1 || slot > SLOTS) {
            return false;
        }
        YamlConfiguration data = store.data(owner);
        return data.getBoolean("backpack." + slot + ".active") && data.getInt("backpack." + slot + ".gen")
                == backpack.getPersistentDataContainer().getOrDefault(Keys.BACKPACK_GEN, PersistentDataType.INTEGER, -1);
    }

    /** The slot's stored stacks (always {@link #SIZE} long, nulls for empty). */
    public static ItemStack[] contents(PlayerStore store, UUID owner, int slot) {
        String encoded = store.data(owner).getString("backpack." + slot + ".items");
        ItemStack[] contents = new ItemStack[SIZE];
        if (encoded != null) {
            ItemStack[] stored = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(encoded));
            System.arraycopy(stored, 0, contents, 0, Math.min(stored.length, SIZE));
        }
        return contents;
    }

    public static void setContents(PlayerStore store, UUID owner, int slot, ItemStack[] contents) {
        store.data(owner).set("backpack." + slot + ".items",
                Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(contents)));
        store.save(owner);
    }

    public static boolean isEmpty(PlayerStore store, ItemStack backpack) {
        UUID owner = Bound.owner(backpack);
        if (owner == null) {
            return true;
        }
        for (ItemStack item : contents(store, owner, slot(backpack))) {
            if (item != null && !item.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** Frees the slot (the backpack was taken apart): it leaves the engraving list and its contents are dropped. */
    public static void revoke(PlayerStore store, UUID owner, int slot) {
        YamlConfiguration data = store.data(owner);
        data.set("backpack." + slot + ".active", false);
        data.set("backpack." + slot + ".items", null);
        store.save(owner);
    }

    /** How many backpacks are engraved to the player. */
    public static int count(PlayerStore store, UUID owner) {
        int count = 0;
        for (int slot = 1; slot <= SLOTS; slot++) {
            if (store.data(owner).getBoolean("backpack." + slot + ".active")) {
                count++;
            }
        }
        return count;
    }
}
