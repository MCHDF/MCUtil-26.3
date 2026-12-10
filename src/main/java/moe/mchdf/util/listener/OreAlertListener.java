package moe.mchdf.util.listener;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tells players with mcutil.orealert when a non-OP finds diamonds or ancient debris.
 * One alert per vein (connected ore blocks), with the vein size, a clickable teleport
 * and how many veins of that ore the player found in the last hour (high counts hint at X-ray).
 */
public final class OreAlertListener implements Listener {

    public static final String PERMISSION = "mcutil.orealert";

    private enum Ore {
        DIAMOND("다이아몬드", NamedTextColor.AQUA, Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE),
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
    private static final long HOUR_MS = 60 * 60 * 1000L;
    private static final long ANNOUNCED_TTL_MS = 30 * 60 * 1000L;

    private final Plugin plugin;
    /** Ore blocks already reported as part of a vein, with when they were reported. */
    private final Map<BlockKey, Long> announced = new HashMap<>();
    /** Per player and ore: times a vein was found, for the "last hour" count. */
    private final Map<UUID, Map<Ore, Deque<Long>>> history = new HashMap<>();

    public OreAlertListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlock();
        Ore ore = Ore.of(block.getType());
        if (ore == null || player.isOp()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (announced.remove(BlockKey.of(block)) != null) {
            return; // part of a vein that was already reported
        }
        announced.values().removeIf(time -> now - time > ANNOUNCED_TTL_MS);

        int veinSize = markVein(block, ore, now);

        Deque<Long> times = history
                .computeIfAbsent(player.getUniqueId(), id -> new HashMap<>())
                .computeIfAbsent(ore, o -> new ArrayDeque<>());
        times.addLast(now);
        while (!times.isEmpty() && now - times.peekFirst() > HOUR_MS) {
            times.removeFirst();
        }

        broadcast(player, block, ore, veinSize, times.size());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Map<Ore, Deque<Long>> perOre = history.get(event.getPlayer().getUniqueId());
        if (perOre != null) {
            long now = System.currentTimeMillis();
            perOre.values().forEach(times -> times.removeIf(t -> now - t > HOUR_MS));
            perOre.values().removeIf(Deque::isEmpty);
            if (perOre.isEmpty()) {
                history.remove(event.getPlayer().getUniqueId());
            }
        }
    }

    /** Flood-fills the vein (26 neighbours), marks the other blocks as reported, returns its size. */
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

    private void broadcast(Player player, Block block, Ore ore, int veinSize, int veinsLastHour) {
        String coords = block.getX() + " " + block.getY() + " " + block.getZ();
        String worldKey = block.getWorld().getKey().asString();
        Component location = Component.text("[" + block.getWorld().getName() + " " + coords + "]", NamedTextColor.AQUA)
                .clickEvent(ClickEvent.runCommand("/execute in " + worldKey + " run tp @s " + coords))
                .hoverEvent(HoverEvent.showText(Component.text("클릭해서 이동")));
        NamedTextColor countColor = veinsLastHour >= 5 ? NamedTextColor.RED : NamedTextColor.GRAY;
        Component message = Component.text("[광물] ", NamedTextColor.DARK_AQUA)
                .append(Component.text(player.getName(), NamedTextColor.WHITE))
                .append(Component.text(" → ", NamedTextColor.GRAY))
                .append(Component.text(ore.label + " " + veinSize + "개", ore.color))
                .append(Component.text(" ", NamedTextColor.GRAY))
                .append(location)
                .append(Component.text(" 최근 1시간 " + veinsLastHour + "번째 광맥", countColor));

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission(PERMISSION)) {
                online.sendMessage(message);
            }
        }
        plugin.getLogger().info("[광물] " + player.getName() + " " + ore.label + " x" + veinSize
                + " @ " + block.getWorld().getName() + " " + coords + " (1h: " + veinsLastHour + ")");
    }
}
