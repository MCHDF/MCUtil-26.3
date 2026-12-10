package moe.mchdf.util.offline;

import moe.mchdf.util.nbt.Nbt;
import moe.mchdf.util.nbt.Nbt.NbtList;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads and writes the inventory and ender chest of an offline player's .dat file.
 * Only files saved by the current server version are handled, so item data never
 * needs to be converted between versions on write.
 */
public final class PlayerDataFile {

    /** Equipment keys in the player file, in the order shown in the GUI. */
    public static final String[] EQUIPMENT_KEYS = {"head", "chest", "legs", "feet", "offhand"};
    public static final int MAIN_SIZE = 36;
    public static final int ENDER_SIZE = 27;

    private final Path path;
    private final Map<String, Object> root;
    private final int dataVersion;

    private PlayerDataFile(Path path, Map<String, Object> root, int dataVersion) {
        this.path = path;
        this.root = root;
        this.dataVersion = dataVersion;
    }

    /** Returns the file, or {@code null} if the player has no saved data. */
    public static Path locate(UUID id) {
        World main = Bukkit.getWorlds().getFirst();
        String fileName = id + ".dat";
        // Walk up from the main world folder: newer layouts keep it in players/data, older in playerdata.
        File dir = main.getWorldFolder().getAbsoluteFile();
        for (int depth = 0; dir != null && depth < 5; depth++, dir = dir.getParentFile()) {
            for (String sub : new String[]{"players/data", "playerdata"}) {
                Path candidate = dir.toPath().resolve(sub).resolve(fileName);
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    public static PlayerDataFile read(Path path) throws IOException {
        Map<String, Object> root;
        try (InputStream in = Files.newInputStream(path)) {
            root = Nbt.readCompressed(in);
        }
        int dataVersion = root.get("DataVersion") instanceof Number n ? n.intValue() : -1;
        return new PlayerDataFile(path, root, dataVersion);
    }

    /** True if the file was written by this server version and can be edited safely. */
    public boolean isCurrentVersion() {
        return dataVersion == Bukkit.getUnsafe().getDataVersion();
    }

    public int dataVersion() {
        return dataVersion;
    }

    // ---- inventory -------------------------------------------------------------------

    /** Main inventory slots 0-35. */
    public ItemStack[] mainInventory() throws IOException {
        return slotted(listOf("Inventory"), MAIN_SIZE);
    }

    /** head, chest, legs, feet, offhand. */
    public ItemStack[] equipment() throws IOException {
        ItemStack[] items = new ItemStack[EQUIPMENT_KEYS.length];
        Map<String, Object> equipment = compoundOf("equipment");
        for (int i = 0; i < EQUIPMENT_KEYS.length; i++) {
            if (equipment.get(EQUIPMENT_KEYS[i]) instanceof Map<?, ?> tag) {
                items[i] = toItem(cast(tag));
            }
        }
        return items;
    }

    public ItemStack[] enderChest() throws IOException {
        return slotted(listOf("EnderItems"), ENDER_SIZE);
    }

    public void setMainInventory(ItemStack[] items) throws IOException {
        // Keep entries outside 0-35 untouched, replace the rest.
        List<Object> kept = new ArrayList<>();
        for (Object entry : listOf("Inventory")) {
            int slot = slotOf(entry);
            if (slot < 0 || slot >= MAIN_SIZE) {
                kept.add(entry);
            }
        }
        kept.addAll(toSlotted(items));
        root.put("Inventory", new NbtList((byte) 10, kept));
    }

    public void setEquipment(ItemStack[] items) throws IOException {
        Map<String, Object> equipment = compoundOf("equipment");
        for (int i = 0; i < EQUIPMENT_KEYS.length; i++) {
            if (isEmpty(items[i])) {
                equipment.remove(EQUIPMENT_KEYS[i]);
            } else {
                equipment.put(EQUIPMENT_KEYS[i], fromItem(items[i]));
            }
        }
        if (equipment.isEmpty()) {
            root.remove("equipment");
        } else {
            root.put("equipment", equipment);
        }
    }

    public void setEnderChest(ItemStack[] items) throws IOException {
        root.put("EnderItems", new NbtList((byte) 10, toSlotted(items)));
    }

    /** Writes atomically, keeping the previous file as .dat_mcutil_bak. */
    public void save() throws IOException {
        Path tmp = path.resolveSibling(path.getFileName() + ".mcutil_tmp");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            Nbt.writeCompressed(root, out);
        }
        Files.copy(path, path.resolveSibling(path.getFileName() + "_mcutil_bak"), StandardCopyOption.REPLACE_EXISTING);
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    // ---- helpers ---------------------------------------------------------------------

    private ItemStack[] slotted(List<Object> list, int size) throws IOException {
        ItemStack[] items = new ItemStack[size];
        for (Object entry : list) {
            int slot = slotOf(entry);
            if (slot >= 0 && slot < size) {
                items[slot] = toItem(cast((Map<?, ?>) entry));
            }
        }
        return items;
    }

    private List<Object> toSlotted(ItemStack[] items) throws IOException {
        List<Object> list = new ArrayList<>();
        for (int slot = 0; slot < items.length; slot++) {
            if (!isEmpty(items[slot])) {
                Map<String, Object> tag = fromItem(items[slot]);
                tag.put("Slot", (byte) slot);
                list.add(tag);
            }
        }
        return list;
    }

    private ItemStack toItem(Map<String, Object> tag) throws IOException {
        Map<String, Object> copy = new LinkedHashMap<>(tag);
        copy.remove("Slot");
        copy.put("DataVersion", dataVersion);
        return ItemStack.deserializeBytes(Nbt.writeCompressed(copy));
    }

    private static Map<String, Object> fromItem(ItemStack item) throws IOException {
        Map<String, Object> tag = Nbt.readCompressed(item.serializeAsBytes());
        tag.remove("DataVersion");
        return tag;
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.isEmpty();
    }

    private static int slotOf(Object entry) {
        return entry instanceof Map<?, ?> map && map.get("Slot") instanceof Number n ? n.intValue() : -1;
    }

    private List<Object> listOf(String key) {
        return root.get(key) instanceof NbtList list ? list.values() : List.of();
    }

    private Map<String, Object> compoundOf(String key) {
        return root.get(key) instanceof Map<?, ?> map ? new LinkedHashMap<>(cast(map)) : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }
}
