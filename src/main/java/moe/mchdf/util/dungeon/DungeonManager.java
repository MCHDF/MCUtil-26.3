package moe.mchdf.util.dungeon;

import moe.mchdf.util.Maintenance;
import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import moe.mchdf.util.custom.CustomItem;
import moe.mchdf.util.custom.Keys;
import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * The core of the procedural dungeon. A party of 1 to 3 enters a floor of 8 to 12 rooms built on a 7×7 grid in
 * a dedicated void world; a run (회차) is 3 to 5 floors, and clearing one confirms its rewards (seals and
 * return feathers, per person) before the party chooses to go on to a harder run.
 *
 * This class builds and clears floors, runs the fight state machine of combat and boss rooms, routes damage,
 * decides what a lethal hit means (out of the entry alone, down and spectating in a party) and takes players
 * in and out with an inventory of the dungeon's own ({@link SavedInventory}). What the rooms hold, what the
 * mobs are and what the players gather belongs to the modules ({@link DungeonModule}, {@link RoomHandler},
 * {@link Services}), which reach back in through {@link DungeonApi}. Silver, secret walls, the sidebar and
 * the inventory rules live in {@link CoreSilver}, {@link CoreSecrets}, {@link CoreSidebar} and
 * {@link CoreInventory}.
 *
 * Death never happens for real inside: a lethal hit is cancelled, so charms and death drops don't come into it.
 */
public final class DungeonManager implements Listener, DungeonApi {

    public static final String ADMIN_PERMISSION = "mcutil.dungeon.admin";
    public static final int MAX_PARTY = 4;

    /** Rewards for clearing one run, per person; upper seals: one from the first run, two more from the second on. */
    static final int SEALS_PER_RUN = 6;
    static final int UPPER_SEALS_PER_RUN = 1;
    static final int UPPER_SEALS_FROM_SECOND_RUN = 2;
    static final int FEATHERS_PER_RUN = 2;

    /** Upper seals for clearing this run: 1 for the first, 3 from the second on. */
    static int upperSeals(int run) {
        return UPPER_SEALS_PER_RUN + (run >= 2 ? UPPER_SEALS_FROM_SECOND_RUN : 0);
    }
    /** Floors of a run: chosen at random between these two, both included. */
    static final int MIN_FLOORS = 3;
    static final int MAX_FLOORS = 5;

    private static final int SLOT_SPACING = 2000;
    /** Floors alternate between these two heights, so the next one is built before the old one is cleared. */
    private static final int[] FLOOR_Y = {64, 104};
    private static final int TICK = 10;
    private static final int INVITE_TICKS = 60 * 20;
    /** After the first player walks into the boss room, the rest of the party has this long to follow. */
    private static final int BOSS_GATHER_TICKS = 15 * 20;
    /** Checks (of {@link #TICK} ticks) with an empty weapon slot before the weapon is handed out again. */
    private static final int WEAPON_MISSING_CHECKS = 16;
    /** Ticks a player revived at the start of a floor takes no damage. */
    private static final int REVIVE_GRACE_TICKS = 40;
    /** Ticks between two left clicks that both move a downed player's view on. */
    private static final int CYCLE_GAP_TICKS = 6;
    /** A doorway is not shut while a player is this close to its middle (it would close on them). */
    private static final double SEAL_CLEARANCE = 2.5;
    /** How close to a shut doorway a player is told why it is shut. */
    private static final double SEAL_HINT_RANGE = 4;
    /** The exit vote of a beaten floor boss: who said yes, from when, and how long it runs (60 seconds). */
    private static final String EXIT_VOTES = "core:exit_votes";
    private static final String EXIT_VOTE_START = "core:exit_vote_start";
    private static final String EXIT_WARNED = "core:exit_warned";
    private static final int EXIT_VOTE_TICKS = 1200;
    /** A melee hit counts once this share of the attack gauge has refilled since the player's last one. */
    private static final double MELEE_SPAM_GAUGE = 0.5;
    /** Every how many core ticks a downed player is shown whom they watch and how to switch. */
    private static final int WATCH_HINT_EVERY = 4;
    /** Beyond this distance a downed player is moved next to the member they will watch before the view locks on. */
    private static final double SPECTATE_RANGE = 32;

    private static final NamespacedKey SPEED_MODIFIER = new NamespacedKey("mcutil", "dungeon_speed");
    private static final NamespacedKey HEALTH_MODIFIER = new NamespacedKey("mcutil", "dungeon_health");
    private static final NamespacedKey ATTACK_SPEED_MODIFIER = new NamespacedKey("mcutil", "dungeon_attack_speed");
    private static final NamespacedKey REACH_MODIFIER = new NamespacedKey("mcutil", "dungeon_reach");

    private static final String FAIL_MESSAGE = "던전에서 쓰러졌어요. 끝낸 회차의 보상과 보스를 잡은 층의 인장은 지켰어요.";
    private static final String WIPE_MESSAGE = "파티가 모두 쓰러져서 던전이 끝났어요. 끝낸 회차의 보상과 보스를 잡은 층의 인장은 지켰어요.";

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
    /** Players this class is moving right now (a teleport, a change of view); anything else of the kind is refused. */
    private final Set<UUID> moving = new HashSet<>();
    /** Players who really died inside (a kill command, the void) and are restored when they respawn. */
    private final Map<UUID, PlayerState> respawning = new HashMap<>();
    private final Map<RoomType, List<Template>> templates = new HashMap<>();

    /** On a template's structure: the first and last floor of a run it is for. Absent: every floor. */
    private static final NamespacedKey TEMPLATE_FLOORS = new NamespacedKey("mcutil", "dungeon_template_floors");
    /** On a template's structure: present when the template is switched off and never picked for a run. */
    private static final NamespacedKey TEMPLATE_OFF = new NamespacedKey("mcutil", "dungeon_template_off");
    /** On a template's structure: the floor whose look it is built in. Absent (older templates): told from the blocks. */
    private static final NamespacedKey TEMPLATE_LOOK = new NamespacedKey("mcutil", "dungeon_template_look");
    /** A run has at most five floors; the rest is room to grow. */
    private static final int TEMPLATE_MAX_FLOOR = 9;

    /**
     * A hand-built room and the floors of a run it is for; {@code from} is 0 when it is for every floor. One
     * that is not {@code enabled} is kept but never picked for a run. {@code look} is the floor whose look its
     * blocks are in; on other floors they are swapped for that floor's ({@link RoomBuilder#retheme}).
     */
    record Template(String name, Structure structure, int from, int to, boolean enabled, int look) {
        boolean anyFloor() {
            return from == 0;
        }

        boolean fits(int floor) {
            return from <= floor && floor <= to;
        }

        /** "용암방", "용암방(3층)", "용암방(3-4층)", "용암방(꺼짐)". */
        String label() {
            String floors = anyFloor() ? "" : (from == to ? String.valueOf(from) : from + "-" + to) + "층";
            String off = enabled ? "" : "꺼짐";
            String note = floors.isEmpty() || off.isEmpty() ? floors + off : floors + " · " + off;
            return note.isEmpty() ? name : name + "(" + note + ")";
        }

        /** "모든 층", "3층", "3~4층". */
        String floorsText() {
            return anyFloor() ? "모든 층" : from == to ? from + "층" : from + "~" + to + "층";
        }
    }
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

    private final CoreSilver silver;
    private final CoreSecrets secrets;
    private final CoreSidebar sidebar;
    private final CoreInventory inventory;
    private final CorePractice practice;
    private final CoreWorkshop workshop;
    private final List<DungeonModule> modules;

    /** Counts the calls of {@link #tick()}. */
    private int coreTick;
    /** Above zero while {@link #damage} is dealing plugin damage, which the hit hooks must not see. */
    private int pluginDamage;
    private boolean shuttingDown;

    public DungeonManager(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
        this.saved = new SavedInventory(plugin);
        this.templateFolder = new File(plugin.getDataFolder(), "dungeon/templates");
        this.world = createWorld();
        this.silver = new CoreSilver(this);
        this.secrets = new CoreSecrets(this);
        this.sidebar = new CoreSidebar(this);
        this.inventory = new CoreInventory(this);
        this.practice = new CorePractice(this);
        this.workshop = new CoreWorkshop(this);
        for (Listener listener : List.of(silver, secrets, inventory, practice, workshop)) {
            Bukkit.getPluginManager().registerEvents(listener, plugin);
        }
        // Last, so a module's constructor finds a finished core behind the api.
        this.modules = List.copyOf(DungeonModules.create(this));
        for (DungeonModule module : modules) {
            if (module instanceof Listener listener) {
                Bukkit.getPluginManager().registerEvents(listener, plugin);
            }
        }
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, TICK, TICK);
        Bukkit.getScheduler().runTaskTimer(plugin, this::view, 1L, 2L);
        // Players already online (a plugin reload) who were left inside get their inventory back.
        Bukkit.getScheduler().runTask(plugin, () -> Bukkit.getOnlinePlayers().forEach(player -> {
            strip(player);
            restoreLeftover(player);
        }));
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
        // Players only; mobs still take it. Attacks that throw a player should hurt by themselves, not by the landing.
        world.setGameRule(GameRules.FALL_DAMAGE, false);
        world.setTime(18000);
        world.setStorm(false);
        return world;
    }

    public boolean inRun(Player player) {
        return byPlayer.containsKey(player.getUniqueId());
    }

    /**
     * In the practice room's template workshop, building in creative mode ({@link CoreWorkshop}): the hotbar
     * rules and the dungeon's item handling leave the player alone there.
     */
    boolean building(Player player) {
        return workshop.building(player);
    }

    /** {@code /던전 템플릿 도구}: the workshop's item again. */
    public void giveTemplateTool(Player player) {
        workshop.giveTool(player);
    }

    /** Takes everyone still inside back out with their inventory and stops the modules; called when the plugin stops. */
    public void shutdown() {
        shuttingDown = true;
        for (DungeonRun run : List.copyOf(runs)) {
            for (UUID id : List.copyOf(run.members)) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) {
                    exitAs(player, PlayerState.Exit.QUIT);
                    leave(player, "서버가 종료되어 던전에서 나왔어요. 확정된 보상은 지급했어요.");
                }
            }
            endRun(run);
        }
        silver.clearAll();
        DisplayFx.clear();
        each("shutdown", DungeonModule::shutdown);
    }

    // ---- modules ---------------------------------------------------------------------

    /** Calls a hook on every module; one module failing doesn't keep the others or the core from going on. */
    private void each(String hook, Consumer<DungeonModule> call) {
        for (DungeonModule module : modules) {
            try {
                call.accept(module);
            } catch (RuntimeException e) {
                report(module, hook, e);
            }
        }
    }

    void report(Object module, String hook, RuntimeException e) {
        plugin.getLogger().log(Level.WARNING, "Dungeon: " + module.getClass().getSimpleName() + " failed in " + hook, e);
    }

    /** Calls a hook of the handler of the room's type, if there is one. */
    private void handle(String hook, Room room, Consumer<RoomHandler> call) {
        RoomHandler handler = Services.handlers.get(room.type);
        if (handler == null) {
            return;
        }
        try {
            call.accept(handler);
        } catch (RuntimeException e) {
            report(handler, hook, e);
        }
    }

    // ---- DungeonApi: who and where -----------------------------------------------------

    @Override
    public Plugin plugin() {
        return plugin;
    }

    @Override
    public World world() {
        return world;
    }

    @Override
    public Random random() {
        return random;
    }

    @Override
    public @Nullable DungeonRun run(Player player) {
        return byPlayer.get(player.getUniqueId());
    }

    @Override
    public @Nullable PlayerState state(Player player) {
        DungeonRun run = byPlayer.get(player.getUniqueId());
        return run == null ? null : run.states.get(player.getUniqueId());
    }

    @Override
    public List<Player> players(DungeonRun run) {
        List<Player> players = new ArrayList<>();
        for (UUID id : run.members) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                players.add(player);
            }
        }
        return players;
    }

    @Override
    public List<Player> alive(DungeonRun run) {
        List<Player> players = players(run);
        players.removeIf(player -> run.states.get(player.getUniqueId()).down);
        return players;
    }

    @Override
    public List<Player> downed(DungeonRun run) {
        List<Player> players = players(run);
        players.removeIf(player -> !run.states.get(player.getUniqueId()).down);
        players.sort(Comparator.comparingInt(player -> run.states.get(player.getUniqueId()).downOrder));
        return players;
    }

    @Override
    public boolean isDown(Player player) {
        PlayerState state = state(player);
        return state != null && state.down;
    }

    @Override
    public @Nullable Room room(Player player) {
        DungeonRun run = run(player);
        if (run == null) {
            return null;
        }
        Location at = player.getLocation();
        for (Room room : run.rooms) {
            if (room.contains(at)) {
                return room;
            }
        }
        return null;
    }

    /** Whether the entry is still going on. */
    boolean active(DungeonRun run) {
        return runs.contains(run);
    }

    List<DungeonRun> activeRuns() {
        return List.copyOf(runs);
    }

    int now() {
        return Bukkit.getCurrentTick();
    }

    // ---- DungeonApi: silver --------------------------------------------------------------

    @Override
    public int silver(Player player) {
        PlayerState state = state(player);
        return state == null ? 0 : state.silver;
    }

    @Override
    public void addSilver(Player player, int amount) {
        silver.add(player, amount);
    }

    @Override
    public boolean spendSilver(Player player, int amount) {
        return silver.spend(player, amount);
    }

    @Override
    public void earnSilver(DungeonRun run, int amount, SilverSource source) {
        silver.earn(run, amount, source);
    }

    @Override
    public void dropSilver(DungeonRun run, @Nullable Room room, Location at, int amount, SilverSource source) {
        silver.drop(run, room, at, amount, source);
    }

    // ---- DungeonApi: health and damage ---------------------------------------------------

    @Override
    public double maxHealth(LivingEntity entity) {
        AttributeInstance health = entity.getAttribute(Attribute.MAX_HEALTH);
        return health == null ? 20 : health.getValue();
    }

    @Override
    public double heal(Player player, double amount) {
        PlayerState state = state(player);
        if (state == null || state.down || player.isDead() || amount <= 0) {
            return 0;
        }
        double before = player.getHealth();
        double after = Math.min(maxHealth(player), before + amount * Math.max(0, state.stats.raw(Stats.Stat.HEAL)));
        if (after <= before) {
            return 0;
        }
        player.setHealth(after);
        return after - before;
    }

    @Override
    public void refreshStats(Player player) {
        strip(player);
        PlayerState state = state(player);
        if (state == null) {
            return;
        }
        AttributeInstance health = player.getAttribute(Attribute.MAX_HEALTH);
        if (health != null) {
            double change = Math.max(state.stats.raw(Stats.Stat.MAX_HEALTH), Stats.MIN_MAX_HEALTH - health.getBaseValue());
            modify(health, HEALTH_MODIFIER, change, AttributeModifier.Operation.ADD_NUMBER);
        }
        // Slows are not capped by Stats; a floor keeps the player able to move and swing at all.
        modify(player.getAttribute(Attribute.MOVEMENT_SPEED), SPEED_MODIFIER, Math.max(-0.9, state.stats.speed()),
                AttributeModifier.Operation.ADD_SCALAR);
        modify(player.getAttribute(Attribute.ATTACK_SPEED), ATTACK_SPEED_MODIFIER,
                Math.max(-0.9, state.stats.raw(Stats.Stat.ATTACK_SPEED) + state.stats.raw(Stats.Stat.MELEE_ATTACK_SPEED)),
                AttributeModifier.Operation.ADD_SCALAR);
        modify(player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE), REACH_MODIFIER, state.stats.reach(),
                AttributeModifier.Operation.ADD_NUMBER);
        if (!player.isDead() && player.getHealth() > maxHealth(player)) {
            player.setHealth(maxHealth(player));
        }
    }

    private static void modify(@Nullable AttributeInstance attribute, NamespacedKey key, double value,
                               AttributeModifier.Operation operation) {
        if (attribute != null && value != 0) {
            // Transient: nothing of the dungeon is written into the player's file.
            attribute.addTransientModifier(new AttributeModifier(key, value, operation));
        }
    }

    /** Takes the core's attribute modifiers off the player. */
    private static void strip(Player player) {
        Map<Attribute, NamespacedKey> all = Map.of(Attribute.MAX_HEALTH, HEALTH_MODIFIER,
                Attribute.MOVEMENT_SPEED, SPEED_MODIFIER, Attribute.ATTACK_SPEED, ATTACK_SPEED_MODIFIER,
                Attribute.ENTITY_INTERACTION_RANGE, REACH_MODIFIER);
        all.forEach((attribute, key) -> {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance != null) {
                instance.removeModifier(key);
            }
        });
    }

    @Override
    public double weaponPower(Player player) {
        PlayerState state = state(player);
        double base = 1;
        if (Services.weapons != null) {
            try {
                base = Services.weapons.power(player);
            } catch (RuntimeException e) {
                report(Services.weapons, "power", e);
            }
        }
        return state == null ? base : base * state.stats.damageFactor();
    }

    @Override
    public void damage(Player source, LivingEntity target, double amount) {
        if (amount <= 0 || !target.isValid() || target.isDead()) {
            return;
        }
        // Plugin damage is not held back by the half second of grace a weapon hit leaves on the mob, and
        // leaves that grace as it found it: both the ticks and the damage a follow-up hit is measured against.
        int grace = target.getNoDamageTicks();
        double last = target.getLastDamage();
        pluginDamage++;
        try {
            target.setNoDamageTicks(0);
            target.damage(amount, source);
        } finally {
            pluginDamage--;
            if (target.isValid() && !target.isDead()) {
                target.setNoDamageTicks(grace);
                target.setLastDamage(last);
            }
        }
    }

    @Override
    public boolean pluginDamage() {
        return pluginDamage > 0;
    }

    /**
     * The exit takes the whole party down at once and the boss's reward altar goes with the floor, so going on
     * is a vote: a click on the exit is a yes, and the party goes as soon as everyone on their feet said yes.
     * So that nobody can hold the party forever, {@link #EXIT_VOTE_TICKS} after the first yes it goes if at
     * least half said yes ({@link #tickExitVote}). Alone, the click goes at once, asking once more first when
     * the boss's power-up has not been taken.
     */
    private void voteExit(DungeonRun run, Room room, Player clicker) {
        List<Player> alive = alive(run);
        List<String> unpicked = unpicked(run, alive);
        if (alive.size() <= 1) {
            int now = now();
            Object warned = room.data.get(EXIT_WARNED);
            if (!unpicked.isEmpty() && !(warned instanceof Integer tick && now - tick <= 200)) {
                room.data.put(EXIT_WARNED, now);
                info(clicker, "아직 보스 파워업을 고르지 않았어요. 그래도 가려면 자석석을 한 번 더 우클릭하세요.");
                return;
            }
            nextFloor(run);
            return;
        }
        @SuppressWarnings("unchecked")
        Set<UUID> votes = (Set<UUID>) room.data.computeIfAbsent(EXIT_VOTES, key -> new HashSet<UUID>());
        if (!votes.add(clicker.getUniqueId())) {
            info(clicker, "이미 찬성했어요. 다른 파티원을 기다리는 중이에요 (" + agreed(votes, alive) + "/" + alive.size() + ").");
            return;
        }
        room.data.putIfAbsent(EXIT_VOTE_START, now());
        long agreed = agreed(votes, alive);
        if (agreed >= alive.size()) {
            nextFloor(run);
            return;
        }
        for (Player member : players(run)) {
            info(member, clicker.getName() + "님이 다음 층으로 가는 데 찬성했어요 (" + agreed + "/" + alive.size()
                    + "). 자석석을 우클릭하면 찬성해요. 모두 찬성하면 바로, 아니면 " + EXIT_VOTE_TICKS / 20
                    + "초 뒤 절반 이상이 찬성했을 때 출발해요."
                    + (unpicked.isEmpty() ? "" : " 보스 파워업을 아직 안 고른 사람: " + String.join(", ", unpicked)));
        }
    }

    /**
     * A running exit vote: who has not said yes sees how it stands; when its time is up the party goes if at
     * least half said yes, and otherwise the vote ends.
     */
    private void tickExitVote(DungeonRun run, Room room, int now) {
        Object start = room.data.get(EXIT_VOTE_START);
        if (!(start instanceof Integer started) || run.runCleared) {
            return;
        }
        @SuppressWarnings("unchecked")
        Set<UUID> votes = (Set<UUID>) room.data.get(EXIT_VOTES);
        List<Player> alive = alive(run);
        long agreed = votes == null ? 0 : agreed(votes, alive);
        int left = EXIT_VOTE_TICKS - (now - started);
        if (agreed >= alive.size() || (left <= 0 && agreed * 2 >= alive.size())) {
            nextFloor(run);
            return;
        }
        if (left <= 0) {
            room.data.remove(EXIT_VOTES);
            room.data.remove(EXIT_VOTE_START);
            for (Player member : players(run)) {
                info(member, "다음 층 투표가 찬성 부족으로 끝났어요. 다시 가려면 자석석을 우클릭하세요.");
            }
            return;
        }
        Component bar = Component.text("다음 층 투표 " + agreed + "/" + alive.size() + " · 자석석 우클릭으로 찬성 · "
                + Math.max(1, left / 20) + "초", NamedTextColor.YELLOW);
        for (Player member : alive) {
            if (votes == null || !votes.contains(member.getUniqueId())) {
                member.sendActionBar(bar);
            }
        }
    }

    private static long agreed(Set<UUID> votes, List<Player> alive) {
        return alive.stream().filter(player -> votes.contains(player.getUniqueId())).count();
    }

    /** Names of the members on their feet who have not taken this floor's boss power-up. */
    private static List<String> unpicked(DungeonRun run, List<Player> alive) {
        List<String> names = new ArrayList<>();
        if (Services.powerUps == null) {
            return names;
        }
        for (Player member : alive) {
            if (!Services.powerUps.picked(member, "boss:" + run.depth)) {
                names.add(member.getName());
            }
        }
        return names;
    }

    @Override
    public void invulnerable(Player player, int ticks) {
        PlayerState state = state(player);
        if (state != null) {
            state.invulnerableUntil = Math.max(state.invulnerableUntil, now() + ticks);
        }
    }

    // ---- DungeonApi: items, entities, the rest ---------------------------------------------

    @Override
    public boolean canFit(Player player, ItemStack consumable) {
        return inRun(player) && inventory.canFit(player, consumable);
    }

    @Override
    public int giveConsumable(Player player, ItemStack consumable) {
        return inRun(player) ? inventory.give(player, consumable) : consumable.getAmount();
    }

    @Override
    public void refreshIndicator(Player player) {
        PlayerState state = state(player);
        if (state == null || !state.admitted || building(player)) {
            return;
        }
        ItemStack item = null;
        if (Services.powerUps != null) {
            try {
                item = Services.powerUps.indicator(player);
            } catch (RuntimeException e) {
                report(Services.powerUps, "indicator", e);
            }
        }
        player.getInventory().setItem(DungeonItems.INDICATOR_SLOT, item == null ? DungeonItems.emptyIndicator() : item);
    }

    @Override
    public boolean revive(Player downed, Location at, double healthFraction, int invulnerableTicks) {
        DungeonRun run = run(downed);
        PlayerState state = state(downed);
        if (run == null || state == null || !state.down) {
            return false;
        }
        standUp(run, downed, state, at, healthFraction, invulnerableTicks);
        return true;
    }

    @Override
    public <T extends Entity> T track(Room room, T entity) {
        if (room.retired) {
            // The room went away while whatever spawned this was still running.
            entity.remove();
        } else {
            room.entities.add(entity);
        }
        return entity;
    }

    private static boolean isAlly(Entity entity) {
        return entity.getPersistentDataContainer().has(DungeonKeys.ALLY);
    }

    /** Anything the dungeon spawned to fight, on either side. */
    static boolean isDungeonCreature(Entity entity) {
        return entity.getPersistentDataContainer().has(DungeonKeys.MOB);
    }

    @Override
    public boolean isDungeonMob(Entity entity) {
        return isDungeonCreature(entity) && !isAlly(entity);
    }

    @Override
    public boolean isBoss(Entity entity) {
        return entity.getPersistentDataContainer().has(DungeonKeys.BOSS);
    }

    @Override
    public boolean isElite(Entity entity) {
        return entity.getPersistentDataContainer().has(DungeonKeys.ELITE);
    }

    @Override
    public boolean crackWall(Location at, double radius) {
        return secrets.crack(at, radius);
    }

    @Override
    public int revealSecrets(DungeonRun run, Player player) {
        return secrets.reveal(run, player);
    }

    @Override
    public List<DungeonModule> modules() {
        return modules;
    }

    @Override
    public void info(Player player, String text) {
        player.sendMessage(Component.text("[던전] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.GRAY)));
    }

    @Override
    public void error(Player player, String text) {
        player.sendMessage(Component.text("[던전] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.RED)));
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
                .append(Component.text("[수락]", NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand("/dungeon 수락")))
                .append(Component.text(" "))
                .append(Component.text("[거절]", NamedTextColor.RED).clickEvent(ClickEvent.runCommand("/dungeon 거절"))));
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

    /**
     * Leaves the party (also on quitting). When the leader leaves, the next member in join order takes over;
     * the party only dissolves when one person would be left.
     */
    public void leaveParty(Player player) {
        UUID id = player.getUniqueId();
        UUID leader = partyOf.get(id);
        if (leader == null) {
            error(player, "파티에 들어 있지 않아요.");
            return;
        }
        List<UUID> members = parties.get(leader);
        if (members.size() <= 2) {
            partyMessage(members, "파티가 해산됐어요.");
            members.forEach(partyOf::remove);
            parties.remove(leader);
            return;
        }
        partyMessage(members, player.getName() + "님이 파티에서 나갔어요.");
        members.remove(id);
        partyOf.remove(id);
        if (!leader.equals(id)) {
            return;
        }
        // Hand the party to the next member; invites the old leader sent lapse with them.
        UUID next = members.getFirst();
        parties.remove(leader);
        parties.put(next, members);
        for (UUID member : members) {
            partyOf.put(member, next);
        }
        invites.values().removeIf(leader::equals);
        OfflinePlayer heir = Bukkit.getOfflinePlayer(next);
        partyMessage(members, heir.getName() + "님이 새 파티장이 됐어요.");
    }

    /**
     * /던전 스탯: the player's numbers inside right now, everything the modules have put into their {@link Stats}
     * already worked in: the weapon and what one hit of it deals, the damage and damage-taken factors, health,
     * speed and the rest, and where the entry stands. Power-ups themselves are listed by the indicator.
     */
    public void showStats(Player player) {
        DungeonRun run = run(player);
        PlayerState state = run == null ? null : run.states.get(player.getUniqueId());
        if (state == null || !state.admitted) {
            error(player, "던전 안에서만 볼 수 있어요.");
            return;
        }
        Stats stats = state.stats;
        player.sendMessage(Component.text("━━ 내 던전 스탯 ━━", NamedTextColor.GOLD));
        if (Services.weapons != null) {
            Services.WeaponOffer weapon = Services.weapons.current(player);
            double base = Services.weapons.power(player);
            player.sendMessage(statLine("무기", Component.text(weapon.name(), NamedTextColor.WHITE)
                    .append(Component.text(" · 한 방 약 " + PowerType.number(weaponPower(player))
                            + " (기본 " + PowerType.number(base) + ")", NamedTextColor.GRAY))));
        }
        double sum = stats.raw(Stats.Stat.DAMAGE);
        double cap = stats.damageCap();
        double mult = stats.raw(Stats.Stat.DAMAGE_MULT);
        player.sendMessage(statLine("주는 피해", Component.text("×" + PowerType.number(stats.damageFactor()), NamedTextColor.RED)
                .append(Component.text("  (공격력 +" + PowerType.percent(Math.min(cap, sum)) + " / 상한 +"
                        + PowerType.percent(cap) + (sum > cap ? ", 넘친 몫은 안 들어가요" : "")
                        + (Math.abs(mult - 1) > 1e-6 ? " · 별도 배율 ×" + PowerType.number(mult) : "") + ")", NamedTextColor.GRAY))));
        double taken = stats.takenFactor();
        player.sendMessage(statLine("받는 피해", Component.text("×" + PowerType.number(taken), NamedTextColor.AQUA)
                .append(Component.text(taken < 1 ? "  (" + PowerType.percent(1 - taken) + " 덜 받아요)"
                        : taken > 1 ? "  (" + PowerType.percent(taken - 1) + " 더 받아요)" : "", NamedTextColor.GRAY))));
        player.sendMessage(statLine("체력", Component.text(PowerType.number(player.getHealth()) + " / "
                + PowerType.number(maxHealth(player)), NamedTextColor.GREEN)
                .append(Component.text(player.getAbsorptionAmount() > 0
                        ? "  (흡수 +" + PowerType.number(player.getAbsorptionAmount()) + ")" : "", NamedTextColor.YELLOW))));
        List<String> more = new ArrayList<>();
        addPercent(more, "이동 속도", stats.speed());
        addPercent(more, "공격 속도", stats.raw(Stats.Stat.ATTACK_SPEED) + stats.raw(Stats.Stat.MELEE_ATTACK_SPEED));
        if (stats.raw(Stats.Stat.MELEE_ATTACK_SPEED) != 0) {
            // 날랜 손 speeds swings only, so the cannon's charge speed differs from the swing's.
            addPercent(more, "공명포 충전 속도", stats.raw(Stats.Stat.ATTACK_SPEED));
        }
        double overcharge = stats.raw(Stats.Stat.OVERCHARGE);
        if (overcharge > 0) {
            more.add("공명포 과충전 최대 +" + PowerType.percent(overcharge));
        }
        double sonic = stats.raw(Stats.Stat.RESONANCE_RANGE);
        if (sonic > 0) {
            more.add("공명포 사거리 " + PowerType.number(WeaponResonance.range(sonic)) + "블록");
        }
        if (stats.reach() > 0) {
            more.add("근접 사거리 +" + PowerType.number(stats.reach()) + "블록");
        }
        addPercent(more, "은화 획득", stats.raw(Stats.Stat.SILVER));
        double heal = stats.raw(Stats.Stat.HEAL);
        if (Math.abs(heal - 1) > 1e-6) {
            more.add("받는 회복 ×" + PowerType.number(heal));
        }
        if (!more.isEmpty()) {
            player.sendMessage(statLine("기타", Component.text(String.join(" · ", more), NamedTextColor.WHITE)));
        }
        String blessing = CoreRunBlessing.level(run.run) > 0 ? " · 회차 가호 " + CoreRunBlessing.level(run.run) + "단계" : "";
        player.sendMessage(statLine("진행", Component.text(run.run + "회차 " + run.floor + "/" + run.floorsInRun + "층 · 깊이 "
                + run.depth + " (" + Depth.zone(run.depth).label + ")" + blessing + " · " + run.partySize + "명 기준 난이도",
                NamedTextColor.WHITE)));
        player.sendMessage(statLine("은화", Component.text(silver(player) + "", NamedTextColor.WHITE)));
        player.sendMessage(Component.text(ModLink.has(player)
                ? " 파워업 목록은 장비창에서 봐요." : " 파워업 목록은 7번 칸을 우클릭해서 봐요.", NamedTextColor.DARK_GRAY));
    }

    private static Component statLine(String label, Component value) {
        return Component.text(" " + label + "  ", NamedTextColor.GRAY).append(value);
    }

    private static void addPercent(List<String> parts, String label, double fraction) {
        if (Math.abs(fraction) > 1e-6) {
            parts.add(label + " " + (fraction > 0 ? "+" : "-") + PowerType.percent(Math.abs(fraction)));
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

    private int rollFloors() {
        return MIN_FLOORS + random.nextInt(MAX_FLOORS - MIN_FLOORS + 1);
    }

    /** Starts an entry for the player's party (or the player alone). */
    public void enter(Player leader) {
        UUID partyLeader = partyOf.get(leader.getUniqueId());
        if (partyLeader != null && !partyLeader.equals(leader.getUniqueId())) {
            error(leader, "파티장만 입장을 시작할 수 있어요.");
            return;
        }
        if (Maintenance.blocks(leader, Maintenance.Feature.DUNGEON)) {
            return;
        }
        List<Player> players = new ArrayList<>();
        for (UUID id : partyMembers(leader)) {
            Player member = Bukkit.getPlayer(id);
            if (member == null || member.isDead()) {
                error(leader, "파티원이 모두 접속해 있어야 해요.");
                return;
            }
            // An admin leader passes maintenance, but that doesn't take the party in with them.
            if (!Maintenance.allows(member, Maintenance.Feature.DUNGEON)) {
                error(leader, "던전 점검 중이라 " + member.getName() + "님은 입장할 수 없어요.");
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
        run.floorsInRun = rollFloors();
        for (Player player : players) {
            run.members.add(player.getUniqueId());
            run.states.put(player.getUniqueId(), new PlayerState());
            byPlayer.put(player.getUniqueId(), run);
            player.showTitle(title("던전 생성 중", "잠시만 기다려 주세요", 60));
        }
        runs.add(run);
        buildFloor(run);
    }

    /**
     * An admin's practice entry: alone, one closed room, the practice menu in the bag's slot. Weapons,
     * power-ups and items are handed out and bosses and mobs called in from that menu ({@link CorePractice}).
     */
    public void enterPractice(Player player) {
        DungeonRun current = run(player);
        if (current != null) {
            if (current.practice) {
                practice.open(player);
            } else {
                error(player, "던전 판을 진행 중이에요. 연습방은 판 밖에서 들어가요.");
            }
            return;
        }
        if (Dungeons.inDungeon(player) || saved.exists(player.getUniqueId())) {
            error(player, "이미 던전 안에 있어요.");
            return;
        }
        if (partyOf.containsKey(player.getUniqueId())) {
            error(player, "연습방은 혼자 들어가요. 먼저 파티에서 나가 주세요.");
            return;
        }
        int slot = 0;
        while (usedSlots.contains(slot)) {
            slot++;
        }
        usedSlots.add(slot);
        DungeonRun run = new DungeonRun(slot, 1);
        run.practice = true;
        run.floorsInRun = 1;
        run.members.add(player.getUniqueId());
        run.states.put(player.getUniqueId(), new PlayerState());
        byPlayer.put(player.getUniqueId(), run);
        player.showTitle(title("연습방 준비 중", "잠시만 기다려 주세요", 60));
        runs.add(run);
        buildFloor(run);
    }

    /** Swaps the player's inventory for the dungeon's and puts them in the start room. */
    private boolean admit(Player player, DungeonRun run) {
        if (!saved.saveAndClear(player)) {
            error(player, "인벤토리를 저장하지 못해서 입장을 취소했어요. 관리자에게 알려주세요.");
            return false;
        }
        PlayerState state = run.states.get(player.getUniqueId());
        state.admitted = true;
        player.setGameMode(GameMode.ADVENTURE);
        refreshStats(player);
        player.setHealth(maxHealth(player));
        player.setFoodLevel(20);
        player.setSaturation(10);
        PlayerInventory items = player.getInventory();
        items.setItem(DungeonItems.BAG_SLOT, run.practice ? DungeonItems.practiceMenu() : DungeonItems.bag());
        items.setItem(DungeonItems.GIVE_UP_SLOT, DungeonItems.giveUp());
        items.setHeldItemSlot(DungeonItems.WEAPON_SLOT);
        move(player, run.start().arrival());
        sidebar.show(player, state);
        if (Services.weapons != null) {
            try {
                Services.weapons.giveStarting(player);
            } catch (RuntimeException e) {
                report(Services.weapons, "giveStarting", e);
            }
        }
        refreshIndicator(player);
        each("onEnter", module -> module.onEnter(run, player, state));
        // Once more, for whatever the modules set up for the player on entering.
        refreshIndicator(player);
        // A practice entry must not use up the blessing the player earned for a real one.
        if (!run.practice && Services.powerUps != null && player.getPersistentDataContainer().has(Keys.DUNGEON_BLESSING)) {
            player.getPersistentDataContainer().remove(Keys.DUNGEON_BLESSING);
            info(player, "던전 축복: 파워업 하나를 고르고 시작해요.");
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && run(player) == run && Services.powerUps != null) {
                    Services.powerUps.openPick(player,
                            new Services.PickSpec("blessing", 3, 1, 0, 1, false, false, false, null));
                }
            }, 30L);
        }
        return true;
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
     * Lays out and builds the next floor, one room a tick, then brings the party to it; the floor before it is
     * emptied afterwards. The run is busy (no room logic, no exits) until the new floor stands.
     */
    private void buildFloor(DungeonRun run) {
        run.busy = true;
        List<Room> old = run.rooms;
        run.floor++;
        run.depth++;
        List<Room> rooms = run.practice ? FloorPlan.practice() : FloorPlan.generate(random, run.depth);
        int y = FLOOR_Y[run.floorsBuilt++ % FLOOR_Y.length];
        for (Room room : rooms) {
            room.origin = new Location(world, run.slot * SLOT_SPACING + room.gx * Room.SIZE, y, room.gz * Room.SIZE);
        }
        for (Room room : rooms) {
            handle("plan", room, handler -> handler.plan(run, room));
        }
        run.building = rooms;
        int look = run.floor;
        new BukkitRunnable() {
            int index = 0;

            @Override
            public void run() {
                if (!active(run)) {
                    // The entry ended while its floor was going up: both floors go, and only then the slot.
                    cancel();
                    run.busy = false;
                    clearRooms(run, old);
                    clearRooms(run, rooms);
                    releaseIfDone(run);
                    return;
                }
                if (index < rooms.size()) {
                    Room room = rooms.get(index++);
                    keepLoaded(run, room);
                    Template template = run.practice ? null : template(room.type, look);
                    RoomBuilder.build(room, look, template == null ? null : template.structure(),
                            template == null ? look : template.look(), random);
                    handle("built", room, handler -> handler.built(run, room));
                    return;
                }
                cancel();
                run.rooms = rooms;
                run.building = List.of();
                run.busy = false;
                floorReady(run);
                clearRooms(run, old);
                releaseIfDone(run);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /**
     * Keeps the room's chunks loaded for as long as the entry has its slot, so what the handlers spawn in a
     * room far from every player is still there when the party arrives.
     */
    private void keepLoaded(DungeonRun run, Room room) {
        int x = room.origin.getBlockX();
        int z = room.origin.getBlockZ();
        for (int cx = x >> 4; cx <= (x + Room.SIZE - 1) >> 4; cx++) {
            for (int cz = z >> 4; cz <= (z + Room.SIZE - 1) >> 4; cz++) {
                if (run.tickets.add(((long) cx << 32) | (cz & 0xFFFFFFFFL))) {
                    world.addPluginChunkTicket(cx, cz, plugin);
                }
            }
        }
    }

    /** The new floor stands: the party goes to its start room, the downed get up, the modules are told. */
    private void floorReady(DungeonRun run) {
        Location start = run.start().arrival();
        for (UUID id : List.copyOf(run.members)) {
            Player player = Bukkit.getPlayer(id);
            PlayerState state = run.states.get(id);
            if (player == null || player.isDead()) {
                run.members.remove(id);
                byPlayer.remove(id);
            } else if (!state.admitted) {
                if (!admit(player, run)) {
                    run.members.remove(id);
                    byPlayer.remove(id);
                }
            } else if (state.down) {
                standUp(run, player, state, start, 1, REVIVE_GRACE_TICKS);
            } else {
                player.closeInventory();
                move(player, start);
            }
        }
        if (run.members.isEmpty()) {
            return;
        }
        if (run.floor == 1) {
            bless(run);
            each("onRunStart", module -> module.onRunStart(run));
        }
        each("onFloorStart", module -> module.onFloorStart(run));
        if (run.practice) {
            for (Player player : players(run)) {
                boolean mod = ModLink.has(player);
                player.showTitle(title("연습방", mod ? "장비창에서 연습 메뉴를 열어요" : "8번 칸의 연습 메뉴를 우클릭하세요", 60));
                info(player, "연습방이에요. " + (mod ? "장비창의 연습 메뉴" : "8번 칸의 연습 메뉴")
                        + "(또는 /던전 연습)로 무기·파워업·소모품을 받고 보스·몹을 불러요."
                        + " 보상은 없고, 쓰러질 피해를 받으면 체력이 다시 차요. "
                        + (mod ? "나갈 때도 장비창에서 나가요." : "9번 칸으로 나가요."));
                refreshIndicator(player);
            }
            return;
        }
        String sub = run.floor == run.floorsInRun ? "이번 회차의 마지막 층이에요"
                : run.floor == 1 ? "이번 회차는 " + run.floorsInRun + "층이에요 · 보스 방을 찾아 처치하세요"
                : "보스 방을 찾아 처치하세요";
        for (Player player : players(run)) {
            if (!ModMap.card(player, run, "floor", sub)) {
                player.showTitle(title(run.run + "회차 · " + run.floor + "/" + run.floorsInRun + "층", sub, 60));
            }
            player.playSound(Sound.sound(Key.key("block.portal.travel"), Sound.Source.MASTER, 0.3f, 1.4f), Sound.Emitter.self());
            refreshIndicator(player);
        }
    }

    /** A run starts: everyone's 회차 가호 grows to the run's step, and what it adds to max health is healed. */
    void bless(DungeonRun run) {
        for (Player player : players(run)) {
            PlayerState state = run.states.get(player.getUniqueId());
            if (state == null) {
                continue;
            }
            double before = maxHealth(player);
            CoreRunBlessing.apply(state.stats, run.run);
            refreshStats(player);
            if (CoreRunBlessing.level(run.run) > 0) {
                double gained = maxHealth(player) - before;
                if (gained > 0 && !state.down) {
                    heal(player, gained);
                }
                info(player, CoreRunBlessing.describe(run.run));
            }
        }
    }

    /** Tells the rooms' handlers the rooms are going away and removes what was tracked for them. */
    private void retire(DungeonRun run, List<Room> rooms) {
        for (Room room : rooms) {
            if (room.retired) {
                continue;
            }
            room.retired = true;
            handle("removed", room, handler -> handler.removed(run, room));
            room.entities.forEach(Entity::remove);
            room.entities.clear();
            room.mobs.forEach(Entity::remove);
            room.mobs.clear();
        }
    }

    /** Retires the rooms at once, then empties them one a tick, so a whole floor never lands on a single tick. */
    private void clearRooms(DungeonRun run, List<Room> rooms) {
        retire(run, rooms);
        if (rooms.isEmpty()) {
            return;
        }
        if (!plugin.isEnabled()) {
            // Shutting down: nothing can be scheduled. Leftover blocks are overwritten by whatever is built there next.
            rooms.forEach(RoomBuilder::removeEntities);
            return;
        }
        run.clearing++;
        new BukkitRunnable() {
            int index = 0;

            @Override
            public void run() {
                if (index < rooms.size()) {
                    RoomBuilder.clear(rooms.get(index++));
                    return;
                }
                cancel();
                run.clearing--;
                releaseIfDone(run);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Frees the entry's slot and chunks once the entry is over and none of its rooms is left standing. */
    private void releaseIfDone(DungeonRun run) {
        if (active(run) || run.busy || run.clearing > 0 || !usedSlots.remove(run.slot)) {
            return;
        }
        for (long ticket : run.tickets) {
            world.removePluginChunkTicket((int) (ticket >> 32), (int) ticket, plugin);
        }
        run.tickets.clear();
    }

    private void nextFloor(DungeonRun run) {
        if (run.busy) {
            return;
        }
        hideBossBar(run);
        logIncome(run);
        for (Player player : players(run)) {
            // The mod's card for the new floor follows as soon as it stands.
            if (!ModLink.has(player)) {
                player.showTitle(title("다음 층으로", "층을 만드는 중이에요", 40));
            }
        }
        buildFloor(run);
    }

    private void nextRun(DungeonRun run) {
        logIncome(run);
        run.run++;
        run.floor = 0;
        run.floorsInRun = rollFloors();
        run.runCleared = false;
        run.bossesBeaten = 0;
        run.states.values().forEach(state -> state.wantsContinue = false);
        nextFloor(run);
    }

    private void logIncome(DungeonRun run) {
        if (!run.income.isEmpty()) {
            plugin.getLogger().info(CoreSilver.incomeLine(run));
            run.income.clear();
        }
    }

    /** Ends an entry nobody is left in: its rooms are emptied and its slot is free again after that. */
    private void endRun(DungeonRun run) {
        if (!runs.remove(run)) {
            return;
        }
        hideBossBar(run);
        logIncome(run);
        silver.clear(run);
        // The blocks of an entry that ends while its floor is being built are cleared by buildFloor on its next
        // tick; the handlers hear of every room now, before the modules drop their records of the entry.
        if (!run.busy) {
            clearRooms(run, run.rooms);
        } else {
            retire(run, run.rooms);
            retire(run, run.building);
        }
        each("onRunEnd", module -> module.onRunEnd(run));
        releaseIfDone(run);
    }

    // ---- room logic (every 10 ticks) ---------------------------------------------------

    private void tick() {
        int now = now();
        coreTick++;
        for (DungeonRun run : List.copyOf(runs)) {
            if (run.members.isEmpty()) {
                endRun(run);
                continue;
            }
            if (run.busy) {
                continue;
            }
            if (run.practice) {
                workshop.tick(run);
            }
            for (Player player : alive(run)) {
                if (!building(player)) {
                    keepWeapon(player, run.states.get(player.getUniqueId()));
                }
            }
            watch(run);
            sealPaths(run);
            for (Room room : List.copyOf(run.rooms)) {
                // A hook may have ended the entry or sent the party to the next floor.
                if (!active(run) || run.busy || room.retired) {
                    break;
                }
                tickRoom(run, room, now);
            }
            if (!active(run) || run.busy) {
                continue;
            }
            each("tick", module -> module.tick(run, now));
            secrets.tick(run, coreTick);
            for (Player player : players(run)) {
                sidebar.update(run, player, run.states.get(player.getUniqueId()));
            }
        }
        silver.tick(now);
    }

    /** Keeps the screens of players with the MCUtil mod up to date. */
    private void view() {
        for (DungeonRun run : List.copyOf(runs)) {
            for (Player player : players(run)) {
                PlayerState state = run.states.get(player.getUniqueId());
                if (state != null && state.admitted && ModLink.has(player)) {
                    ModLink.state(player, new Wire.Dungeon(true, run.practice, building(player)));
                    each("view", module -> module.view(run, player, state));
                }
            }
        }
    }

    private void tickRoom(DungeonRun run, Room room, int now) {
        List<Player> alive = alive(run);
        if (room.state == Room.State.FIGHTING) {
            tickFight(run, room, alive, now);
            return;
        }
        if (room.type == RoomType.BOSS && room.state == Room.State.CLEARED) {
            tickExitVote(run, room, now);
            if (!active(run) || run.busy) {
                return;
            }
        }
        boolean fightRoom = room.type == RoomType.COMBAT || room.type == RoomType.BOSS;
        if (fightRoom && room.state == Room.State.IDLE && partyIsIn(room, alive, now)) {
            startFight(run, room, alive, now);
            return;
        }
        List<Player> inside = new ArrayList<>(alive);
        inside.removeIf(player -> !room.contains(player.getLocation()));
        handle("tick", room, handler -> handler.tick(run, room, inside, now));
    }

    /**
     * Whether an idle fight room should lock now: everyone on their feet is inside. The boss room doesn't wait
     * for stragglers for ever: 15 seconds after the first player walks in, the rest are brought to its entrance.
     */
    private boolean partyIsIn(Room room, List<Player> alive, int now) {
        if (alive.isEmpty()) {
            return false;
        }
        List<Player> outside = new ArrayList<>(alive);
        outside.removeIf(player -> room.contains(player.getLocation()));
        if (outside.size() == alive.size()) {
            room.enteredBy = null;
        } else if (room.enteredBy == null) {
            for (Player player : alive) {
                if (!outside.contains(player)) {
                    room.enteredBy = room.nearestDoor(player.getLocation());
                    break;
                }
            }
        }
        if (outside.isEmpty()) {
            return true;
        }
        if (room.type != RoomType.BOSS) {
            return false;
        }
        if (outside.size() == alive.size()) {
            room.enteredTick = -1;
            return false;
        }
        if (room.enteredTick < 0) {
            room.enteredTick = now;
            int seconds = BOSS_GATHER_TICKS / 20;
            alive.forEach(player -> info(player, "보스 방에 파티원이 들어갔어요. " + seconds
                    + "초 뒤에 나머지 파티원을 입구로 옮기고 보스전을 시작해요."));
            return false;
        }
        if (now - room.enteredTick < BOSS_GATHER_TICKS) {
            return false;
        }
        Location entrance = entrance(room);
        for (Player player : outside) {
            player.closeInventory();
            move(player, entrance);
        }
        return true;
    }

    /** The player spot the template marked, else two blocks inside the doorway the others came in through, facing in. */
    private static Location entrance(Room room) {
        if (room.marked(RoomSpot.PLAYER) != null) {
            return room.arrival();
        }
        if (room.enteredBy != null) {
            return RoomBuilder.insideDoor(room, room.enteredBy, 2);
        }
        for (Dir dir : room.doors) {
            if (!room.hidden.contains(dir)) {
                return RoomBuilder.insideDoor(room, dir, 2);
            }
        }
        return room.center();
    }

    /**
     * An unfought combat room only lets the party back the way it came: its doorways to rooms nobody has been
     * in stay shut until it is won ({@link Room#sealed}). A fight starts only with everyone inside, so without
     * this one member waiting outside let the others walk through combat rooms to the shop and the treasure.
     * A doorway opens as soon as the room beyond is visited by another way; one is never shut on a player
     * standing in it, and the start room is never shut out.
     */
    private void sealPaths(DungeonRun run) {
        List<Player> alive = alive(run);
        for (Room room : run.rooms) {
            if (room.type != RoomType.COMBAT || room.state != Room.State.IDLE || room.origin == null) {
                continue;
            }
            for (Dir dir : room.doors) {
                if (room.hidden.contains(dir)) {
                    continue;
                }
                Room beyond = neighbour(run, room, dir);
                boolean shut = beyond != null && !beyond.visited && beyond.type != RoomType.START;
                if (shut == room.sealed.contains(dir)) {
                    continue;
                }
                Location door = RoomBuilder.doorCenter(room, dir);
                if (shut && someoneNear(alive, door, SEAL_CLEARANCE)) {
                    continue;
                }
                RoomBuilder.fillDoor(room, dir, shut ? RoomBuilder.DOOR_LOCK : org.bukkit.Material.AIR);
                if (shut) {
                    room.sealed.add(dir);
                } else {
                    room.sealed.remove(dir);
                }
            }
            if (room.sealed.isEmpty()) {
                continue;
            }
            for (Player player : alive) {
                for (Dir dir : room.sealed) {
                    if (player.getLocation().distanceSquared(RoomBuilder.doorCenter(room, dir)) <= SEAL_HINT_RANGE * SEAL_HINT_RANGE) {
                        player.sendActionBar(Component.text("파티 전원이 이 방에 모여 전투를 끝내야 지나갈 수 있어요",
                                NamedTextColor.GRAY));
                        break;
                    }
                }
            }
        }
    }

    private static @Nullable Room neighbour(DungeonRun run, Room room, Dir dir) {
        for (Room other : run.rooms) {
            if (other.gx == room.gx + dir.dx && other.gz == room.gz + dir.dz) {
                return other;
            }
        }
        return null;
    }

    private static boolean someoneNear(List<Player> players, Location at, double range) {
        for (Player player : players) {
            if (player.getWorld().equals(at.getWorld()) && player.getLocation().distanceSquared(at) <= range * range) {
                return true;
            }
        }
        return false;
    }

    private void startFight(DungeonRun run, Room room, List<Player> players, int now) {
        if (Services.handlers.get(room.type) == null) {
            // Nothing to fight in a room nobody furnished.
            clearRoom(run, room, now);
            return;
        }
        room.state = Room.State.FIGHTING;
        room.waveStartTick = now;
        RoomBuilder.setLocked(room, true);
        room.sealed.clear();
        Sound slam = Sound.sound(Key.key("block.iron_door.close"), Sound.Source.BLOCK, 1f, 0.7f);
        players.forEach(player -> player.playSound(slam, Sound.Emitter.self()));
        handle("fightStart", room, handler -> handler.fightStart(run, room, players));
        each("onFightStart", module -> module.onFightStart(run, room, players));
    }

    private void tickFight(DungeonRun run, Room room, List<Player> players, int now) {
        room.mobs.removeIf(mob -> !mob.isValid() || mob.isDead());
        RoomHandler handler = Services.handlers.get(room.type);
        boolean won = true;
        if (handler != null) {
            try {
                won = handler.fightTick(run, room, players, now);
            } catch (RuntimeException e) {
                report(handler, "fightTick", e);
                won = false;
            }
        }
        if (won && active(run) && !run.busy && room.state == Room.State.FIGHTING) {
            clearRoom(run, room, now);
        }
    }

    /** The fight is won: doors open, the modules are told, and after the boss the way on appears. */
    private void clearRoom(DungeonRun run, Room room, int now) {
        room.state = Room.State.CLEARED;
        room.clearedTick = now;
        room.mobs.forEach(Entity::remove);
        room.mobs.clear();
        RoomBuilder.setLocked(room, false);
        room.sealed.clear();
        boolean boss = room.type == RoomType.BOSS;
        boolean lastFloor = run.floor >= run.floorsInRun;
        if (boss) {
            // A beaten boss brings the downed back at once, in time for its reward altar and what the run gives.
            for (Player player : downed(run)) {
                standUp(run, player, run.states.get(player.getUniqueId()), entrance(room), 1, REVIVE_GRACE_TICKS);
            }
        }
        List<Player> players = alive(run);
        Sound open = Sound.sound(Key.key("block.iron_door.open"), Sound.Source.BLOCK, 1f, 1f);
        players.forEach(player -> player.playSound(open, Sound.Emitter.self()));
        each("onRoomCleared", module -> module.onRoomCleared(run, room, players));
        if (!boss || !active(run)) {
            return;
        }
        each("onBossDefeated", module -> module.onBossDefeated(run, room, players));
        if (!active(run)) {
            return;
        }
        if (run.practice) {
            // No way on and nothing earned: the room goes back to waiting for the next boss called in.
            practice.bossBeaten(run, room);
            return;
        }
        hideBossBar(run);
        room.spot(RoomSpot.EXIT, room.center()).getBlock().setType(RoomBuilder.EXIT_BLOCK, false);
        Sound cheer = Sound.sound(Key.key("ui.toast.challenge_complete"), Sound.Source.MASTER, 0.7f, 1f);
        if (!lastFloor) {
            run.bossesBeaten++;
            for (Player player : players(run)) {
                player.playSound(cheer, Sound.Emitter.self());
                String sub = "방 가운데 자석석을 우클릭하면 다음 층으로 가요";
                if (!ModMap.card(player, run, "clear", sub)) {
                    player.showTitle(title(run.floor + "층 클리어", sub, 60));
                }
            }
            return;
        }
        run.runCleared = true;
        run.bossesBeaten = 0;
        for (Player player : players(run)) {
            PlayerState state = run.states.get(player.getUniqueId());
            state.seals += SEALS_PER_RUN;
            state.feathers += FEATHERS_PER_RUN;
            state.upperSeals += upperSeals(run.run);
            player.playSound(cheer, Sound.Emitter.self());
            String sub = "보상이 확정됐어요. 자석석을 우클릭해 귀환하거나 계속하세요";
            if (!ModMap.card(player, run, "run", sub)) {
                player.showTitle(title(run.run + "회차 클리어!", sub, 80));
            }
            info(player, run.run + "회차 보상 확정: 일반 인장 " + SEALS_PER_RUN
                    + ", 상위 인장 " + upperSeals(run.run) + ", 귀환의 깃털 " + FEATHERS_PER_RUN
                    + " · 보상 가방에서 볼 수 있어요.");
        }
    }

    void hideBossBar(DungeonRun run) {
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
        } else if (++state.weaponMissing >= WEAPON_MISSING_CHECKS) {
            state.weaponMissing = 0;
            if (Services.weapons != null) {
                try {
                    Services.weapons.reissue(player);
                } catch (RuntimeException e) {
                    report(Services.weapons, "reissue", e);
                }
            }
        }
    }

    // ---- down and up -----------------------------------------------------------------

    /** A lethal hit in a party with someone still standing: the player stays, watching through a member's eyes. */
    private void goDown(DungeonRun run, Player player, PlayerState state) {
        state.down = true;
        state.downOrder = run.downCounter++;
        state.watching = null;
        world.spawnParticle(Particle.SOUL, player.getLocation().add(0, 1, 0), 30, 0.3, 0.6, 0.3, 0.03);
        player.closeInventory();
        player.setFireTicks(0);
        player.setGameMode(GameMode.SPECTATOR);
        player.playSound(Sound.sound(Key.key("entity.wither.death"), Sound.Source.MASTER, 0.4f, 1.4f), Sound.Emitter.self());
        info(player, "쓰러졌어요. 파티원 시점으로 관전해요(Shift: 다음 파티원). 되살림을 받거나 파티원이 이 층 보스를 잡으면 바로 되살아나요.");
        for (Player member : players(run)) {
            if (!member.equals(player)) {
                info(member, player.getName() + "님이 쓰러졌어요. 이 층 보스를 잡으면 바로 되살아나요.");
            }
        }
        each("onDown", module -> module.onDown(run, player, state));
        watch(run);
    }

    /** Puts a downed player back on their feet. */
    private void standUp(DungeonRun run, Player player, PlayerState state, Location at, double healthFraction,
                         int invulnerableTicks) {
        state.down = false;
        state.watching = null;
        moving.add(player.getUniqueId());
        try {
            if (player.getGameMode() == GameMode.SPECTATOR) {
                player.setSpectatorTarget(null);
            }
            player.setGameMode(GameMode.ADVENTURE);
            player.teleport(at);
        } finally {
            moving.remove(player.getUniqueId());
        }
        player.setFallDistance(0);
        player.setFireTicks(0);
        double max = maxHealth(player);
        if (!player.isDead()) {
            player.setHealth(Math.clamp(max * healthFraction, 1, max));
        }
        state.invulnerableUntil = Math.max(state.invulnerableUntil, now() + invulnerableTicks);
        player.playSound(Sound.sound(Key.key("item.totem.use"), Sound.Source.MASTER, 0.5f, 1.2f), Sound.Emitter.self());
        for (Player member : players(run)) {
            info(member, member.equals(player) ? "되살아났어요." : player.getName() + "님이 되살아났어요.");
        }
        each("onRevive", module -> module.onRevive(run, player, state));
    }

    /** Keeps every downed player's view on a member who is on their feet. */
    private void watch(DungeonRun run) {
        List<Player> alive = alive(run);
        if (alive.isEmpty()) {
            return;
        }
        for (Player player : downed(run)) {
            PlayerState state = run.states.get(player.getUniqueId());
            Player target = state.watching == null ? null : Bukkit.getPlayer(state.watching);
            if (target == null || !alive.contains(target)) {
                target = alive.getFirst();
                state.watching = target.getUniqueId();
            }
            spectate(player, target);
            if (coreTick % WATCH_HINT_EVERY == 0) {
                sendWatchHint(player, target, alive.size());
            }
        }
    }

    /** Locks a downed player's view to the member; a no-op when it already is. */
    private void spectate(Player player, Player target) {
        if (player.getGameMode() != GameMode.SPECTATOR) {
            player.setGameMode(GameMode.SPECTATOR);
        }
        if (target.equals(player.getSpectatorTarget())) {
            return;
        }
        boolean far = !player.getWorld().equals(target.getWorld())
                || player.getLocation().distanceSquared(target.getLocation()) > SPECTATE_RANGE * SPECTATE_RANGE;
        moving.add(player.getUniqueId());
        try {
            if (far) {
                // The client has to see the member before it can take their view: the next check locks on.
                player.setSpectatorTarget(null);
                player.teleport(target.getLocation());
            } else {
                player.setSpectatorTarget(target);
            }
        } finally {
            moving.remove(player.getUniqueId());
        }
    }

    /** A downed player may not leave the view they were given. */
    @EventHandler(ignoreCancelled = true)
    public void onStopSpectating(PlayerStopSpectatingEntityEvent event) {
        if (isDown(event.getPlayer()) && !moving.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /** Nor pick another one by clicking on something. */
    @EventHandler(ignoreCancelled = true)
    public void onStartSpectating(PlayerStartSpectatingEntityEvent event) {
        if (isDown(event.getPlayer()) && !moving.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /**
     * A downed player's Shift moves the view on to the next member on their feet. Shift is what leaves a view
     * in vanilla, and the client sends it while spectating (a right click it does not send at all).
     */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (event.isSneaking()) {
            cycleView(event.getPlayer());
        }
    }

    /** A left click does the same, for those who try it first. */
    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        cycleView(event.getPlayer());
    }

    private void cycleView(Player player) {
        DungeonRun run = run(player);
        PlayerState state = run == null ? null : run.states.get(player.getUniqueId());
        if (state == null || !state.down || now() - state.lastCycleTick < CYCLE_GAP_TICKS) {
            return;
        }
        state.lastCycleTick = now();
        List<Player> alive = alive(run);
        if (alive.size() < 2) {
            player.sendActionBar(Component.text("지금은 관전할 다른 파티원이 없어요", NamedTextColor.GRAY));
            return;
        }
        int index = 0;
        for (int i = 0; i < alive.size(); i++) {
            if (alive.get(i).getUniqueId().equals(state.watching)) {
                index = i + 1;
            }
        }
        Player next = alive.get(index % alive.size());
        state.watching = next.getUniqueId();
        spectate(player, next);
        player.playSound(Sound.sound(Key.key("ui.button.click"), Sound.Source.MASTER, 0.4f, 1.4f), Sound.Emitter.self());
        sendWatchHint(player, next, alive.size());
    }

    /** "관전: 이름", with the key to switch when there is someone else to switch to. */
    private static void sendWatchHint(Player player, Player target, int standing) {
        Component text = Component.text("관전: ", NamedTextColor.GRAY).append(Component.text(target.getName(), NamedTextColor.WHITE));
        if (standing >= 2) {
            text = text.append(Component.text("  ·  Shift: 다음 파티원", NamedTextColor.DARK_GRAY));
        }
        player.sendActionBar(text);
    }

    // ---- leaving ---------------------------------------------------------------------

    /** Records why the player is about to leave, for the record site. The first reason given stands. */
    private void exitAs(Player player, PlayerState.Exit exit) {
        DungeonRun run = byPlayer.get(player.getUniqueId());
        PlayerState state = run == null ? null : run.states.get(player.getUniqueId());
        if (state != null && state.exit == null) {
            state.exit = exit;
        }
    }

    /**
     * Takes the player out of their entry's bookkeeping; their inventory is still the dungeon's. Everything
     * the dungeon put on them goes, the modules are told, and if nobody is left standing the entry ends for
     * the rest too.
     */
    private @Nullable PlayerState detach(Player player) {
        DungeonRun current = byPlayer.get(player.getUniqueId());
        if (current != null && current.practice) {
            // Out of build mode first: the workshop is saved and the practice inventory is back on.
            workshop.forget(player, current);
        }
        DungeonRun run = byPlayer.remove(player.getUniqueId());
        if (run == null) {
            return null;
        }
        run.members.remove(player.getUniqueId());
        if (run.bossBar != null) {
            player.hideBossBar(run.bossBar);
        }
        int before = run.partySize;
        if (!run.members.isEmpty() && run.members.size() < run.partySize && !shuttingDown) {
            // Someone left (quit, gave up, died out of the entry): what comes next is scaled to who is left,
            // and the modules rescale what is already running in their onLeave.
            run.partySize = run.members.size();
        }
        PlayerState state = run.states.get(player.getUniqueId());
        // What a failed or abandoned run still gives; a cleared run has already been paid in full.
        state.seals += run.bossesBeaten;
        if (state.admitted) {
            state.admitted = false;
            state.down = false;
            state.stats.clearAll();
            strip(player);
            player.setAbsorptionAmount(0);
            each("onLeave", module -> module.onLeave(run, player, state));
            sidebar.hide(player, state);
            ModLink.send(player, new Wire.Dungeon(false, false, false));
            ModLink.forget(player);
        }
        if (run.members.isEmpty()) {
            endRun(run);
        } else if (shuttingDown) {
            return state;
        } else if (alive(run).isEmpty()) {
            for (Player member : players(run)) {
                if (run(member) == run) {
                    exitAs(member, PlayerState.Exit.DEAD);
                    leave(member, WIPE_MESSAGE);
                }
            }
        } else {
            watch(run);
            if (run.runCleared) {
                checkContinue(run);
            }
            if (run.partySize < before) {
                for (Player member : players(run)) {
                    info(member, player.getName() + "님이 나가서 난이도를 " + run.partySize + "명 기준으로 다시 맞췄어요.");
                }
            }
        }
        return state;
    }

    /** Leaves the dungeon: survival inventory back, everything gathered inside gone, rewards handed out. */
    public void leave(Player player, String message) {
        PlayerState state = detach(player);
        finish(player, state, true, message);
    }

    private void finish(Player player, @Nullable PlayerState state, boolean teleport, String message) {
        strip(player);
        moving.add(player.getUniqueId());
        ItemStack cursor;
        try {
            if (player.getGameMode() == GameMode.SPECTATOR && player.getSpectatorTarget() != null) {
                player.setSpectatorTarget(null);
            }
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

    /**
     * A hit nobody saved the player from. With someone else still on their feet the player goes down and
     * watches; otherwise the entry ends in failure for everyone left in it.
     */
    private void fall(DungeonRun run, Player player, PlayerState state) {
        if (run.practice) {
            player.setHealth(maxHealth(player));
            player.setFireTicks(0);
            invulnerable(player, REVIVE_GRACE_TICKS);
            info(player, "연습: 쓰러질 피해를 받아서 체력을 다시 채웠어요.");
            return;
        }
        if (run.runCleared) {
            // The run is won and its rewards are fixed. A leftover fire or wither tick must not put someone
            // down now: a spectator can't answer "return or go on", and the party would wait on them.
            player.setHealth(Math.min(1, maxHealth(player)));
            return;
        }
        List<Player> others = alive(run);
        others.remove(player);
        if (!others.isEmpty()) {
            goDown(run, player, state);
            return;
        }
        world.spawnParticle(Particle.SOUL, player.getLocation().add(0, 1, 0), 30, 0.3, 0.6, 0.3, 0.03);
        boolean party = run.members.size() > 1;
        Sound toll = Sound.sound(Key.key("entity.wither.death"), Sound.Source.MASTER, 0.4f, 1.4f);
        for (Player member : players(run)) {
            if (run(member) == run) {
                exitAs(member, PlayerState.Exit.DEAD);
                leave(member, party ? WIPE_MESSAGE : FAIL_MESSAGE);
                member.playSound(toll, Sound.Emitter.self());
            }
        }
    }

    @Override
    public void openGiveUp(Player player) {
        DungeonRun run = run(player);
        if (run == null) {
            error(player, "던전 안에서만 쓸 수 있어요.");
            return;
        }
        if (run.practice) {
            leave(player, "연습방에서 나왔어요.");
            return;
        }
        if (isDown(player)) {
            // A spectator can't click in a window, so the question is asked in chat.
            player.sendMessage(Component.text("[던전] ", NamedTextColor.GOLD)
                    .append(Component.text("던전을 포기할까요? 끝낸 회차의 보상과 보스를 잡은 층의 인장은 지켜요. ", NamedTextColor.GRAY))
                    .append(Component.text("[포기하고 나가기]", NamedTextColor.RED)
                            .clickEvent(ClickEvent.runCommand("/dungeon 포기 확인"))));
            return;
        }
        player.openInventory(DungeonMenus.giveUp(run));
    }

    @Override
    public void openPractice(Player player) {
        practice.open(player);
    }

    /** Gives up without asking again: the confirmed answer of the give-up window or of the chat question. */
    @Override
    public void giveUp(Player player) {
        DungeonRun run = run(player);
        if (run == null) {
            error(player, "던전 안에서만 쓸 수 있어요.");
            return;
        }
        for (Player member : players(run)) {
            if (!member.equals(player)) {
                info(member, player.getName() + "님이 던전을 포기했어요.");
            }
        }
        exitAs(player, PlayerState.Exit.GAVE_UP);
        leave(player, "던전을 포기했어요. 끝낸 회차의 보상과 보스를 잡은 층의 인장은 지켰어요.");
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

    /** A click in one of the core's own windows ({@link DungeonMenus}). */
    void menuClick(Player player, DungeonRun run, DungeonMenus.Holder holder, int slot) {
        PlayerState state = run.states.get(player.getUniqueId());
        switch (holder.kind) {
            case GIVE_UP -> {
                player.closeInventory();
                if (slot == DungeonMenus.YES_SLOT) {
                    giveUp(player);
                }
            }
            case RUN_CLEAR -> {
                if (!run.runCleared) {
                    player.closeInventory();
                } else if (slot == DungeonMenus.YES_SLOT) {
                    player.closeInventory();
                    exitAs(player, PlayerState.Exit.RETURN);
                    leave(player, "던전에서 귀환했어요.");
                } else if (slot == DungeonMenus.NO_SLOT) {
                    player.closeInventory();
                    state.wantsContinue = true;
                    long chosen = run.members.stream().filter(id -> run.states.get(id).wantsContinue).count();
                    for (Player member : players(run)) {
                        info(member, player.getName() + "님이 다음 회차를 골랐어요. (" + chosen + "/" + run.members.size() + ")");
                    }
                    checkContinue(run);
                }
            }
            default -> {
            }
        }
    }

    // ---- combat events ---------------------------------------------------------------

    /**
     * Who may hurt whom, and a player's weapon hit on a dungeon mob: the damage stats first, then the modules'
     * {@link DungeonModule#onHit} and {@link DungeonModule#afterHit}. Plugin damage ({@link #damage}) passes
     * through untouched.
     */
    @EventHandler(ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        Entity direct = event.getDamager();
        Entity source = direct instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter
                ? shooter : direct;
        Entity victim = event.getEntity();
        if (victim instanceof Player target && inRun(target)) {
            // No friendly fire, from players or from the mobs on their side.
            if (source instanceof Player || isAlly(source)) {
                event.setCancelled(true);
            }
            return;
        }
        if (source instanceof Player attacker) {
            DungeonRun run = run(attacker);
            if (run == null) {
                return;
            }
            PlayerState state = run.states.get(attacker.getUniqueId());
            if (isAlly(victim) || state.down) {
                event.setCancelled(true);
                return;
            }
            if (pluginDamage > 0 || !isDungeonMob(victim) || !(victim instanceof LivingEntity living)) {
                return;
            }
            if (direct == attacker && event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK && spammed(attacker, state)) {
                event.setCancelled(true);
                return;
            }
            DungeonModule.Hit hit = new DungeonModule.Hit(attacker, state, run, living,
                    direct instanceof Projectile projectile ? projectile : null,
                    event.getDamage() * state.stats.damageFactor());
            each("onHit", module -> module.onHit(hit));
            each("afterHit", module -> module.afterHit(hit));
            event.setDamage(Math.max(0, hit.damage));
            return;
        }
        // Stray arrows, fireballs and blasts don't hurt a creature's own side.
        if (isDungeonCreature(source) && isDungeonCreature(victim) && isAlly(source) == isAlly(victim)) {
            event.setCancelled(true);
        }
    }

    /**
     * Dungeon mobs and bosses (not the players' allies) have no grace period after a hit: every hit lands, whoever and whatever it comes
     * from. Set on the first damage a creature takes (the grace check comes before the event, so from then on).
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onCreatureDamaged(EntityDamageEvent event) {
        if (event.getEntity() instanceof LivingEntity living && !(living instanceof Player) && isDungeonMob(living)
                && living.getMaximumNoDamageTicks() != 0) {
            living.setMaximumNoDamageTicks(0);
            living.setNoDamageTicks(0);
        }
    }

    /**
     * Without a grace period a spammed melee weapon would out-damage full swings, so a player's melee hit that
     * comes before half of their attack gauge has refilled since their last one does nothing. Hits in the same
     * tick (a sweep) all count.
     */
    private boolean spammed(Player attacker, PlayerState state) {
        int now = now();
        if (now == state.lastMeleeTick) {
            return false;
        }
        org.bukkit.attribute.AttributeInstance speed = attacker.getAttribute(Attribute.ATTACK_SPEED);
        double full = 20 / Math.max(0.1, speed == null ? 4 : speed.getValue());
        if (now - state.lastMeleeTick < full * MELEE_SPAM_GAUGE) {
            return true;
        }
        state.lastMeleeTick = now;
        return false;
    }

    /** Damage to a player inside: the reduction stats, then the modules' {@link DungeonModule#onHurt}. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        DungeonRun run = run(player);
        if (run == null) {
            return;
        }
        PlayerState state = run.states.get(player.getUniqueId());
        if (run.busy || state.down || now() < state.invulnerableUntil) {
            event.setCancelled(true);
            return;
        }
        LivingEntity attacker = null;
        if (event instanceof EntityDamageByEntityEvent by) {
            Entity source = by.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter
                    ? shooter : by.getDamager();
            attacker = source instanceof LivingEntity living ? living : null;
        }
        DungeonModule.Hurt hurt = new DungeonModule.Hurt(player, state, run, attacker, event,
                event.getDamage() * state.stats.takenFactor());
        each("onHurt", module -> module.onHurt(hurt));
        event.setDamage(Math.max(0, hurt.damage));
    }

    /**
     * A wind charge bursts at the feet and vanilla pushes from there towards the eyes, so that even a miss threw
     * players up to the ceiling, again and again. Inside, a burst only shoves them along the floor. Wind charges
     * are the only real explosions here: every other blast is the plugin's own.
     */
    @EventHandler(ignoreCancelled = true)
    public void onGust(EntityKnockbackEvent event) {
        if (event.getCause() == EntityKnockbackEvent.Cause.EXPLOSION && event.getEntity() instanceof Player player
                && inRun(player)) {
            event.setKnockback(event.getKnockback().setY(0));
        }
    }

    /**
     * Nobody dies inside: a hit that would kill is cancelled. A module may save the player
     * ({@link DungeonModule#onLethal}); otherwise they go down or the entry ends. This runs before anything
     * that reacts to a death, so charms never see one.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        DungeonRun run = run(player);
        if (run == null || event.getFinalDamage() < player.getHealth()) {
            return;
        }
        event.setCancelled(true);
        PlayerState state = run.states.get(player.getUniqueId());
        if (state.down) {
            return;
        }
        for (DungeonModule module : modules) {
            try {
                if (module.onLethal(run, player, state)) {
                    return;
                }
            } catch (RuntimeException e) {
                report(module, "onLethal", e);
            }
        }
        fall(run, player, state);
    }

    /** Dungeon mobs fight the players and their allies, allies fight the mobs, and neither turns on its own side. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        LivingEntity target = event.getTarget();
        if (target == null || !isDungeonCreature(event.getEntity())) {
            return;
        }
        boolean allowed = isAlly(event.getEntity()) ? isDungeonMob(target)
                : target instanceof Player || isAlly(target);
        if (!allowed) {
            event.setCancelled(true);
        }
    }

    /** Dungeon creatures leave nothing of the vanilla game behind; a kill by a player is passed to the modules. */
    @EventHandler
    public void onMobDeath(EntityDeathEvent event) {
        LivingEntity mob = event.getEntity();
        if (!isDungeonCreature(mob)) {
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        Player killer = mob.getKiller();
        DungeonRun run = killer == null || isAlly(mob) ? null : run(killer);
        if (run == null) {
            return;
        }
        Room room = null;
        for (Room candidate : run.rooms) {
            if (candidate.mobs.contains(mob)) {
                room = candidate;
            }
        }
        if (room == null) {
            room = run.roomAt(mob.getLocation());
        }
        DungeonModule.Kill kill = new DungeonModule.Kill(killer, run.states.get(killer.getUniqueId()), run, room, mob,
                pluginDamage > 0);
        each("onKill", module -> module.onKill(kill));
    }

    /**
     * Reinforcements, jockeys and anything else the game would add on its own stay out of the dungeon; what the
     * plugin spawns comes in, with the pieces of a split slime and the vexes of an evoker's spell.
     */
    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (!Dungeons.isDungeonWorld(event.getLocation().getWorld())) {
            return;
        }
        switch (event.getSpawnReason()) {
            case CUSTOM, COMMAND, SLIME_SPLIT, SPELL -> {
            }
            default -> event.setCancelled(true);
        }
    }

    /** Explosions hurt in the dungeon but never break a block of it. */
    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        if (Dungeons.isDungeonWorld(event.getLocation().getWorld())) {
            event.blockList().clear();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (Dungeons.isDungeonWorld(event.getBlock().getWorld())) {
            event.blockList().clear();
        }
    }

    /** A real death inside (a kill command, the void): nothing drops, and the respawn puts everything back. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        exitAs(player, PlayerState.Exit.DEAD);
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
                finish(player, state, false, FAIL_MESSAGE);
            }
        });
    }

    // ---- joining and quitting --------------------------------------------------------

    /** Quitting mid-run forfeits the run in progress; what was earned waits in the claim box. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        invites.remove(player.getUniqueId());
        if (partyOf.containsKey(player.getUniqueId())) {
            leaveParty(player);
        }
        PlayerState state = respawning.remove(player.getUniqueId());
        if (state == null) {
            exitAs(player, PlayerState.Exit.QUIT);
            state = detach(player);
        }
        sidebar.forget(player.getUniqueId());
        if (state != null) {
            strip(player);
            rewards(player, state).forEach(item -> store.addClaim(player.getUniqueId(), item));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Modifiers written into the player's file by an entry that never ended properly.
        strip(player);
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
        if (isDown(player)) {
            // A spectator's own ways of getting about (the teleport menu, a click on a mob).
            event.setCancelled(true);
        } else if (inRun(player)) {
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

    /** Hunger never moves inside: nothing to eat, and sprinting is always there. */
    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && inRun(player)) {
            event.setCancelled(true);
        }
    }

    /** A full hunger bar would heal for free, so that regeneration is off; every other healing stays. */
    @EventHandler(ignoreCancelled = true)
    public void onSatiatedRegain(EntityRegainHealthEvent event) {
        if (event.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                && event.getEntity() instanceof Player player && inRun(player)) {
            event.setCancelled(true);
        }
    }

    // ---- interacting -----------------------------------------------------------------

    /** The core's own right clicks: the way on after the boss, and the fixed items of the hotbar. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        DungeonRun run = run(player);
        if (run == null || event.getHand() != EquipmentSlot.HAND || building(player)
                || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        PlayerState state = run.states.get(player.getUniqueId());
        if (!state.admitted || state.down) {
            return;
        }
        if (Services.powerUps != null && Services.powerUps.choosing(player)) {
            // The click picks a power-up on the stage in front of the player.
            return;
        }
        Block block = event.getClickedBlock();
        if (block != null && !run.busy && block.getType() == RoomBuilder.EXIT_BLOCK) {
            Room room = run.roomAt(block.getLocation());
            if (room != null && room.type == RoomType.BOSS && room.state == Room.State.CLEARED) {
                event.setCancelled(true);
                if (run.runCleared) {
                    player.openInventory(DungeonMenus.runClear(run));
                } else {
                    voteExit(run, room, player);
                }
                return;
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
            case "practice" -> {
                event.setCancelled(true);
                if (run.practice) {
                    practice.open(player);
                }
            }
            case "indicator" -> {
                event.setCancelled(true);
                if (Services.powerUps != null) {
                    try {
                        Services.powerUps.showList(player);
                    } catch (RuntimeException e) {
                        report(Services.powerUps, "showList", e);
                    }
                }
            }
            default -> {
            }
        }
    }

    /**
     * What the modules left alone: chests, doors, levers and the like in a room do nothing (ender chests
     * included), and the off hand, which holds the relic, never uses its item by a right click. This runs
     * after the modules, so the blocks they do want clicked reach them first.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractLast(PlayerInteractEvent event) {
        if (!inRun(event.getPlayer()) || building(event.getPlayer())) {
            return;
        }
        Block block = event.getClickedBlock();
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && block != null && block.getType().isInteractable()) {
            event.setUseInteractedBlock(Event.Result.DENY);
        }
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    // ---- templates (admins) ------------------------------------------------------------

    private File folder(RoomType type) {
        return new File(templateFolder, type.folder);
    }

    private List<Template> templates(RoomType type) {
        return templates.computeIfAbsent(type, t -> {
            List<Template> loaded = new ArrayList<>();
            File[] files = folder(t).listFiles((dir, name) -> name.endsWith(".nbt"));
            for (File file : files == null ? new File[0] : files) {
                try {
                    Structure structure = Bukkit.getStructureManager().loadStructure(file);
                    int[] floors = structure.getPersistentDataContainer().get(TEMPLATE_FLOORS, PersistentDataType.INTEGER_ARRAY);
                    boolean ranged = floors != null && floors.length == 2 && floors[0] >= 1 && floors[0] <= floors[1];
                    String name = file.getName();
                    Integer look = structure.getPersistentDataContainer().get(TEMPLATE_LOOK, PersistentDataType.INTEGER);
                    loaded.add(new Template(name.substring(0, name.length() - 4), structure,
                            ranged ? floors[0] : 0, ranged ? floors[1] : 0,
                            !structure.getPersistentDataContainer().has(TEMPLATE_OFF),
                            look != null && look >= 1 ? look : RoomBuilder.guessLook(structure)));
                } catch (IOException | RuntimeException e) {
                    plugin.getLogger().log(Level.WARNING, "Could not load dungeon template " + file, e);
                }
            }
            loaded.sort(java.util.Comparator.comparing(Template::name));
            return loaded;
        });
    }

    /**
     * A template for a room of this type on this floor of a run: one saved for the floor if there is any,
     * otherwise one saved for every floor, otherwise null (the built-in room). Switched-off templates don't count.
     */
    private @Nullable Template template(RoomType type, int floor) {
        List<Template> all = templates(type).stream().filter(Template::enabled).toList();
        List<Template> choices = all.stream().filter(t -> t.fits(floor)).toList();
        if (choices.isEmpty()) {
            choices = all.stream().filter(Template::anyFloor).toList();
        }
        return choices.isEmpty() ? null : choices.get(random.nextInt(choices.size()));
    }

    /** The saved templates of a room type with the floors they are for: "용암방(3층)". */
    public List<String> templateLabels(String typeWord) {
        RoomType type = RoomType.byWord(typeWord);
        return type == null ? List.of() : templates(type).stream().map(Template::label).toList();
    }

    /** {first, last} of "3" or "3-4", {0, 0} of "전체", null if it is neither. */
    private static int @Nullable [] parseFloors(String text) {
        if (text.equals("전체") || text.equalsIgnoreCase("all")) {
            return new int[]{0, 0};
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d)(?:-(\\d))?").matcher(text);
        if (!matcher.matches()) {
            return null;
        }
        int from = Integer.parseInt(matcher.group(1));
        int to = matcher.group(2) == null ? from : Integer.parseInt(matcher.group(2));
        return from >= 1 && from <= to && to <= TEMPLATE_MAX_FLOOR ? new int[]{from, to} : null;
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
     * or with no name the built-in room in the look of {@code floor}. The marks ({@link RoomSpot}) are left in as
     * wool, so saving the box again (under the same name to replace it) keeps them.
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
        Template template = null;
        if (name != null) {
            template = findTemplate(type, name);
            if (template == null) {
                error(player, type.word + " 방에 '" + name + "' 템플릿이 없어요. /던전 템플릿 목록 " + type.word);
                return;
            }
            // A saved template is shown in the look it was built in, so saving it again changes nothing.
            floor = template.look();
        }
        remember(player, templateOrigin(player));
        RoomBuilder.preview(templateOrigin(player), type, floor, template == null ? null : template.structure(),
                template == null ? floor : template.look(), random);
        String what = name == null ? type.word + " 방의 기본 모양(" + floor + "층)" : type.word + " 방 템플릿 '" + name + "'";
        String marks = String.join(", ", RoomSpot.of(type).stream().map(spot -> spot.color + " " + spot.label).toList());
        info(player, what + "을 지었어요. 위치 표시 양털: " + marks + ". 고친 뒤 방 가운데 바닥에 서서 "
                + "/던전 템플릿 저장 " + type.word + " " + (name == null ? "<이름>" : name) + "을 입력하면 "
                + (name == null ? "새 템플릿으로 저장돼요." : "이 템플릿을 덮어써요.") + " 치우려면 /던전 템플릿 치우기");
    }

    /**
     * Saves the 21×9×21 box around the admin as a template of the given room type.
     *
     * @param floorsText "3" or "3-4" for those floors of a run, "전체" for every floor, or null to keep the
     *                   floors of the template being overwritten (every floor for a new one)
     */
    public void saveTemplate(Player player, String typeWord, String name, @Nullable String floorsText) {
        RoomType type = RoomType.byWord(typeWord);
        int[] floors = floorsText == null ? null : parseFloors(floorsText);
        if (floorsText != null && floors == null) {
            error(player, "층은 3, 3-4처럼 1~" + TEMPLATE_MAX_FLOOR + " 사이로 쓰거나 전체라고 쓰세요.");
            return;
        }
        if (type == null || !validTemplateName(name)) {
            error(player, "종류는 " + String.join("·", roomTypeWords()) + " 중 하나, 이름은 글자·숫자·_·-만 쓸 수 있어요.");
            return;
        }
        Template old = findTemplate(type, name);
        if (floors == null) {
            floors = old == null ? new int[]{0, 0} : new int[]{old.from(), old.to()};
        }
        if (!writeTemplate(type, name, templateOrigin(player), floors, old == null || old.enabled(), 0)) {
            error(player, "템플릿을 저장하지 못했어요. 서버 로그를 확인하세요.");
            return;
        }
        String where = floors[0] == 0 ? "모든 층" : (floors[0] == floors[1] ? floors[0] + "층" : floors[0] + "~" + floors[1] + "층");
        info(player, type.word + " 방 템플릿 '" + name + "'을(를) " + where + "용으로 저장했어요."
                + (old == null || old.enabled() ? " 다음에 짓는 층부터 쓰여요." : " 사용이 꺼져 있어서 던전에는 아직 안 나와요."));
    }

    public boolean deleteTemplate(String typeWord, String name) {
        RoomType type = RoomType.byWord(typeWord);
        return type != null && templateNames(typeWord).contains(name) && deleteTemplate(type, name);
    }

    // The template workshop of the practice room ({@link CoreWorkshop}) works with these.

    static boolean validTemplateName(String name) {
        return name.matches("[A-Za-z0-9_가-힣-]{1,32}");
    }

    /** The saved templates of a room type, by name. */
    List<Template> templateList(RoomType type) {
        return templates(type);
    }

    @Nullable Template findTemplate(RoomType type, String name) {
        for (Template template : templates(type)) {
            if (template.name().equals(name)) {
                return template;
            }
        }
        return null;
    }

    /**
     * Saves the 21×9×21 box at {@code origin} as the template {@code name} of the type, replacing one of that
     * name. {@code floors} is {first, last}, or {0, 0} for every floor. {@code look} is the floor whose look the
     * box is built in (its blocks are swapped for another floor's when the room is put up there), or 0 to tell
     * from the blocks.
     */
    boolean writeTemplate(RoomType type, String name, Location origin, int[] floors, boolean enabled, int look) {
        File folder = folder(type);
        if (!folder.isDirectory() && !folder.mkdirs()) {
            plugin.getLogger().severe("Could not create the dungeon template folder " + folder);
            return false;
        }
        Structure structure = Bukkit.getStructureManager().createStructure();
        structure.fill(origin, new BlockVector(Room.SIZE, Room.HEIGHT, Room.SIZE), false);
        structure.getPersistentDataContainer().set(TEMPLATE_LOOK, PersistentDataType.INTEGER,
                look > 0 ? look : RoomBuilder.guessLook(structure));
        if (floors[0] > 0) {
            structure.getPersistentDataContainer().set(TEMPLATE_FLOORS, PersistentDataType.INTEGER_ARRAY, floors);
        }
        if (!enabled) {
            structure.getPersistentDataContainer().set(TEMPLATE_OFF, PersistentDataType.BOOLEAN, true);
        }
        try {
            Bukkit.getStructureManager().saveStructure(new File(folder, name + ".nbt"), structure);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save dungeon template " + name, e);
            return false;
        }
        templates.remove(type);
        return true;
    }

    /** Switches a template on or off for runs; its blocks stay as they are. */
    boolean setTemplateEnabled(RoomType type, String name, boolean enabled) {
        Template template = findTemplate(type, name);
        if (template == null) {
            return false;
        }
        File file = new File(folder(type), name + ".nbt");
        try {
            Structure structure = Bukkit.getStructureManager().loadStructure(file);
            if (enabled) {
                structure.getPersistentDataContainer().remove(TEMPLATE_OFF);
            } else {
                structure.getPersistentDataContainer().set(TEMPLATE_OFF, PersistentDataType.BOOLEAN, true);
            }
            Bukkit.getStructureManager().saveStructure(file, structure);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not switch dungeon template " + name, e);
            return false;
        }
        templates.remove(type);
        return true;
    }

    boolean deleteTemplate(RoomType type, String name) {
        templates.remove(type);
        return new File(folder(type), name + ".nbt").delete();
    }

    /** Sends the player somewhere inside the dungeon world without the teleport guard stopping it. */
    void moveTo(Player player, Location to) {
        move(player, to);
    }

    /** One line per run in progress, for admins. */
    public List<String> describeRuns() {
        List<String> lines = new ArrayList<>();
        for (DungeonRun run : runs) {
            List<String> names = new ArrayList<>();
            for (Player player : players(run)) {
                names.add(player.getName() + (run.states.get(player.getUniqueId()).down ? "(쓰러짐)" : ""));
            }
            lines.add((run.practice ? "[연습] " : "") + "슬롯 " + run.slot + " · " + run.run + "회차 " + run.floor + "/" + run.floorsInRun + "층 · 깊이 "
                    + run.depth + " · " + String.join(", ", names));
        }
        return lines;
    }

    // ---- helpers ---------------------------------------------------------------------

    private static Title title(String main, String sub, int stayTicks) {
        return Title.title(Component.text(main, NamedTextColor.GOLD), Component.text(sub, NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(stayTicks * 50L), Duration.ofMillis(500)));
    }
}
