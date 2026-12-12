package moe.mchdf.util.shop;

import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** A villager shop: its name, menu icon, where its villager stands, and its trades in display order. */
public final class Shop {

    private final String id;
    private String name;
    private ItemStack icon;
    private Location location;
    private @Nullable UUID villagerId;
    private List<Trade> trades;

    Shop(String id, String name, ItemStack icon, Location location, @Nullable UUID villagerId, List<Trade> trades) {
        this.id = id;
        this.name = name;
        this.icon = icon.clone();
        this.location = location.clone();
        this.villagerId = villagerId;
        this.trades = List.copyOf(trades);
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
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

    public @Nullable UUID villagerId() {
        return villagerId;
    }

    void villagerId(@Nullable UUID villagerId) {
        this.villagerId = villagerId;
    }

    public List<Trade> trades() {
        return trades;
    }

    void trades(List<Trade> trades) {
        this.trades = List.copyOf(trades);
    }
}
