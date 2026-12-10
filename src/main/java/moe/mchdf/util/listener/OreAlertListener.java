package moe.mchdf.util.listener;

import moe.mchdf.util.Stealth;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Announces to everyone when a player finds diamonds or ancient debris, once per vein:
 * "[광맥] Steve님이 다이아몬드 광맥 (7개)을 발견했습니다!"
 * Hidden admins are never announced. Coordinates go to the console log only.
 */
public final class OreAlertListener implements Listener {

    private enum Ore {
        DIAMOND("다이아몬드 광맥", NamedTextColor.AQUA, Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE),
        ANCIENT_DEBRIS("고대 잔해", NamedTextColor.GOLD, Material.ANCIENT_DEBRIS);

        final String label;
        final NamedTextColor color;
        final Set<Material> materials;

        Ore(String label, NamedTextColor color, Material... materials) {
            this.label = label;
            this.color = color;
            this.materials = Set.of(materials);
        }

        static Ore of(Material material) {
            for (Ore ore : values()) {
                if (ore.materials.contains(material)) {
                    return ore;
                }
            }
            return null;
        }
    }

    private record BlockKey(UUID world, int x, int y, int z) {
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private static final int MAX_VEIN = 64;
    private static final long ANNOUNCED_TTL_MS = 30 * 60 * 1000L;

    private final Plugin plugin;
    /** Ore blocks already announced as part of a vein, with when they were announced. */
    private final Map<BlockKey, Long> announced = new HashMap<>();

    public OreAlertListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlock();
        Ore ore = Ore.of(block.getType());
        if (ore == null || Stealth.isHidden(player)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (announced.remove(BlockKey.of(block)) != null) {
            return; // part of a vein that was already announced
        }
        announced.values().removeIf(time -> now - time > ANNOUNCED_TTL_MS);

        int veinSize = markVein(block, ore, now);
        announce(player, ore, veinSize);
        plugin.getLogger().info("[광맥] " + player.getName() + " " + ore.label + " x" + veinSize + " @ "
                + block.getWorld().getName() + " " + block.getX() + " " + block.getY() + " " + block.getZ());
    }

    /** Flood-fills the vein (26 neighbours), marks the other blocks as announced, returns its size. */
    private int markVein(Block start, Ore ore, long now) {
        Set<BlockKey> seen = new HashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(BlockKey.of(start));
        while (!queue.isEmpty() && seen.size() < MAX_VEIN) {
            Block current = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        Block next = current.getRelative(dx, dy, dz);
                        if (ore.materials.contains(next.getType()) && seen.add(BlockKey.of(next))) {
                            queue.add(next);
                        }
                    }
                }
            }
        }
        BlockKey startKey = BlockKey.of(start);
        for (BlockKey key : seen) {
            if (!key.equals(startKey)) {
                announced.put(key, now);
            }
        }
        return seen.size();
    }

    private static void announce(Player player, Ore ore, int veinSize) {
        Component message = Component.text("[광맥] ", ore.color, TextDecoration.BOLD)
                .append(Component.text(player.getName() + "님이 ", NamedTextColor.WHITE)
                        .decoration(TextDecoration.BOLD, false))
                .append(Component.text(ore.label, ore.color).decoration(TextDecoration.BOLD, false))
                .append(Component.text(" (" + veinSize + "개)", NamedTextColor.GRAY)
                        .decoration(TextDecoration.BOLD, false))
                .append(Component.text(objectParticle(ore.label) + " 발견했습니다!", NamedTextColor.WHITE)
                        .decoration(TextDecoration.BOLD, false));
        Bukkit.broadcast(message);
    }

    /** 을 after a final consonant, 를 otherwise (e.g. 광맥을, 잔해를). */
    private static String objectParticle(String word) {
        char last = word.charAt(word.length() - 1);
        if (last < 0xAC00 || last > 0xD7A3) {
            return "을(를)";
        }
        return (last - 0xAC00) % 28 == 0 ? "를" : "을";
    }
}
