package moe.mchdf.util.shop;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * A shop: its name, menu icon, where its NPC stands, whose skin the NPC wears,
 * and its trades in display order.
 */
public final class Shop {

    /** The player whose skin the NPC wears. */
    public record Skin(UUID owner, String name) {
    }

    private final String id;
    private String name;
    private ItemStack icon;
    private Location location;
    private @Nullable UUID npcId;
    private @Nullable Skin skin;
    private List<Trade> trades;

    Shop(String id, String name, ItemStack icon, Location location, @Nullable UUID npcId, @Nullable Skin skin,
         List<Trade> trades) {
        this.id = id;
        this.name = name;
        this.icon = icon.clone();
        this.location = location.clone();
        this.npcId = npcId;
        this.skin = skin;
        this.trades = List.copyOf(trades);
    }

    public String id() {
        return id;
    }

    /** The name as typed, which may hold MiniMessage tags such as {@code <gold>광물 상점}. */
    public String name() {
        return name;
    }

    /** The name with its MiniMessage colors applied, for name tags, window titles and menus. */
    public Component displayName() {
        return displayName(name);
    }

    /** The name without tags: what players type after /shop and what names are compared by. */
    public String plainName() {
        return plainName(name);
    }

    static Component displayName(String raw) {
        return MiniMessage.miniMessage().deserialize(raw);
    }

    static String plainName(String raw) {
        return PlainTextComponentSerializer.plainText().serialize(displayName(raw)).strip();
    }

    void name(String name) {
        this.name = name;
    }

    public ItemStack icon() {
        return icon.clone();
    }

    void icon(ItemStack icon) {
        this.icon = icon.asOne();
    }

    public Location location() {
        return location.clone();
    }

    void location(Location location) {
        this.location = location.clone();
    }

    public @Nullable UUID npcId() {
        return npcId;
    }

    void npcId(@Nullable UUID npcId) {
        this.npcId = npcId;
    }

    /** Null for a shop made before NPCs wore skins; its NPC wears the default skin. */
    public @Nullable Skin skin() {
        return skin;
    }

    public List<Trade> trades() {
        return trades;
    }

    void trades(List<Trade> trades) {
        this.trades = List.copyOf(trades);
    }
}
