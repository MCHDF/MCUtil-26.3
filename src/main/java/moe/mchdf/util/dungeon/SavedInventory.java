package moe.mchdf.util.dungeon;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The survival state a player leaves at the dungeon door: inventory, armor, off-hand, cursor item, experience,
 * health, hunger, effects, position and game mode, written to {@code plugins/util/dungeon/saved/<uuid>.yml}
 * before anything is cleared. The file is the "in the dungeon" mark: while it exists the player's real
 * inventory is the one in the file, and a player who joins with a file left over (quit or crash mid-run)
 * is restored from it.
 */
final class SavedInventory {

    private final Plugin plugin;
    private final File folder;

    SavedInventory(Plugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "dungeon/saved");
        if (!folder.isDirectory() && !folder.mkdirs()) {
            plugin.getLogger().warning("Could not create " + folder);
        }
    }

    private File file(UUID player) {
        return new File(folder, player + ".yml");
    }

    boolean exists(UUID player) {
        return file(player).isFile();
    }

    /**
     * Saves the player's state, then empties it for the dungeon. Returns false (and changes nothing) when the
     * file can't be written, so nobody enters without a way back.
     */
    boolean saveAndClear(Player player) {
        // Closing first puts the crafting grid's items back; a held cursor item is saved on its own.
        player.closeInventory();
        YamlConfiguration data = new YamlConfiguration();
        data.set("inventory", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(player.getInventory().getContents())));
        ItemStack cursor = player.getItemOnCursor();
        if (!cursor.isEmpty()) {
            data.set("cursor", Base64.getEncoder().encodeToString(cursor.serializeAsBytes()));
        }
        data.set("xp", player.calculateTotalExperiencePoints());
        data.set("health", player.getHealth());
        data.set("food", player.getFoodLevel());
        data.set("saturation", (double) player.getSaturation());
        data.set("gamemode", player.getGameMode().name());
        data.set("effects", new ArrayList<>(player.getActivePotionEffects()));
        Location loc = player.getLocation();
        data.set("world", loc.getWorld().getUID().toString());
        data.set("x", loc.getX());
        data.set("y", loc.getY());
        data.set("z", loc.getZ());
        data.set("yaw", (double) loc.getYaw());
        data.set("pitch", (double) loc.getPitch());
        try {
            data.save(file(player.getUniqueId()));
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save the inventory of " + player.getName() + " for the dungeon", e);
            return false;
        }
        player.setItemOnCursor(null);
        clear(player);
        return true;
    }

    /** Wipes whatever the player carries and has on them: used on entry and before restoring. */
    private static void clear(Player player) {
        player.getInventory().clear();
        player.setItemOnCursor(null);
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        player.setExperienceLevelAndProgress(0);
        player.setFireTicks(0);
        player.setFallDistance(0);
        player.setAbsorptionAmount(0);
    }

    /** Where the player was when they entered, or the main world's spawn when that world is gone. */
    Location location(UUID player) {
        YamlConfiguration data = YamlConfiguration.loadConfiguration(file(player));
        World world = null;
        try {
            world = Bukkit.getWorld(UUID.fromString(data.getString("world", "")));
        } catch (IllegalArgumentException ignored) {
            // falls back to the main world below
        }
        if (world == null) {
            return Bukkit.getWorlds().getFirst().getSpawnLocation();
        }
        return new Location(world, data.getDouble("x"), data.getDouble("y"), data.getDouble("z"),
                (float) data.getDouble("yaw"), (float) data.getDouble("pitch"));
    }

    /**
     * Throws away the dungeon inventory and puts the saved state back, returning the player to where they
     * entered ({@code teleport} false when a respawn is already taking them there). Returns the saved cursor
     * item, which the caller hands out, or null. Does nothing without a file.
     */
    ItemStack restore(Player player, boolean teleport) {
        File file = file(player.getUniqueId());
        if (!file.isFile()) {
            return null;
        }
        YamlConfiguration data = YamlConfiguration.loadConfiguration(file);
        player.closeInventory();
        clear(player);
        if (teleport) {
            player.teleport(location(player.getUniqueId()));
        }
        try {
            player.setGameMode(GameMode.valueOf(data.getString("gamemode", "SURVIVAL")));
        } catch (IllegalArgumentException e) {
            player.setGameMode(GameMode.SURVIVAL);
        }
        String inventory = data.getString("inventory");
        if (inventory != null) {
            ItemStack[] contents = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(inventory));
            player.getInventory().setContents(contents);
        }
        player.setExperienceLevelAndProgress(data.getInt("xp"));
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        double max = maxHealth == null ? 20 : maxHealth.getValue();
        if (!player.isDead()) {
            player.setHealth(Math.clamp(data.getDouble("health", 20), 1, max));
        }
        player.setFoodLevel(data.getInt("food", 20));
        player.setSaturation((float) data.getDouble("saturation", 5));
        List<?> effects = data.getList("effects", List.of());
        for (Object effect : effects) {
            if (effect instanceof PotionEffect potion) {
                player.addPotionEffect(potion);
            }
        }
        ItemStack cursor = null;
        String encoded = data.getString("cursor");
        if (encoded != null) {
            cursor = ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded));
        }
        if (!file.delete()) {
            plugin.getLogger().warning("Could not delete " + file + "; the player would be restored again on join");
        }
        return cursor;
    }
}
