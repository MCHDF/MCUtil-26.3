package moe.mchdf.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Features an admin can put under maintenance with /점검. While a feature is under maintenance, players without
 * {@link #BYPASS_PERMISSION} can't start using it; what is already under way (a dungeon run in progress) goes on.
 * The set is kept in config.yml under {@code maintenance} so it survives a restart.
 */
public final class Maintenance {

    public static final String PERMISSION = "mcutil.maintenance";
    public static final String BYPASS_PERMISSION = "mcutil.maintenance.bypass";
    private static final String CONFIG_KEY = "maintenance";

    public enum Feature {
        DUNGEON("던전", "던전은", "dungeon"),
        GACHA("가챠", "가챠는", "gacha"),
        SHOP("상점", "상점은", "shop"),
        SHARD("조각", "조각 화면은", "shard");

        public final String word;
        /** The word with its topic particle, chosen by hand. */
        public final String topic;
        public final String id;

        Feature(String word, String topic, String id) {
            this.word = word;
            this.topic = topic;
            this.id = id;
        }

        public static @Nullable Feature parse(String text) {
            String lower = text.toLowerCase(Locale.ROOT);
            for (Feature feature : values()) {
                if (feature.word.equals(text) || feature.id.equals(lower)) {
                    return feature;
                }
            }
            return null;
        }
    }

    private static @Nullable JavaPlugin plugin;
    private static final Set<Feature> active = EnumSet.noneOf(Feature.class);

    private Maintenance() {
    }

    static void load(JavaPlugin owner) {
        plugin = owner;
        active.clear();
        for (String id : owner.getConfig().getStringList(CONFIG_KEY)) {
            Feature feature = Feature.parse(id);
            if (feature != null) {
                active.add(feature);
            } else {
                owner.getLogger().warning("Unknown maintenance feature in config.yml: " + id);
            }
        }
        if (!active.isEmpty()) {
            owner.getLogger().info("Under maintenance: " + active);
        }
    }

    public static boolean isActive(Feature feature) {
        return active.contains(feature);
    }

    public static Set<Feature> active() {
        Set<Feature> copy = EnumSet.noneOf(Feature.class);
        copy.addAll(active);
        return copy;
    }

    /** Turns maintenance on or off and saves it. Returns false when nothing changed. */
    public static boolean set(Feature feature, boolean on) {
        boolean changed = on ? active.add(feature) : active.remove(feature);
        if (changed && plugin != null) {
            List<String> ids = new ArrayList<>();
            active.forEach(f -> ids.add(f.id));
            plugin.getConfig().set(CONFIG_KEY, ids);
            plugin.saveConfig();
        }
        return changed;
    }

    /** Whether this player may use the feature right now. */
    public static boolean allows(Player player, Feature feature) {
        return !active.contains(feature) || player.hasPermission(BYPASS_PERMISSION);
    }

    /**
     * Tells the player the feature is closed and returns true when it is; an admin passes with a reminder.
     * Call this where a player starts using the feature.
     */
    public static boolean blocks(Player player, Feature feature) {
        if (!active.contains(feature)) {
            return false;
        }
        if (player.hasPermission(BYPASS_PERMISSION)) {
            player.sendActionBar(Component.text(feature.word + " 점검 중 · 관리자라 사용할 수 있어요.", NamedTextColor.GOLD));
            return false;
        }
        player.sendMessage(Component.text("지금 " + feature.topic + " 점검 중이에요. 잠시 후 다시 이용해 주세요.",
                NamedTextColor.RED));
        return true;
    }
}
