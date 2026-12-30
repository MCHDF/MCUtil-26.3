package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The secret rooms: picks each room's kind, furnishes it and passes clicks on its objects to the room's
 * logic ({@link SecretRoom}), and carries the fate cards drawn in them through the rest of the entry
 * ({@link FateCards}). Where secret rooms stand and how their entrance opens is the core's work.
 */
final class SecretModule implements DungeonModule, RoomHandler, Listener {

    /** {@link Stats} source of the max health given at blood altars. */
    static final String ALTAR_SOURCE = "secret:blood_altar";
    /** Key in {@link Room#data} of the kind's Korean name, for whoever shows the room on a map. */
    static final String NAME_KEY = "secret:name";
    /** A player is told the same kind of "you can't" at most this often, however fast they click. */
    private static final int DENY_INTERVAL_TICKS = 20;

    /** An object of a room: what a click box or a container block stands for. */
    private record Target(SecretRoom room, int object) {
    }

    /**
     * What killing a mob a secret room let loose pays: silver on the floor for the party, and maybe a
     * consumable for the killer (or, without one, for {@code owner}).
     */
    record Bounty(SecretRoom room, String what, int silver, boolean consumable, UUID owner) {
    }

    /** The kinds on the current floor of an entry and on the one before, to keep them apart. */
    private static final class FloorKinds {
        int depth;
        Set<SecretKind> now = EnumSet.noneOf(SecretKind.class);
        Set<SecretKind> before = EnumSet.noneOf(SecretKind.class);
    }

    final DungeonApi api;
    final FateCards fate;

    private final Map<UUID, Target> boxes = new HashMap<>();
    private final Map<Block, Target> blocks = new HashMap<>();
    private final Map<UUID, Bounty> bounties = new HashMap<>();
    private final Map<DungeonRun, FloorKinds> floors = new HashMap<>();
    /** Max health each player has given at altars in this entry. */
    private final Map<UUID, Double> altarTaken = new HashMap<>();
    /** Players resting gave an absorption effect that must not leave the dungeon with them. */
    private final Set<UUID> absorbed = new HashSet<>();
    private final Map<UUID, Integer> lastDeny = new HashMap<>();

    SecretModule(DungeonApi api) {
        this.api = api;
        this.fate = new FateCards(api);
        Services.handlers.put(RoomType.SECRET, this);
    }

    // ---- what the rooms use -----------------------------------------------------------------

    void register(Entity box, SecretRoom room, int object) {
        boxes.put(box.getUniqueId(), new Target(room, object));
    }

    void register(Block block, SecretRoom room, int object) {
        blocks.put(block, new Target(room, object));
    }

    void unregister(Entity box) {
        boxes.remove(box.getUniqueId());
    }

    void unregister(Block block) {
        blocks.remove(block);
    }

    void bounty(LivingEntity mob, Bounty bounty) {
        bounties.put(mob.getUniqueId(), bounty);
    }

    /** A red line the player can't flood themselves with by holding the button. */
    void deny(Player player, String text) {
        int now = Bukkit.getCurrentTick();
        Integer last = lastDeny.get(player.getUniqueId());
        if (last == null || now - last >= DENY_INTERVAL_TICKS || now < last) {
            lastDeny.put(player.getUniqueId(), now);
            api.error(player, text);
        }
    }

    /** Lowers the player's max health for the rest of the entry, on top of earlier altars. */
    void takeMaxHealth(Player player, PlayerState state, double amount) {
        double total = altarTaken.merge(player.getUniqueId(), amount, Double::sum);
        state.stats.set(ALTAR_SOURCE, Stats.Stat.MAX_HEALTH, -total);
        api.refreshStats(player);
    }

    void absorbed(Player player) {
        absorbed.add(player.getUniqueId());
    }

    /** One line per use of a secret room, to check chances and income while testing. */
    void log(SecretRoom room, String player, String choice, String result, int silverChange) {
        api.plugin().getLogger().info("[dungeon secret] " + room.kind.id + " D" + room.depth + " " + player + ": "
                + choice + " -> " + result + ", silver " + (silverChange > 0 ? "+" : "") + silverChange);
    }

    // ---- rooms ------------------------------------------------------------------------------

    /**
     * Picks the room's kind by the depth zone's weights: never one already on this floor, and half as likely
     * for one that stood on the floor before.
     */
    @Override
    public void plan(DungeonRun run, Room room) {
        int depth = Math.max(1, run.depth);
        FloorKinds floor = floors.computeIfAbsent(run, key -> new FloorKinds());
        if (floor.depth != depth) {
            floor.before = floor.depth == depth - 1 ? floor.now : EnumSet.noneOf(SecretKind.class);
            floor.now = EnumSet.noneOf(SecretKind.class);
            floor.depth = depth;
        }
        Depth.Zone zone = Depth.zone(depth);
        Map<SecretKind, Double> weights = new HashMap<>();
        double total = 0;
        for (SecretKind kind : SecretKind.values()) {
            if (kind.ready && !floor.now.contains(kind) && kind.weight(zone) > 0) {
                double weight = kind.weight(zone) * (floor.before.contains(kind) ? SecretKind.REPEAT_FACTOR : 1);
                weights.put(kind, weight);
                total += weight;
            }
        }
        SecretKind picked = null;
        double roll = api.random().nextDouble() * total;
        for (SecretKind kind : SecretKind.values()) {
            Double weight = weights.get(kind);
            if (weight != null) {
                picked = kind;
                roll -= weight;
                if (roll < 0) {
                    break;
                }
            }
        }
        if (picked == null) {
            // More secret rooms on the floor than kinds: repeat rather than leave the room empty.
            for (SecretKind kind : SecretKind.values()) {
                if (kind.ready) {
                    picked = kind;
                    break;
                }
            }
        }
        if (picked != null) {
            floor.now.add(picked);
            room.kind = picked.id;
            room.data.put(NAME_KEY, picked.label);
        }
    }

    @Override
    public void built(DungeonRun run, Room room) {
        if (SecretKind.byId(room.kind) == null) {
            plan(run, room);
        }
        SecretKind kind = SecretKind.byId(room.kind);
        SecretRoom secret = kind == null || room.origin == null ? null : kind.create(this, run, room);
        if (secret == null) {
            return;
        }
        room.data.put(SecretRoom.DATA_KEY, secret);
        secret.placeBlocks();
        secret.furnish();
    }

    @Override
    public void tick(DungeonRun run, Room room, List<Player> inside, int now) {
        if (room.data.get(SecretRoom.DATA_KEY) instanceof SecretRoom secret) {
            secret.tickRoom(inside, now);
        }
    }

    @Override
    public void removed(DungeonRun run, Room room) {
        if (room.data.remove(SecretRoom.DATA_KEY) instanceof SecretRoom secret) {
            secret.remove();
            boxes.values().removeIf(target -> target.room == secret);
            blocks.values().removeIf(target -> target.room == secret);
            bounties.values().removeIf(bounty -> bounty.room == secret);
        }
    }

    // ---- module hooks -----------------------------------------------------------------------

    @Override
    public void tick(DungeonRun run, int now) {
        fate.tick(run);
    }

    @Override
    public void onHit(Hit hit) {
        fate.onHit(hit);
    }

    @Override
    public void onKill(Kill kill) {
        fate.onKill(kill);
    }

    @Override
    public void onRoomCleared(DungeonRun run, Room room, List<Player> players) {
        fate.onRoomCleared(players);
    }

    @Override
    public boolean onLethal(DungeonRun run, Player player, PlayerState state) {
        return fate.onLethal(player);
    }

    @Override
    public void gear(DungeonRun run, Player player, PlayerState state, GearSheet sheet) {
        fate.gear(player, sheet.powers);
    }

    @Override
    public void indicatorLore(DungeonRun run, Player player, PlayerState state, List<Component> lore) {
        fate.indicatorLore(player, lore);
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        UUID id = player.getUniqueId();
        fate.forget(player, state);
        state.stats.clear(ALTAR_SOURCE);
        altarTaken.remove(id);
        lastDeny.remove(id);
        if (absorbed.remove(id)) {
            player.removePotionEffect(PotionEffectType.ABSORPTION);
        }
        if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof SecretMenu) {
            player.closeInventory();
        }
    }

    @Override
    public void onRunEnd(DungeonRun run) {
        floors.remove(run);
        boxes.values().removeIf(target -> target.room.run == run);
        blocks.values().removeIf(target -> target.room.run == run);
        bounties.values().removeIf(bounty -> bounty.room.run == run);
    }

    @Override
    public void shutdown() {
        boxes.clear();
        blocks.clear();
        bounties.clear();
        floors.clear();
        altarTaken.clear();
        absorbed.clear();
        lastDeny.clear();
        fate.clear();
    }

    // ---- events -----------------------------------------------------------------------------

    private void use(Player player, Target target) {
        SecretRoom room = target.room;
        if (!room.gone && api.run(player) == room.run && !api.isDown(player)) {
            room.click(player, target.object);
        }
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Target target = boxes.get(event.getRightClicked().getUniqueId());
        if (target == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND && !choosing(event.getPlayer())) {
            use(event.getPlayer(), target);
        }
    }

    /** Whether the player's clicks belong to a power-up pick staged in front of them right now. */
    private static boolean choosing(Player player) {
        return Services.powerUps != null && Services.powerUps.choosing(player);
    }

    /** The gambling containers are real blocks: their click never opens them, it goes to the room. */
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null) {
            return;
        }
        Target target = blocks.get(block);
        if (target == null) {
            return;
        }
        event.setCancelled(true);
        event.setUseInteractedBlock(Event.Result.DENY);
        if (event.getHand() == EquipmentSlot.HAND && !choosing(event.getPlayer())) {
            use(event.getPlayer(), target);
        }
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof SecretMenu menu)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !player.getUniqueId().equals(menu.player)
                || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        int option = SecretMenu.option(event.getSlot());
        SecretRoom room = menu.room;
        if (option < 0) {
            return;
        }
        if (room.gone || api.run(player) != room.run || api.isDown(player)) {
            room.close(player);
            return;
        }
        room.menuClick(player, option);
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof SecretMenu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onMenuClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof SecretMenu menu && event.getPlayer() instanceof Player player
                && !menu.room.gone) {
            menu.room.menuClosed(player);
        }
    }

    /** The shelter's campfire warms, it does not burn. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCampfireBurn(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.CAMPFIRE && event.getEntity() instanceof Player player
                && api.run(player) != null) {
            event.setCancelled(true);
        }
    }

    /** A mimic or the thing from the pond died: pay what the room promised for it. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBountyDeath(EntityDeathEvent event) {
        Bounty bounty = bounties.remove(event.getEntity().getUniqueId());
        if (bounty == null || bounty.room.gone) {
            return;
        }
        SecretRoom room = bounty.room;
        Location at = event.getEntity().getLocation();
        api.dropSilver(room.run, room.room, at, bounty.silver, DungeonApi.SilverSource.SECRET);
        @Nullable Player killer = event.getEntity().getKiller();
        String result = "silver " + bounty.silver + " on the floor";
        if (bounty.consumable) {
            String consumable = room.rollConsumable();
            if (consumable != null) {
                Player receiver = room.present(killer) ? killer : Bukkit.getPlayer(bounty.owner);
                String name = room.giveOrDrop(receiver, consumable, at);
                if (room.present(receiver)) {
                    api.info(receiver, "미믹을 잡고 소모품을 얻었어요: " + name);
                }
                result += ", consumable " + consumable;
            }
        }
        log(room, killer != null ? killer.getName() : "-", bounty.what + " killed", result, 0);
    }
}
