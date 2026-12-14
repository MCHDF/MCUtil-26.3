package moe.mchdf.util.dungeon;

import io.papermc.paper.event.entity.EntityLoadCrossbowEvent;
import moe.mchdf.util.custom.CustomItem;
import moe.mchdf.util.custom.Keys;
import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The procedural dungeon ("절차적 생성 던전 설계"). A party of 1 to 3 enters a floor of 8 to 12 rooms built on a
 * 7×7 grid in a dedicated void world; combat rooms lock and send waves, dead ends hold a treasure, a shop, a
 * secret room and the boss. A run (회차) is 3 or 4 floors; clearing one confirms its rewards (seals and return
 * feathers, per person), and the party may go on to a harder run with the power-ups it has gathered.
 *
 * Players fight with an inventory of the dungeon's own ({@link SavedInventory}, {@link DungeonItems}); their
 * survival inventory comes back when they leave, die, give up or rejoin after a crash. Death never happens
 * for real inside: a lethal hit is cancelled and the player is taken out of the run instead, so charms and
 * death drops don't come into it.
 */
public final class DungeonManager implements Listener {

    public static final String ADMIN_PERMISSION = "mcutil.dungeon.admin";
    public static final int MAX_PARTY = 3;

    /** Rewards for clearing one run, per person; upper seals from the second run on. */
    static final int SEALS_PER_RUN = 6;
    static final int UPPER_SEALS_PER_RUN = 2;
    static final int FEATHERS_PER_RUN = 2;

    private static final int SLOT_SPACING = 2000;
    /** Floors alternate between these two heights, so the next one is built before the old one is cleared. */
    private static final int[] FLOOR_Y = {64, 104};
    private static final int TICK = 10;
    private static final int INVITE_TICKS = 60 * 20;
    private static final double DROP_CHANCE = 0.25;

    private static final NamespacedKey SPEED_MODIFIER = new NamespacedKey("mcutil", "dungeon_speed");
    private static final NamespacedKey HEALTH_MODIFIER = new NamespacedKey("mcutil", "dungeon_health");

    private final Plugin plugin;
    private final PlayerStore store;
    private final SavedInventory saved;
    private final World world;
    private final File templateFolder;
    private final Random random = new Random();

    private final List<DungeonRun> runs = new ArrayList<>();
    private final Map<UUID, DungeonRun> byPlayer = new HashMap<>();
    /** Slots in use by a run or still being cleared after one. */
    private final Set<Integer> usedSlots = new HashSet<>();
    /** Players this class is teleporting right now; any other teleport across the dungeon's edge is refused. */
    private final Set<UUID> moving = new HashSet<>();
    /** Players who really died inside (a kill command, the void) and are restored when they respawn. */
    private final Map<UUID, PlayerState> respawning = new HashMap<>();
    private final Map<RoomType, List<Structure>> templates = new HashMap<>();
    /**
     * What stood where an admin built a shell or preview, newest last, so it can be put back. Memory only: gone
     * after a restart.
     */
    private final Map<UUID, List<Snapshot>> previews = new HashMap<>();

    private record Snapshot(Location origin, Structure before) {
    }

    // Parties: leader -> members (leader first), member -> leader, invited -> inviting leader.
    private final Map<UUID, List<UUID>> parties = new HashMap<>();
    private final Map<UUID, UUID> partyOf = new HashMap<>();
    private final Map<UUID, UUID> invites = new HashMap<>();

    private boolean blasting;

    public DungeonManager(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
        this.saved = new SavedInventory(plugin);
        this.templateFolder = new File(plugin.getDataFolder(), "dungeon/templates");
        this.world = createWorld();
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, TICK, TICK);
        // Players already online (a plugin reload) who were left inside get their inventory back.
        Bukkit.getScheduler().runTask(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::restoreLeftover));
    }

    private static World createWorld() {
        World world = Bukkit.createWorld(new WorldCreator(Dungeons.WORLD_NAME)
                .generator(new VoidGenerator()).generateStructures(false));
        if (world == null) {
            throw new IllegalStateException("Could not create the dungeon world");
        }
        world.setDifficulty(Difficulty.NORMAL);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.MOB_GRIEFING, false);
        world.setGameRule(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0);
        world.setGameRule(GameRules.MOB_DROPS, false);
        world.setGameRule(GameRules.KEEP_INVENTORY, true);
        world.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        world.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        world.setTime(18000);
        world.setStorm(false);
        return world;
    }

    public boolean inRun(Player player) {
        return byPlayer.containsKey(player.getUniqueId());
    }

    /** Takes everyone still inside back out with their inventory; called when the plugin stops. */
    public void shutdown() {
        for (DungeonRun run : List.copyOf(runs)) {
            for (UUID id : List.copyOf(run.members)) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) {
                    leave(player, "서버가 종료되어 던전에서 나왔어요. 확정된 보상은 지급했어요.");
                }
            }
        }
    }

    // ---- parties ---------------------------------------------------------------------

    private List<UUID> partyMembers(Player player) {
        UUID leader = partyOf.get(player.getUniqueId());
        return leader == null ? List.of(player.getUniqueId()) : parties.get(leader);
    }

    public void invite(Player player, Player target) {
        UUID leader = partyOf.getOrDefault(player.getUniqueId(), player.getUniqueId());
        if (!leader.equals(player.getUniqueId())) {
            error(player, "파티장만 초대할 수 있어요.");
            return;
        }
        if (target.equals(player)) {
            error(player, "자기 자신은 초대할 수 없어요.");
            return;
        }
        if (inRun(player) || inRun(target)) {
            error(player, "던전 안에서는 파티를 바꿀 수 없어요.");
            return;
        }
        if (partyOf.containsKey(target.getUniqueId())) {
            error(player, target.getName() + "님은 이미 다른 파티에 있어요.");
            return;
        }
        if (partyMembers(player).size() >= MAX_PARTY) {
            error(player, "파티는 " + MAX_PARTY + "명까지예요.");
            return;
        }
        invites.put(target.getUniqueId(), leader);
        Bukkit.getScheduler().runTaskLater(plugin, () -> invites.remove(target.getUniqueId(), leader), INVITE_TICKS);
        info(player, target.getName() + "님을 던전 파티에 초대했어요. (60초)");
        target.sendMessage(Component.text(player.getName() + "님이 던전 파티에 초대했어요. ", NamedTextColor.GOLD)
                .append(Component.text("[수락]", NamedTextColor.GREEN)
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/dungeon 수락")))
                .append(Component.text(" "))
                .append(Component.text("[거절]", NamedTextColor.RED)
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/dungeon 거절"))));
    }

    public void accept(Player player) {
        UUID leader = invites.remove(player.getUniqueId());
        Player leaderPlayer = leader == null ? null : Bukkit.getPlayer(leader);
        if (leaderPlayer == null) {
            error(player, "받은 초대가 없어요.");
            return;
        }
        if (inRun(player) || inRun(leaderPlayer) || partyOf.containsKey(player.getUniqueId())) {
            error(player, "지금은 파티에 들어갈 수 없어요.");
            return;
        }
        List<UUID> members = parties.computeIfAbsent(leader, id -> new ArrayList<>(List.of(id)));
        if (members.size() >= MAX_PARTY) {
            error(player, "파티가 가득 찼어요.");
            return;
        }
        partyOf.put(leader, leader);
        partyOf.put(player.getUniqueId(), leader);
        members.add(player.getUniqueId());
        partyMessage(members, player.getName() + "님이 파티에 들어왔어요. (" + members.size() + "/" + MAX_PARTY + ")");
    }

    public void deny(Player player) {
        UUID leader = invites.remove(player.getUniqueId());
        if (leader == null) {
            error(player, "받은 초대가 없어요.");
            return;
        }
        info(player, "초대를 거절했어요.");
        Player leaderPlayer = Bukkit.getPlayer(leader);
        if (leaderPlayer != null) {
            info(leaderPlayer, player.getName() + "님이 초대를 거절했어요.");
        }
    }

    /** Leaves the party; when the leader leaves, the party is dissolved. */
    public void leaveParty(Player player) {
        UUID leader = partyOf.get(player.getUniqueId());
        if (leader == null) {
            error(player, "파티에 들어 있지 않아요.");
            return;
        }
        List<UUID> members = parties.get(leader);
        if (leader.equals(player.getUniqueId()) || members.size() <= 2) {
            partyMessage(members, "파티가 해산됐어요.");
            members.forEach(partyOf::remove);
            parties.remove(leader);
        } else {
            partyMessage(members, player.getName() + "님이 파티에서 나갔어요.");
            members.remove(player.getUniqueId());
            partyOf.remove(player.getUniqueId());
        }
    }

    public void partyInfo(Player player) {
        List<UUID> members = partyMembers(player);
        List<String> names = new ArrayList<>();
        for (UUID id : members) {
            Player member = Bukkit.getPlayer(id);
            names.add(member == null ? "(오프라인)" : member.getName());
        }
        info(player, "던전 파티 (" + members.size() + "/" + MAX_PARTY + "): " + String.join(", ", names)
                + (members.size() == 1 ? " · /던전 초대 <플레이어>로 초대할 수 있어요." : " · 맨 앞이 파티장이에요."));
    }

    private void partyMessage(List<UUID> members, String text) {
        for (UUID id : members) {
            Player member = Bukkit.getPlayer(id);
            if (member != null) {
                info(member, text);
            }
        }
    }

    // ---- entering --------------------------------------------------------------------

    /** Starts a run for the player's party (or the player alone). */
    public void enter(Player leader) {
        UUID partyLeader = partyOf.get(leader.getUniqueId());
        if (partyLeader != null && !partyLeader.equals(leader.getUniqueId())) {
            error(leader, "파티장만 입장을 시작할 수 있어요.");
            return;
        }
        List<Player> players = new ArrayList<>();
        for (UUID id : partyMembers(leader)) {
            Player member = Bukkit.getPlayer(id);
            if (member == null || member.isDead()) {
                error(leader, "파티원이 모두 접속해 있어야 해요.");
                return;
            }
            if (inRun(member) || Dungeons.inDungeon(member) || saved.exists(id)) {
                error(leader, member.getName() + "님이 이미 던전 안에 있어요.");
                return;
            }
            players.add(member);
        }
        int slot = 0;
        while (usedSlots.contains(slot)) {
            slot++;
        }
        usedSlots.add(slot);
        DungeonRun run = new DungeonRun(slot, players.size());
        run.floorsInRun = 3 + random.nextInt(2);
        for (Player player : players) {
            run.members.add(player.getUniqueId());
            run.states.put(player.getUniqueId(), new PlayerState());
            byPlayer.put(player.getUniqueId(), run);
            player.showTitle(title("던전 생성 중", "잠시만 기다려 주세요", 60));
        }
        runs.add(run);
        buildFloor(run, () -> {
            for (UUID id : List.copyOf(run.members)) {
                Player player = Bukkit.getPlayer(id);
                if (player == null || player.isDead() || !admit(player, run)) {
                    run.members.remove(id);
                    byPlayer.remove(id);
                }
            }
            announceFloor(run);
        });
    }

    /** Swaps the player's inventory for the dungeon's and puts them in the start room. */
    private boolean admit(Player player, DungeonRun run) {
        if (!saved.saveAndClear(player)) {
            error(player, "인벤토리를 저장하지 못해서 입장을 취소했어요. 관리자에게 알려주세요.");
            return false;
        }
        PlayerState state = run.states.get(player.getUniqueId());
        state.weapon = DungeonItems.randomWeapon();
        if (player.getPersistentDataContainer().has(Keys.DUNGEON_BLESSING)) {
            player.getPersistentDataContainer().remove(Keys.DUNGEON_BLESSING);
            state.pendingPicks++;
        }
        player.setGameMode(GameMode.ADVENTURE);
        applyModifiers(player, state);
        player.setHealth(maxHealth(player));
        player.setFoodLevel(20);
        player.setSaturation(10);
        equip(player, state);
        move(player, run.start().center());
        if (state.pendingPicks > 0) {
            info(player, "던전 축복: 강화 하나를 고르고 시작해요.");
            Bukkit.getScheduler().runTaskLater(plugin, () -> openPick(player, null), 30L);
        }
        return true;
    }

    private void equip(Player player, PlayerState state) {
        PlayerInventory inventory = player.getInventory();
        inventory.setItem(DungeonItems.WEAPON_SLOT, DungeonItems.weapon(state.weapon));
        if (DungeonItems.usesArrows(state.weapon)) {
            inventory.setItem(DungeonItems.ARROW_SLOT, DungeonItems.arrow());
        }
        inventory.setItem(DungeonItems.INDICATOR_SLOT, DungeonItems.indicator(state));
        inventory.setItem(DungeonItems.BAG_SLOT, DungeonItems.bag());
        inventory.setItem(DungeonItems.GIVE_UP_SLOT, DungeonItems.giveUp());
        inventory.setHeldItemSlot(DungeonItems.WEAPON_SLOT);
    }

    private void move(Player player, Location to) {
        moving.add(player.getUniqueId());
        try {
            player.teleport(to);
        } finally {
            moving.remove(player.getUniqueId());
        }
    }

    // ---- floors ----------------------------------------------------------------------

    /**
     * Lays out and builds the next floor, one room a tick, then runs {@code then}; the floor before it is
     * emptied afterwards. The run is busy (no room logic, no exits) until the new floor stands.
     */
    private void buildFloor(DungeonRun run, Runnable then) {
        run.busy = true;
        List<Room> old = run.rooms;
        List<Room> rooms = FloorPlan.generate(random);
        run.floor++;
        int y = FLOOR_Y[run.floorsBuilt++ % FLOOR_Y.length];
        for (Room room : rooms) {
            room.origin = new Location(world, run.slot * SLOT_SPACING + room.gx * Room.SIZE, y, room.gz * Room.SIZE);
            if (room.type == RoomType.SHOP) {
                List<PowerUp> all = new ArrayList<>(Arrays.asList(PowerUp.values()));
                Collections.shuffle(all, random);
                room.offers.addAll(all.subList(0, 3));
            }
        }
        int floor = run.floor;
        new BukkitRunnable() {
            int index = 0;

            @Override
            public void run() {
                if (index < rooms.size()) {
                    Room room = rooms.get(index++);
                    List<Structure> choices = templates(room.type);
                    RoomBuilder.build(room, floor, choices.isEmpty() ? null : choices.get(random.nextInt(choices.size())), random);
                    return;
                }
                cancel();
                run.rooms = rooms;
                run.busy = false;
                if (runs.contains(run)) {
                    then.run();
                }
                // A run that ended while this floor was going up: the slot is free only once both floors are gone,
                // or another party could be handed it while the old rooms are still being emptied.
                boolean ended = !runs.contains(run);
                clearRooms(old, ended ? () -> clearRooms(rooms, () -> usedSlots.remove(run.slot)) : null);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Empties rooms one a tick, so a whole floor never lands on a single tick. */
    private void clearRooms(List<Room> rooms, @Nullable Runnable then) {
        if (!plugin.isEnabled()) {
            // Shutting down: nothing can be scheduled. Leftover rooms are overwritten by whatever is built there next.
            return;
        }
        if (rooms.isEmpty()) {
            if (then != null) {
                then.run();
            }
            return;
        }
        new BukkitRunnable() {
            int index = 0;

            @Override
            public void run() {
                if (index < rooms.size()) {
                    RoomBuilder.clear(rooms.get(index++));
                    return;
                }
                cancel();
                if (then != null) {
                    then.run();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void announceFloor(DungeonRun run) {
        forMembers(run, player -> {
            player.showTitle(title(run.run + "회차 · " + run.floor + "층", run.floor == run.floorsInRun
                    ? "이번 회차의 마지막 층이에요" : "보스 방을 찾아 처치하세요", 50));
            player.playSound(Sound.sound(Key.key("block.portal.travel"), Sound.Source.MASTER, 0.3f, 1.4f), Sound.Emitter.self());
        });
    }

    private void nextFloor(DungeonRun run) {
        if (run.busy) {
            return;
        }
        hideBossBar(run);
        forMembers(run, player -> player.showTitle(title("다음 층으로", "층을 만드는 중이에요", 40)));
        buildFloor(run, () -> {
            forMembers(run, player -> move(player, run.start().center()));
            announceFloor(run);
        });
    }

    private void nextRun(DungeonRun run) {
        run.run++;
        run.floor = 0;
        run.floorsInRun = 3 + random.nextInt(2);
        run.runCleared = false;
        run.states.values().forEach(state -> state.wantsContinue = false);
        nextFloor(run);
    }

    /** Ends a run nobody is left in: its rooms are emptied and its slot is free again after that. */
    private void endRun(DungeonRun run) {
        if (!runs.remove(run)) {
            return;
        }
        hideBossBar(run);
        if (!run.busy) {
            clearRooms(run.rooms, () -> usedSlots.remove(run.slot));
        }
        // A run that ends while its floor is being built is cleaned up by buildFloor when the build finishes.
    }

    // ---- room logic (every 10 ticks) ---------------------------------------------------

    private void tick() {
        int now = Bukkit.getCurrentTick();
        for (DungeonRun run : List.copyOf(runs)) {
            if (run.members.isEmpty()) {
                endRun(run);
                continue;
            }
            if (run.busy) {
                continue;
            }
            List<Player> players = players(run);
            for (Player player : players) {
                PlayerState state = run.states.get(player.getUniqueId());
                player.setLevel(state.coins);
                player.sendActionBar(Component.text(run.run + "회차 · " + run.floor + "/" + run.floorsInRun + "층 · 코인 "
                        + state.coins, NamedTextColor.GRAY));
                keepWeapon(player, state);
            }
            for (Room room : run.rooms) {
                if (room.state == Room.State.IDLE && (room.type == RoomType.COMBAT || room.type == RoomType.BOSS)
                        && !players.isEmpty() && players.stream().allMatch(p -> room.contains(p.getLocation()))) {
                    startFight(run, room, players);
                } else if (room.state == Room.State.FIGHTING) {
                    tickFight(run, room, players, now);
                }
            }
        }
    }

    private void startFight(DungeonRun run, Room room, List<Player> players) {
        room.state = Room.State.FIGHTING;
        RoomBuilder.setLocked(room, true);
        Sound slam = Sound.sound(Key.key("block.iron_door.close"), Sound.Source.BLOCK, 1f, 0.7f);
        players.forEach(player -> player.playSound(slam, Sound.Emitter.self()));
        if (room.type == RoomType.BOSS) {
            room.waveStartTick = Bukkit.getCurrentTick();
            room.boss = Mobs.spawnBoss(room.center(), run.floor, run.run, run.partySize);
            room.mobs.add(room.boss);
            target(room.boss, players);
            run.bossBar = BossBar.bossBar(Component.text(Mobs.bossName(run.floor), NamedTextColor.RED), 1f,
                    BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
            players.forEach(player -> {
                player.showBossBar(run.bossBar);
                player.showTitle(title(Mobs.bossName(run.floor), run.floor + "층 보스", 40));
            });
        } else {
            spawnWave(run, room, players);
        }
    }

    private void spawnWave(DungeonRun run, Room room, List<Player> players) {
        room.wave++;
        room.waveStartTick = Bukkit.getCurrentTick();
        int count = (int) Math.round((3 + run.floor) * Mobs.partyCount(run.partySize));
        spawnMobs(run, room, players, count);
        if (room.waves > 1) {
            players.forEach(player -> player.sendActionBar(Component.text("웨이브 " + room.wave + "/" + room.waves,
                    NamedTextColor.YELLOW)));
        }
    }

    private void spawnMobs(DungeonRun run, Room room, List<Player> players, int count) {
        List<Location> markers = new ArrayList<>(room.markers);
        Collections.shuffle(markers, random);
        for (int i = 0; i < count; i++) {
            Location at = markers.get(i % markers.size()).clone();
            LivingEntity mob = Mobs.spawn(at, run.floor, run.run, run.partySize);
            room.mobs.add(mob);
            target(mob, players);
            world.spawnParticle(Particle.POOF, at.add(0, 0.5, 0), 8, 0.3, 0.5, 0.3, 0.02);
        }
    }

    private void target(LivingEntity mob, List<Player> players) {
        if (mob instanceof Mob creature && !players.isEmpty()) {
            Player nearest = Collections.min(players, (a, b) -> Double.compare(
                    a.getLocation().distanceSquared(mob.getLocation()), b.getLocation().distanceSquared(mob.getLocation())));
            creature.setTarget(nearest);
        }
    }

    private void tickFight(DungeonRun run, Room room, List<Player> players, int now) {
        room.mobs.removeIf(mob -> !mob.isValid() || mob.isDead());
        int age = now - room.waveStartTick;
        for (LivingEntity mob : room.mobs) {
            // A mob pushed through a doorway or stuck in a wall for a minute goes back to a spawn point.
            boolean stale = age >= 1200 && age % 1200 < TICK;
            if (!room.contains(mob.getLocation()) || stale) {
                mob.teleport(room.markers.get(random.nextInt(room.markers.size())));
                target(mob, players);
            }
        }
        if (room.type == RoomType.BOSS) {
            LivingEntity boss = room.boss;
            if (boss == null || !boss.isValid() || boss.isDead()) {
                bossDefeated(run, room);
                return;
            }
            if (run.bossBar != null) {
                run.bossBar.progress((float) Math.clamp(boss.getHealth() / maxHealth(boss), 0, 1));
            }
            // Every 10 seconds the boss calls two helpers, up to six at a time.
            if (age > 0 && age % 200 < TICK && room.mobs.size() < 7) {
                spawnMobs(run, room, players, 2);
            }
            return;
        }
        if (room.mobs.isEmpty()) {
            if (room.wave < room.waves) {
                spawnWave(run, room, players);
            } else {
                clearRoom(run, room, players, 2, true);
            }
        }
    }

    private void clearRoom(DungeonRun run, Room room, List<Player> players, int coins, boolean drop) {
        room.state = Room.State.CLEARED;
        room.mobs.forEach(Entity::remove);
        room.mobs.clear();
        RoomBuilder.setLocked(room, false);
        Sound open = Sound.sound(Key.key("block.iron_door.open"), Sound.Source.BLOCK, 1f, 1f);
        for (Player player : players) {
            run.states.get(player.getUniqueId()).coins += coins;
            player.playSound(open, Sound.Emitter.self());
            player.sendActionBar(Component.text("방 클리어! 코인 +" + coins, NamedTextColor.GREEN));
        }
        if (drop && random.nextDouble() < DROP_CHANCE) {
            world.dropItem(room.center(), DungeonItems.randomConsumable());
        }
    }

    private void bossDefeated(DungeonRun run, Room room) {
        if (room.state != Room.State.FIGHTING) {
            return;
        }
        List<Player> players = players(run);
        clearRoom(run, room, players, 10, false);
        hideBossBar(run);
        room.center().getBlock().setType(RoomBuilder.EXIT_BLOCK, false);
        world.dropItem(room.center().add(0, 1, 0), DungeonItems.randomConsumable());
        Sound cheer = Sound.sound(Key.key("ui.toast.challenge_complete"), Sound.Source.MASTER, 0.7f, 1f);
        if (run.floor < run.floorsInRun) {
            players.forEach(player -> {
                player.playSound(cheer, Sound.Emitter.self());
                player.showTitle(title(run.floor + "층 클리어", "방 가운데 자석석을 우클릭하면 다음 층으로 가요", 60));
            });
            return;
        }
        run.runCleared = true;
        for (Player player : players) {
            PlayerState state = run.states.get(player.getUniqueId());
            state.seals += SEALS_PER_RUN;
            state.feathers += FEATHERS_PER_RUN;
            if (run.run >= 2) {
                state.upperSeals += UPPER_SEALS_PER_RUN;
            }
            player.playSound(cheer, Sound.Emitter.self());
            player.showTitle(title(run.run + "회차 클리어!", "보상이 확정됐어요. 자석석을 우클릭해 귀환하거나 계속하세요", 80));
            info(player, run.run + "회차 보상 확정: 일반 인장 " + SEALS_PER_RUN
                    + (run.run >= 2 ? ", 상위 인장 " + UPPER_SEALS_PER_RUN : "") + ", 귀환의 깃털 " + FEATHERS_PER_RUN
                    + " · 보상 가방에서 볼 수 있어요.");
        }
    }

    private void hideBossBar(DungeonRun run) {
        if (run.bossBar != null) {
            BossBar bar = run.bossBar;
            Bukkit.getOnlinePlayers().forEach(player -> player.hideBossBar(bar));
            run.bossBar = null;
        }
    }

    /** A thrown trident that never came back (or any lost weapon) is handed out again after a few seconds. */
    private void keepWeapon(Player player, PlayerState state) {
        ItemStack held = player.getInventory().getItem(DungeonItems.WEAPON_SLOT);
        if (held != null && !held.isEmpty()) {
            state.weaponMissing = 0;
        } else if (++state.weaponMissing >= 16) {
            player.getInventory().setItem(DungeonItems.WEAPON_SLOT, DungeonItems.weapon(state.weapon));
            state.weaponMissing = 0;
        }
    }

    // ---- leaving ---------------------------------------------------------------------

    /** Takes the player out of their run's bookkeeping; their inventory is still the dungeon's. */
    private @Nullable PlayerState detach(Player player) {
        DungeonRun run = byPlayer.remove(player.getUniqueId());
        if (run == null) {
            return null;
        }
        run.members.remove(player.getUniqueId());
        blessingOptions.remove(player.getUniqueId());
        if (run.bossBar != null) {
            player.hideBossBar(run.bossBar);
        }
        PlayerState state = run.states.get(player.getUniqueId());
        if (run.members.isEmpty()) {
            endRun(run);
        } else if (run.runCleared) {
            checkContinue(run);
        }
        return state;
    }

    /** Leaves the dungeon: survival inventory back, power-ups gone, confirmed rewards handed out. */
    public void leave(Player player, String message) {
        PlayerState state = detach(player);
        finish(player, state, true, message);
    }

    private void finish(Player player, @Nullable PlayerState state, boolean teleport, String message) {
        removeModifiers(player);
        moving.add(player.getUniqueId());
        ItemStack cursor;
        try {
            cursor = saved.restore(player, teleport);
        } finally {
            moving.remove(player.getUniqueId());
        }
        List<ItemStack> items = state == null ? new ArrayList<>() : rewards(player, state);
        if (cursor != null) {
            items.add(cursor);
        }
        if (!items.isEmpty()) {
            store.give(player, items.toArray(ItemStack[]::new));
        }
        info(player, message);
        if (state != null && state.seals + state.upperSeals + state.feathers > 0) {
            info(player, "받은 보상: 일반 인장 " + state.seals + ", 상위 인장 " + state.upperSeals + ", 귀환의 깃털 " + state.feathers);
        }
    }

    private static List<ItemStack> rewards(Player player, PlayerState state) {
        List<ItemStack> items = new ArrayList<>();
        addStacks(items, CustomItem.SEAL_NORMAL, player, state.seals);
        addStacks(items, CustomItem.SEAL_UPPER, player, state.upperSeals);
        addStacks(items, CustomItem.RETURN_FEATHER, player, state.feathers);
        return items;
    }

    private static void addStacks(List<ItemStack> items, CustomItem item, Player owner, int amount) {
        while (amount > 0) {
            int stack = Math.min(amount, 64);
            items.add(item.createFor(owner, stack));
            amount -= stack;
        }
    }

    /** Death, as far as the dungeon goes: out of the run, keeping what earlier runs confirmed. */
    private void fail(Player player) {
        world.spawnParticle(Particle.SOUL, player.getLocation().add(0, 1, 0), 30, 0.3, 0.6, 0.3, 0.03);
        DungeonRun run = byPlayer.get(player.getUniqueId());
        if (run != null) {
            forMembers(run, member -> {
                if (!member.equals(player)) {
                    info(member, player.getName() + "님이 쓰러져 던전에서 나갔어요.");
                }
            });
        }
        leave(player, "던전에서 쓰러졌어요. 진행 중이던 회차의 보상은 잃었어요.");
        player.playSound(Sound.sound(Key.key("entity.wither.death"), Sound.Source.MASTER, 0.4f, 1.4f), Sound.Emitter.self());
    }

    public void openGiveUp(Player player) {
        if (!inRun(player)) {
            error(player, "던전 안에서만 쓸 수 있어요.");
            return;
        }
        player.openInventory(DungeonMenus.giveUp());
    }

    /** After a run clear: the next run starts once everyone still inside has chosen to go on. */
    private void checkContinue(DungeonRun run) {
        if (run.runCleared && !run.busy && !run.members.isEmpty()
                && run.members.stream().allMatch(id -> run.states.get(id).wantsContinue)) {
            nextRun(run);
        }
    }

    /** A player whose saved inventory is still on file but who is in no run (quit or crash mid-run). */
    private void restoreLeftover(Player player) {
        if (inRun(player) || respawning.containsKey(player.getUniqueId())) {
            return;
        }
        if (!saved.exists(player.getUniqueId())) {
            // Nothing to restore, but nobody without a run belongs in the dungeon world (admins may look around).
            if (Dungeons.inDungeon(player) && !player.hasPermission(ADMIN_PERMISSION)) {
                move(player, Bukkit.getWorlds().getFirst().getSpawnLocation());
            }
            return;
        }
        finish(player, null, true, "던전 도중에 나가서 원래 인벤토리로 되돌렸어요.");
    }

    // ---- power-ups -------------------------------------------------------------------

    private void openPick(Player player, @Nullable Room room) {
        DungeonRun run = byPlayer.get(player.getUniqueId());
        if (run == null || !player.isOnline()) {
            return;
        }
        PlayerState state = run.states.get(player.getUniqueId());
        if (room == null && state.pendingPicks <= 0) {
            return;
        }
        // The same three options every time this pick is opened, so reopening doesn't reroll them.
        Map<UUID, List<PowerUp>> offered = room == null ? blessingOptions : treasureOptions.computeIfAbsent(room, r -> new HashMap<>());
        List<PowerUp> options = offered.computeIfAbsent(player.getUniqueId(), id -> {
            List<PowerUp> all = new ArrayList<>(Arrays.asList(PowerUp.values()));
            Collections.shuffle(all, random);
            return List.copyOf(all.subList(0, 3));
        });
        player.openInventory(DungeonMenus.pick(room, options, state));
    }

    private final Map<UUID, List<PowerUp>> blessingOptions = new HashMap<>();
    private final Map<Room, Map<UUID, List<PowerUp>>> treasureOptions = new java.util.WeakHashMap<>();

    private void grant(Player player, PlayerState state, PowerUp powerUp) {
        state.powerUps.merge(powerUp, 1, Integer::sum);
        applyModifiers(player, state);
        if (powerUp == PowerUp.HEALTH) {
            player.setHealth(Math.min(maxHealth(player), player.getHealth() + 4));
        }
        player.getInventory().setItem(DungeonItems.INDICATOR_SLOT, DungeonItems.indicator(state));
        player.playSound(Sound.sound(Key.key("block.enchantment_table.use"), Sound.Source.MASTER, 1f, 1.2f), Sound.Emitter.self());
        info(player, "강화 획득: " + powerUp.label + " · " + powerUp.description);
    }

    private static void applyModifiers(Player player, PlayerState state) {
        removeModifiers(player);
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null && state.count(PowerUp.SPEED) > 0) {
            speed.addModifier(new AttributeModifier(SPEED_MODIFIER, 0.1 * state.count(PowerUp.SPEED),
                    AttributeModifier.Operation.ADD_SCALAR));
        }
        AttributeInstance health = player.getAttribute(Attribute.MAX_HEALTH);
        if (health != null && state.count(PowerUp.HEALTH) > 0) {
            health.addModifier(new AttributeModifier(HEALTH_MODIFIER, 4.0 * state.count(PowerUp.HEALTH),
                    AttributeModifier.Operation.ADD_NUMBER));
        }
    }

    private static void removeModifiers(Player player) {
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(SPEED_MODIFIER);
        }
        AttributeInstance health = player.getAttribute(Attribute.MAX_HEALTH);
        if (health != null) {
            health.removeModifier(HEALTH_MODIFIER);
        }
    }

    private static double maxHealth(LivingEntity entity) {
        AttributeInstance health = entity.getAttribute(Attribute.MAX_HEALTH);
        return health == null ? 20 : health.getValue();
    }

    // ---- combat events ---------------------------------------------------------------

    /** Mob damage scales with the floor and run; the attack power-up scales the players'; no friendly fire. */
    @EventHandler(ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        Entity source = event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter
                ? shooter : event.getDamager();
        if (event.getEntity() instanceof Player victim && inRun(victim)) {
            if (source instanceof Player) {
                event.setCancelled(true);
                return;
            }
            Double factor = source.getPersistentDataContainer().get(Mobs.DAMAGE, PersistentDataType.DOUBLE);
            if (factor != null) {
                event.setDamage(event.getDamage() * factor);
            }
        } else if (source instanceof Player attacker && inRun(attacker) && Mobs.isDungeonMob(event.getEntity())) {
            PlayerState state = byPlayer.get(attacker.getUniqueId()).states.get(attacker.getUniqueId());
            event.setDamage(event.getDamage() * (1 + 0.2 * state.count(PowerUp.ATTACK)));
        } else if (Mobs.isDungeonMob(event.getEntity()) && Mobs.isDungeonMob(source) && !blasting) {
            // Stray arrows and fireballs don't hurt the mobs' own side.
            event.setCancelled(true);
        }
    }

    /**
     * Nobody dies inside: a hit that would kill is cancelled and the player leaves the run instead, with their
     * survival inventory. This runs before anything that reacts to a death, so charms never see one.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        DungeonRun run = byPlayer.get(player.getUniqueId());
        if (run == null) {
            return;
        }
        if (run.busy) {
            event.setCancelled(true);
            return;
        }
        int guard = run.states.get(player.getUniqueId()).count(PowerUp.GUARD);
        if (guard > 0) {
            event.setDamage(event.getDamage() * (1 - Math.min(0.6, 0.1 * guard)));
        }
        if (event.getFinalDamage() >= player.getHealth()) {
            event.setCancelled(true);
            fail(player);
        }
    }

    /** Dungeon mobs fight the players, not each other. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (Mobs.isDungeonMob(event.getEntity()) && event.getTarget() != null && !(event.getTarget() instanceof Player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onMobDeath(EntityDeathEvent event) {
        LivingEntity mob = event.getEntity();
        if (!Mobs.isDungeonMob(mob)) {
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        for (DungeonRun run : runs) {
            for (Room room : run.rooms) {
                if (!room.mobs.remove(mob)) {
                    continue;
                }
                boolean boss = mob.equals(room.boss);
                forMembers(run, player -> run.states.get(player.getUniqueId()).coins += boss ? 0 : 1);
                Player killer = mob.getKiller();
                if (killer != null && run.members.contains(killer.getUniqueId())) {
                    onKill(killer, run.states.get(killer.getUniqueId()), mob, room);
                }
                if (boss) {
                    bossDefeated(run, room);
                }
                return;
            }
        }
    }

    private void onKill(Player killer, PlayerState state, LivingEntity mob, Room room) {
        int lifesteal = state.count(PowerUp.LIFESTEAL);
        if (lifesteal > 0 && !killer.isDead()) {
            killer.setHealth(Math.min(maxHealth(killer), killer.getHealth() + 2.0 * lifesteal));
        }
        int blast = state.count(PowerUp.BLAST);
        if (blast > 0 && !blasting) {
            blasting = true;
            try {
                Location at = mob.getLocation().add(0, 0.5, 0);
                world.spawnParticle(Particle.EXPLOSION, at, 1);
                world.playSound(Sound.sound(Key.key("entity.generic.explode"), Sound.Source.PLAYER, 0.5f, 1.4f), at.getX(), at.getY(), at.getZ());
                for (LivingEntity other : List.copyOf(room.mobs)) {
                    if (other.isValid() && other.getLocation().distanceSquared(at) <= 9) {
                        other.damage(4.0 * blast, killer);
                    }
                }
            } finally {
                blasting = false;
            }
        }
    }

    /** Reinforcements, jockeys and anything else the game would add on its own stay out of the dungeon. */
    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (Dungeons.isDungeonWorld(event.getLocation().getWorld())
                && event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM
                && event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.COMMAND) {
            event.setCancelled(true);
        }
    }

    /** A real death inside (a kill command, the void): nothing drops, and the respawn puts everything back. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (!saved.exists(player.getUniqueId())) {
            // Not carrying a dungeon inventory (died while the first floor was still being built): an ordinary death.
            detach(player);
            return;
        }
        if (!inRun(player) && !Dungeons.inDungeon(player)) {
            return;
        }
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        PlayerState state = detach(player);
        respawning.put(player.getUniqueId(), state == null ? new PlayerState() : state);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        PlayerState state = respawning.remove(player.getUniqueId());
        if (state == null) {
            return;
        }
        Location back = saved.location(player.getUniqueId());
        if (back != null) {
            event.setRespawnLocation(back);
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                finish(player, state, false, "던전에서 쓰러졌어요. 진행 중이던 회차의 보상은 잃었어요.");
            }
        });
    }

    // ---- joining and quitting --------------------------------------------------------

    /** Quitting mid-run forfeits the run in progress; confirmed rewards wait in the claim box. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        invites.remove(player.getUniqueId());
        if (partyOf.containsKey(player.getUniqueId())) {
            leaveParty(player);
        }
        PlayerState state = respawning.remove(player.getUniqueId());
        if (state == null) {
            state = detach(player);
        }
        if (state != null) {
            removeModifiers(player);
            rewards(player, state).forEach(item -> store.addClaim(player.getUniqueId(), item));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                restoreLeftover(player);
            }
        }, 2L);
    }

    // ---- ways in and out that aren't the dungeon's own ----------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (moving.contains(player.getUniqueId()) || event.getTo() == null) {
            return;
        }
        boolean from = Dungeons.isDungeonWorld(event.getFrom().getWorld());
        boolean to = Dungeons.isDungeonWorld(event.getTo().getWorld());
        if (inRun(player)) {
            // Pearls and chorus fruit would pass through walls; anything else would carry the dungeon inventory out.
            PlayerTeleportEvent.TeleportCause cause = event.getCause();
            if (!to || cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                    || cause == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT) {
                event.setCancelled(true);
                error(player, "던전 안에서는 쓸 수 없어요. 나가려면 중도 포기를 쓰세요.");
            }
        } else if (to && !from && !player.hasPermission(ADMIN_PERMISSION)) {
            event.setCancelled(true);
            error(player, "던전에는 /던전 입장으로만 들어갈 수 있어요.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (event.isGliding() && event.getEntity() instanceof Player player && inRun(player)) {
            event.setCancelled(true);
        }
    }

    // ---- the dungeon inventory -------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        DungeonRun run = byPlayer.get(player.getUniqueId());
        if (run == null || event.getAction() == Action.PHYSICAL) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block != null && !run.busy && block.getType() == RoomBuilder.hiddenDoor(run.floor)) {
            Room room = run.roomAt(block.getLocation());
            Dir dir = room == null ? null : RoomBuilder.doorAt(room, block);
            if (dir != null && room.hidden.contains(dir) && room.state != Room.State.FIGHTING) {
                room.hidden.remove(dir);
                RoomBuilder.fillDoor(room, dir, Material.AIR);
                world.playSound(Sound.sound(Key.key("block.stone.break"), Sound.Source.BLOCK, 1f, 0.6f),
                        block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5);
                forMembers(run, member -> info(member, "벽이 무너지며 비밀 방이 드러났어요!"));
                event.setCancelled(true);
                return;
            }
        }
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            // The off-hand is always empty; its half of the click must not use a block either.
            if (block != null && block.getType().isInteractable()) {
                event.setCancelled(true);
            }
            return;
        }
        PlayerState state = run.states.get(player.getUniqueId());
        if (block != null && !run.busy) {
            Room room = run.roomAt(block.getLocation());
            Material type = block.getType();
            if (room != null && type == RoomBuilder.TREASURE_BLOCK && (room.type == RoomType.TREASURE || room.type == RoomType.SECRET)) {
                event.setCancelled(true);
                if (room.usedBy.contains(player.getUniqueId())) {
                    error(player, "이 방의 보물은 이미 받았어요.");
                } else {
                    openPick(player, room);
                }
                return;
            }
            if (room != null && type == RoomBuilder.SHOP_BLOCK && room.type == RoomType.SHOP) {
                event.setCancelled(true);
                player.openInventory(DungeonMenus.shop(room, state));
                return;
            }
            if (room != null && type == RoomBuilder.EXIT_BLOCK && room.type == RoomType.BOSS && room.state == Room.State.CLEARED) {
                event.setCancelled(true);
                if (run.runCleared) {
                    player.openInventory(DungeonMenus.runClear(run));
                } else {
                    nextFloor(run);
                }
                return;
            }
            if (type.isInteractable()) {
                // Template rooms may hold chests, doors or levers; none of them work, ender chests included.
                event.setCancelled(true);
            }
        }
        String kind = DungeonItems.kind(event.getItem());
        if (kind == null) {
            return;
        }
        switch (kind) {
            case "bag" -> {
                event.setCancelled(true);
                player.openInventory(DungeonMenus.rewards(run, state));
            }
            case "giveup" -> {
                event.setCancelled(true);
                openGiveUp(player);
            }
            case "indicator" -> {
                event.setCancelled(true);
                if (state.pendingPicks > 0) {
                    openPick(player, null);
                }
            }
            default -> {
            }
        }
    }

    /** Only the dungeon's own windows open inside. */
    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && inRun(player)
                && !(event.getInventory().getHolder() instanceof DungeonMenus.Holder)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        DungeonRun run = byPlayer.get(player.getUniqueId());
        if (run == null) {
            if (event.getInventory().getHolder() instanceof DungeonMenus.Holder) {
                event.setCancelled(true);
            }
            return;
        }
        if (event.getInventory().getHolder() instanceof DungeonMenus.Holder holder) {
            event.setCancelled(true);
            if (event.getClickedInventory() == event.getInventory()) {
                menuClick(player, run, holder, event.getSlot());
            }
            return;
        }
        // The player's own inventory: only the five consumable slots can be rearranged, one plain click at a time.
        boolean plain = event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT;
        int slot = event.getSlot();
        if (!plain || event.getClickedInventory() != player.getInventory()
                || slot < DungeonItems.FIRST_CONSUMABLE || slot > DungeonItems.LAST_CONSUMABLE) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player
                && (inRun(player) || event.getInventory().getHolder() instanceof DungeonMenus.Holder)) {
            event.setCancelled(true);
        }
    }

    /** An item left on the cursor lands anywhere when the window closes; put consumables back in their slots. */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player && inRun(player)) {
            Bukkit.getScheduler().runTask(plugin, () -> tidy(player));
        }
    }

    private void tidy(Player player) {
        if (!inRun(player) || !player.isOnline()) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.isEmpty() || !DungeonItems.isConsumable(item)
                    || (slot >= DungeonItems.FIRST_CONSUMABLE && slot <= DungeonItems.LAST_CONSUMABLE)) {
                continue;
            }
            inventory.setItem(slot, null);
            int left = addConsumable(player, item);
            if (left > 0) {
                item.setAmount(left);
                world.dropItem(player.getLocation(), item);
            }
        }
    }

    /** Adds a consumable to slots 2-6 (stacking with its kind first). Returns how many didn't fit. */
    private static int addConsumable(Player player, ItemStack item) {
        PlayerInventory inventory = player.getInventory();
        int left = item.getAmount();
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int slot = DungeonItems.FIRST_CONSUMABLE; slot <= DungeonItems.LAST_CONSUMABLE && left > 0; slot++) {
                ItemStack there = inventory.getItem(slot);
                if (pass == 0 && there != null && there.isSimilar(item)) {
                    int moved = Math.min(left, there.getMaxStackSize() - there.getAmount());
                    there.setAmount(there.getAmount() + moved);
                    inventory.setItem(slot, there);
                    left -= moved;
                } else if (pass == 1 && (there == null || there.isEmpty())) {
                    ItemStack placed = item.clone();
                    placed.setAmount(left);
                    inventory.setItem(slot, placed);
                    left = 0;
                }
            }
        }
        return left;
    }

    private void menuClick(Player player, DungeonRun run, DungeonMenus.Holder holder, int slot) {
        PlayerState state = run.states.get(player.getUniqueId());
        switch (holder.kind) {
            case PICK -> {
                PowerUp picked = option(holder, slot);
                if (picked == null) {
                    return;
                }
                if (holder.room != null) {
                    if (!holder.room.usedBy.add(player.getUniqueId())) {
                        return;
                    }
                    if (holder.room.type == RoomType.SECRET) {
                        // The secret room's extra: coins and a consumable on top of the power-up.
                        state.coins += 10;
                        addOrDrop(player, DungeonItems.randomConsumable());
                    }
                } else {
                    if (state.pendingPicks <= 0) {
                        return;
                    }
                    state.pendingPicks--;
                    blessingOptions.remove(player.getUniqueId());
                }
                player.closeInventory();
                grant(player, state, picked);
            }
            case SHOP -> {
                PowerUp bought = option(holder, slot);
                if (bought != null) {
                    if (pay(player, state, DungeonMenus.POWER_UP_PRICE)) {
                        grant(player, state, bought);
                        player.openInventory(DungeonMenus.shop(holder.room, state));
                    }
                } else if (slot == DungeonMenus.HEAL_SLOT || slot == DungeonMenus.APPLE_SLOT) {
                    boolean heal = slot == DungeonMenus.HEAL_SLOT;
                    if (pay(player, state, heal ? DungeonMenus.HEAL_PRICE : DungeonMenus.APPLE_PRICE)) {
                        addOrDrop(player, DungeonItems.consumable(heal ? "heal" : "apple", 1));
                        player.openInventory(DungeonMenus.shop(holder.room, state));
                    }
                }
            }
            case GIVE_UP -> {
                player.closeInventory();
                if (slot == DungeonMenus.YES_SLOT) {
                    forMembers(run, member -> {
                        if (!member.equals(player)) {
                            info(member, player.getName() + "님이 던전을 포기했어요.");
                        }
                    });
                    leave(player, "던전을 포기했어요. 진행 중이던 회차의 보상은 잃었어요.");
                }
            }
            case RUN_CLEAR -> {
                if (!run.runCleared) {
                    player.closeInventory();
                } else if (slot == DungeonMenus.YES_SLOT) {
                    player.closeInventory();
                    leave(player, "던전에서 귀환했어요.");
                } else if (slot == DungeonMenus.NO_SLOT) {
                    player.closeInventory();
                    state.wantsContinue = true;
                    forMembers(run, member -> info(member, player.getName() + "님이 다음 회차를 골랐어요. ("
                            + run.members.stream().filter(id -> run.states.get(id).wantsContinue).count() + "/" + run.members.size() + ")"));
                    checkContinue(run);
                }
            }
            default -> {
            }
        }
    }

    private static @Nullable PowerUp option(DungeonMenus.Holder holder, int slot) {
        for (int i = 0; i < holder.options.size() && i < DungeonMenus.OPTION_SLOTS.length; i++) {
            if (DungeonMenus.OPTION_SLOTS[i] == slot) {
                return holder.options.get(i);
            }
        }
        return null;
    }

    private boolean pay(Player player, PlayerState state, int price) {
        if (state.coins < price) {
            error(player, "코인이 부족해요. (" + state.coins + "/" + price + ")");
            return false;
        }
        state.coins -= price;
        player.setLevel(state.coins);
        return true;
    }

    private void addOrDrop(Player player, ItemStack item) {
        int left = addConsumable(player, item);
        if (left > 0) {
            item.setAmount(left);
            world.dropItem(player.getLocation(), item);
            info(player, "소모품 칸이 가득 차서 발밑에 떨어뜨렸어요.");
        }
    }

    /** The weapon, the indicator, the bag and the give-up item stay where they are. */
    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (inRun(event.getPlayer()) && !DungeonItems.isConsumable(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (inRun(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Only dungeon consumables are picked up, and only into the consumable slots. */
    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            if (Dungeons.isDungeonWorld(event.getEntity().getWorld())) {
                event.setCancelled(true);
            }
            return;
        }
        if (!inRun(player)) {
            return;
        }
        event.setCancelled(true);
        Item drop = event.getItem();
        ItemStack stack = drop.getItemStack();
        if (!DungeonItems.isConsumable(stack)) {
            return;
        }
        int left = addConsumable(player, stack);
        if (left == stack.getAmount()) {
            return;
        }
        player.playSound(Sound.sound(Key.key("entity.item.pickup"), Sound.Source.PLAYER, 0.4f, 1.6f), Sound.Emitter.self());
        if (left <= 0) {
            drop.remove();
        } else {
            stack.setAmount(left);
            drop.setItemStack(stack);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickupArrow(PlayerPickupArrowEvent event) {
        Player player = event.getPlayer();
        if (!inRun(player)) {
            return;
        }
        // A returning trident goes back to the weapon slot; if a replacement was handed out meanwhile, it vanishes.
        ItemStack weapon = player.getInventory().getItem(DungeonItems.WEAPON_SLOT);
        if (event.getArrow() instanceof org.bukkit.entity.Trident && (weapon == null || weapon.isEmpty())) {
            return;
        }
        event.setCancelled(true);
        if (event.getArrow() instanceof org.bukkit.entity.Trident) {
            event.getArrow().remove();
        }
    }

    /** Bows never use up the one arrow, and what they shoot can't be collected. */
    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player player && inRun(player)) {
            event.setConsumeItem(false);
            if (event.getProjectile() instanceof AbstractArrow arrow) {
                arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            }
            Bukkit.getScheduler().runTask(plugin, player::updateInventory);
        }
    }

    /** The Infinity enchantment doesn't work on crossbows, so loading one is kept from taking the arrow here. */
    @EventHandler(ignoreCancelled = true)
    public void onLoadCrossbow(EntityLoadCrossbowEvent event) {
        if (event.getEntity() instanceof Player player && inRun(player)) {
            event.setConsumeItem(false);
            Bukkit.getScheduler().runTask(plugin, player::updateInventory);
        }
    }

    /** A drunk potion leaves no bottle behind in the consumable slots. */
    @EventHandler(ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (inRun(event.getPlayer()) && event.getItem().getType() == Material.POTION) {
            event.setReplacement(new ItemStack(Material.AIR));
        }
    }

    // ---- templates (admins) ------------------------------------------------------------

    private File folder(RoomType type) {
        return new File(templateFolder, type.folder);
    }

    private List<Structure> templates(RoomType type) {
        return templates.computeIfAbsent(type, t -> {
            List<Structure> loaded = new ArrayList<>();
            File[] files = folder(t).listFiles((dir, name) -> name.endsWith(".nbt"));
            for (File file : files == null ? new File[0] : files) {
                try {
                    loaded.add(Bukkit.getStructureManager().loadStructure(file));
                } catch (IOException | RuntimeException e) {
                    plugin.getLogger().log(Level.WARNING, "Could not load dungeon template " + file, e);
                }
            }
            return loaded;
        });
    }

    /** Names of the saved templates of a room type. */
    public List<String> templateNames(String typeWord) {
        RoomType type = RoomType.byWord(typeWord);
        String[] names = type == null ? null : folder(type).list((dir, name) -> name.endsWith(".nbt"));
        return names == null ? List.of() : Arrays.stream(names).map(n -> n.substring(0, n.length() - 4)).sorted().toList();
    }

    public List<String> roomTypeWords() {
        return Arrays.stream(RoomType.values()).map(t -> t.word).toList();
    }

    /** The corner of the template box around an admin standing on the floor in the middle of it. */
    private static Location templateOrigin(Player player) {
        Location feet = player.getLocation();
        return new Location(feet.getWorld(), feet.getBlockX() - 10, feet.getBlockY() - 1, feet.getBlockZ() - 10);
    }

    /** Remembers the box at {@code origin} before a shell or preview overwrites it. */
    private void remember(Player player, Location origin) {
        Structure before = Bukkit.getStructureManager().createStructure();
        before.fill(origin, new BlockVector(Room.SIZE, Room.HEIGHT, Room.SIZE), false);
        previews.computeIfAbsent(player.getUniqueId(), id -> new ArrayList<>()).add(new Snapshot(origin, before));
    }

    /**
     * Takes away the admin's latest shell or preview by putting back the blocks that were there before it.
     * Several are undone newest first, which is also right when they overlap.
     */
    public void clearPreview(Player player, boolean all) {
        List<Snapshot> list = previews.get(player.getUniqueId());
        if (list == null || list.isEmpty()) {
            error(player, "치울 틀이나 미리보기가 없어요. 서버를 다시 켜면 이전 기록은 사라져요.");
            return;
        }
        int count = 0;
        do {
            Snapshot snapshot = list.removeLast();
            snapshot.before().place(snapshot.origin(), false, StructureRotation.NONE, Mirror.NONE, 0, 1f, random);
            count++;
        } while (all && !list.isEmpty());
        info(player, (count == 1 ? "가장 최근에 지은 방을" : "지은 방 " + count + "개를") + " 치우고 원래 블록으로 되돌렸어요."
                + (list.isEmpty() ? "" : " 남은 방 " + list.size() + "개 · /던전 템플릿 치우기 전부"));
    }

    /** Builds a blank room shell around the admin, to decorate and save as a template. */
    public void buildShell(Player player) {
        if (inRun(player) || Dungeons.inDungeon(player)) {
            error(player, "던전 안에서는 틀을 지을 수 없어요.");
            return;
        }
        remember(player, templateOrigin(player));
        RoomBuilder.shell(templateOrigin(player));
        info(player, "빈 방 틀(21×9×21)을 만들었어요. 안을 꾸미고, 몹이 나올 자리에 자홍색 양털을 놓은 뒤 "
                + "방 가운데 바닥에 서서 /던전 템플릿 저장 <종류> <이름>을 입력하세요. 문은 생성할 때 자동으로 뚫려요.");
    }

    /**
     * Builds a room of the given type around the admin, to look at and edit: the saved template {@code name},
     * or with no name the built-in room in the look of {@code floor}. Spawn markers are left in as magenta wool,
     * so saving the box again (under the same name to replace it) keeps them.
     */
    public void previewTemplate(Player player, String typeWord, @Nullable String name, int floor) {
        RoomType type = RoomType.byWord(typeWord);
        if (type == null) {
            error(player, "종류는 " + String.join("·", roomTypeWords()) + " 중 하나예요.");
            return;
        }
        if (inRun(player) || Dungeons.inDungeon(player)) {
            error(player, "던전 안에서는 미리보기를 지을 수 없어요.");
            return;
        }
        Structure template = null;
        if (name != null) {
            if (!templateNames(typeWord).contains(name)) {
                error(player, type.word + " 방에 '" + name + "' 템플릿이 없어요. /던전 템플릿 목록 " + type.word);
                return;
            }
            try {
                template = Bukkit.getStructureManager().loadStructure(new File(folder(type), name + ".nbt"));
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "Could not load dungeon template " + name, e);
                error(player, "템플릿을 불러오지 못했어요. 서버 로그를 확인하세요.");
                return;
            }
        }
        remember(player, templateOrigin(player));
        RoomBuilder.preview(templateOrigin(player), type, floor, template, random);
        String what = name == null ? type.word + " 방의 기본 모양(" + floor + "층)" : type.word + " 방 템플릿 '" + name + "'";
        info(player, what + "을 지었어요. 자홍색 양털이 몹이 나오는 자리예요. 고친 뒤 방 가운데 바닥에 서서 "
                + "/던전 템플릿 저장 " + type.word + " " + (name == null ? "<이름>" : name) + "을 입력하면 "
                + (name == null ? "새 템플릿으로 저장돼요." : "이 템플릿을 덮어써요.") + " 치우려면 /던전 템플릿 치우기");
    }

    /** Saves the 21×9×21 box around the admin as a template of the given room type. */
    public void saveTemplate(Player player, String typeWord, String name) {
        RoomType type = RoomType.byWord(typeWord);
        if (type == null || !name.matches("[A-Za-z0-9_가-힣-]{1,32}")) {
            error(player, "종류는 " + String.join("·", roomTypeWords()) + " 중 하나, 이름은 글자·숫자·_·-만 쓸 수 있어요.");
            return;
        }
        File folder = folder(type);
        if (!folder.isDirectory() && !folder.mkdirs()) {
            error(player, "템플릿 폴더를 만들지 못했어요.");
            return;
        }
        Structure structure = Bukkit.getStructureManager().createStructure();
        structure.fill(templateOrigin(player), new BlockVector(Room.SIZE, Room.HEIGHT, Room.SIZE), false);
        try {
            Bukkit.getStructureManager().saveStructure(new File(folder, name + ".nbt"), structure);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save dungeon template " + name, e);
            error(player, "템플릿을 저장하지 못했어요. 서버 로그를 확인하세요.");
            return;
        }
        templates.remove(type);
        info(player, type.word + " 방 템플릿 '" + name + "'을(를) 저장했어요. 다음 층부터 쓰여요.");
    }

    public boolean deleteTemplate(String typeWord, String name) {
        RoomType type = RoomType.byWord(typeWord);
        if (type == null || !templateNames(typeWord).contains(name)) {
            return false;
        }
        templates.remove(type);
        return new File(folder(type), name + ".nbt").delete();
    }

    /** One line per run in progress, for admins. */
    public List<String> describeRuns() {
        List<String> lines = new ArrayList<>();
        for (DungeonRun run : runs) {
            List<String> names = new ArrayList<>();
            forMembers(run, player -> names.add(player.getName()));
            lines.add("슬롯 " + run.slot + " · " + run.run + "회차 " + run.floor + "/" + run.floorsInRun + "층 · " + String.join(", ", names));
        }
        return lines;
    }

    // ---- helpers ---------------------------------------------------------------------

    private List<Player> players(DungeonRun run) {
        List<Player> players = new ArrayList<>();
        forMembers(run, players::add);
        return players;
    }

    private void forMembers(DungeonRun run, java.util.function.Consumer<Player> action) {
        for (UUID id : List.copyOf(run.members)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                action.accept(player);
            }
        }
    }

    private static Title title(String main, String sub, int stayTicks) {
        return Title.title(Component.text(main, NamedTextColor.GOLD), Component.text(sub, NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(stayTicks * 50L), Duration.ofMillis(500)));
    }

    private static void info(Player player, String text) {
        player.sendMessage(Component.text("[던전] ", NamedTextColor.DARK_PURPLE).append(Component.text(text, NamedTextColor.GRAY)));
    }

    private static void error(Player player, String text) {
        player.sendMessage(Component.text("[던전] ", NamedTextColor.DARK_PURPLE).append(Component.text(text, NamedTextColor.RED)));
    }
}
