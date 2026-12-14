package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The one-row choice window of a secret room's object (the altar, the campfire). {@link SecretModule}
 * cancels every click in it and passes the chosen option to the room.
 */
final class SecretMenu implements InventoryHolder {

    /** Where the options sit, in order. */
    private static final int[] SLOTS = {2, 4, 6};

    final SecretRoom room;
    final UUID player;
    private Inventory inventory;

    private SecretMenu(SecretRoom room, UUID player) {
        this.room = room;
        this.player = player;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    /** Opens the window with up to three options. */
    static void open(SecretRoom room, Player player, String title, ItemStack... options) {
        SecretMenu menu = new SecretMenu(room, player.getUniqueId());
        menu.inventory = Bukkit.createInventory(menu, 9, Component.text(title));
        for (int i = 0; i < options.length && i < SLOTS.length; i++) {
            menu.inventory.setItem(SLOTS[i], options[i]);
        }
        player.openInventory(menu.inventory);
    }

    /** The index of the option in the slot, or -1. */
    static int option(int slot) {
        for (int i = 0; i < SLOTS.length; i++) {
            if (SLOTS[i] == slot) {
                return i;
            }
        }
        return -1;
    }

    /** A labelled option. */
    static ItemStack icon(Material type, String name, TextColor color, String... lore) {
        ItemStack item = new ItemStack(type);
        item.editMeta(meta -> {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lines);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        });
        return item;
    }

    /** An option that can't be chosen right now, with the reason. */
    static ItemStack locked(String name, String reason) {
        return icon(Material.BARRIER, name, NamedTextColor.DARK_GRAY, "지금은 고를 수 없어요.", reason);
    }
}
