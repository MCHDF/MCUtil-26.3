package moe.mchdf.util.store;

import moe.mchdf.util.custom.CustomItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Per-player data that must be reachable while the player is offline, so it can't live on the player:
 * the claim box (수령함), which persistent gacha items they hold (for duplicates), their pull records and
 * their backpacks' contents. One YAML file per player under {@code plugins/util/players/}, cached in memory
 * and written on every change (the server is small; the files are tiny).
 *
 * Key layout: {@code claim} (list of item bytes, base64), {@code owned.<item id>} (int),
 * {@code records} (list of lines), {@code backpack.<slot>.gen|items}. Other classes may keep their own
 * sections through {@link #data} and {@link #save}.
 */
public final class PlayerStore {

    private static final int MAX_RECORDS = 200;

    private final Plugin plugin;
    private final File folder;
    private final Map<UUID, YamlConfiguration> cache = new HashMap<>();

    public PlayerStore(Plugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "players");
        if (!folder.isDirectory() && !folder.mkdirs()) {
            plugin.getLogger().warning("Could not create " + folder);
        }
    }

    /** The player's data, loaded on first use. Call {@link #save} after changing it. */
    public YamlConfiguration data(UUID player) {
        return cache.computeIfAbsent(player, id -> YamlConfiguration.loadConfiguration(file(id)));
    }

    public void save(UUID player) {
        YamlConfiguration data = cache.get(player);
        if (data == null) {
            return;
        }
        try {
            data.save(file(player));
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save player data of " + player, e);
        }
    }

    private File file(UUID player) {
        return new File(folder, player + ".yml");
    }

    // ---- claim box --------------------------------------------------------------------

    /**
     * Puts the items in the player's inventory; what doesn't fit goes to their claim box, and they are told.
     * Returns true when everything fit.
     */
    public boolean give(Player player, ItemStack... items) {
        Map<Integer, ItemStack> rest = player.getInventory().addItem(items);
        if (rest.isEmpty()) {
            return true;
        }
        rest.values().forEach(left -> addClaim(player.getUniqueId(), left));
        player.sendMessage(Component.text("인벤토리가 가득 차서 남은 아이템을 수령함으로 보냈어요. ", NamedTextColor.YELLOW)
                .append(Component.text("[/수령함]", NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/claim"))));
        return false;
    }

    /** Adds an item to the claim box of a player who may be offline. */
    public void addClaim(UUID player, ItemStack item) {
        if (item == null || item.isEmpty()) {
            return;
        }
        YamlConfiguration data = data(player);
        List<String> claim = new ArrayList<>(data.getStringList("claim"));
        claim.add(Base64.getEncoder().encodeToString(item.serializeAsBytes()));
        data.set("claim", claim);
        save(player);
    }

    public List<ItemStack> claims(UUID player) {
        List<ItemStack> items = new ArrayList<>();
        for (String encoded : data(player).getStringList("claim")) {
            try {
                items.add(ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded)));
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Unreadable claim box item of " + player, e);
            }
        }
        return items;
    }

    /** Replaces the claim box with {@code items} (what is left after the player took some out). */
    public void setClaims(UUID player, List<ItemStack> items) {
        List<String> claim = new ArrayList<>();
        for (ItemStack item : items) {
            if (item != null && !item.isEmpty()) {
                claim.add(Base64.getEncoder().encodeToString(item.serializeAsBytes()));
            }
        }
        data(player).set("claim", claim);
        save(player);
    }

    // ---- persistent items held (duplicates are judged by this record, not by the inventory) ---------

    /** How many of a persistent item the player has received and not taken apart. */
    public int owned(UUID player, CustomItem item) {
        return data(player).getInt("owned." + item.id, 0);
    }

    public void setOwned(UUID player, CustomItem item, int count) {
        data(player).set("owned." + item.id, count <= 0 ? null : count);
        save(player);
    }

    // ---- pull records -----------------------------------------------------------------

    /** Appends one line to the player's pull record, newest last; the oldest lines fall off. */
    public void addRecord(UUID player, String line) {
        YamlConfiguration data = data(player);
        List<String> records = new ArrayList<>(data.getStringList("records"));
        records.add(line);
        while (records.size() > MAX_RECORDS) {
            records.removeFirst();
        }
        data.set("records", records);
        save(player);
    }

    public List<String> records(UUID player) {
        return data(player).getStringList("records");
    }
}
