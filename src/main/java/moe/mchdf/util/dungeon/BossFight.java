package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EvokerFangs;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Slime;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * One boss fight in one boss room, and the base class of every boss.
 *
 * <h2>What the base does</h2>
 * It holds the boss's health itself (the entity never loses any), so damage can be capped per hit, stop at
 * a phase boundary and be shared by a second body. It runs the state machine (intro, idle, telegraph,
 * active, recover, phase change, stun) every {@link #STEP} ticks, chooses patterns by weight and cooldown,
 * applies the run traits, the enrage timer, the anti-cheese rules, the boss bar and the rewards, and removes
 * everything it made when the fight ends: bodies, summons, displays, projectiles and temporary blocks.
 *
 * <h2>Adding a boss</h2>
 * <ol>
 * <li>Write {@code BossXxx extends BossFight} with a constructor taking the {@link Spec}.</li>
 * <li>{@link #spawnBody}: spawn the mob with {@link #spawn} and switch off what vanilla would do against the
 * fight (strip goals with {@link #stripGoals} if the boss only acts through patterns, set
 * {@link #heightLimit} for a flyer). The base tags it, names it and gives it knockback resistance.</li>
 * <li>{@link #patterns}: register the attacks with {@link #pattern}. A pattern draws its warning in
 * {@code onStart} with the helpers below, which already use the common telegraph language, and does its
 * damage in {@code onFire}. Damage is always a factor of {@link #attack()}, between 0.5 and 2.</li>
 * <li>Override the hooks you need: {@link #onPhase} (summons, new behaviour), {@link #onIdle} (movement
 * between patterns), {@link #onDamaged}, {@link #onProjectileHit}, {@link #onSummonDamaged},
 * {@link #takenFactor}, {@link #holdsStill}.</li>
 * <li>Add one row to {@link BossType}.</li>
 * </ol>
 *
 * <h2>Helpers</h2>
 * Warnings: {@link #circle}, {@link #rect}, {@link Line} (charge lines; lock them {@link #AIM_LOCK} ticks
 * before firing), {@link #safeZone}. Damage: {@link #strike} (warning plus hit, repeats under the 메아리
 * trait), {@link #blast}, {@link #hurt}, {@link #hazard} (a zone that stays). Movement: {@link #dash},
 * {@link #leap}, {@link #keepRange}, {@link #freeze}, {@link #stun}. Things: {@link #summon}, {@link #shoot},
 * {@link #shootFrom}, {@link #prop}, {@link #tempBlock}. Time: {@link #later}, {@link #every} (both die with
 * the fight). A phase's number is {@link #phase}; {@link #lastPhase()} tells the awakened phase apart.
 *
 * <h2>Less common needs</h2>
 * A swing in front of the body: {@link #fan} (warning), {@link #slash} (warning plus hit), {@link #combo} (a
 * chain of them). A straight attack: {@link #along} finds who stands on the line. Damage that armour does
 * not lessen: {@link #pierce}. A second body sharing the pool (a rider): {@link #adopt}. A body the class
 * moves itself because its vanilla AI must stay off: {@link #puppet} and {@link #walk}. Something players
 * break (a heart, a ward): {@link #fixture}, hit through {@link #onSummonDamaged}; a weak point that ends the
 * phase when it breaks: {@link #breakPhase}. Evoker fangs that only show the bite: {@link #fangs}.
 *
 * <h2>A fight without patterns</h2>
 * A boss whose fight the MCUtil mod draws ({@link BossType#drawn}, {@link BossVoidQueen}) goes by a clock of its
 * own: it overrides {@link #tick}, {@link #damage}, {@link #invulnerable}, {@link #hurtFeedback} and {@link #watch},
 * says more than the bar does with {@link #tell}, and ends the fight with {@link #finish}. What only the mod shows
 * is struck through {@link #onSwing} and through a {@link #ghost}.
 */
abstract class BossFight {

    /** Everything a fight is made from. */
    record Spec(BossModule module, DungeonRun run, Room room, BossType type, boolean awakened, boolean strong) {
    }

    enum State { INTRO, IDLE, TELEGRAPH, ACTIVE, RECOVER, PHASE_CHANGE, STUNNED, DYING, DONE }

    /**
     * A piece of work run every step with the ticks since it was added (so {@link #STEP} on its first
     * call); it ends by returning false.
     */
    interface Ticker {
        boolean tick(int elapsed);
    }

    /** Ticks between two steps of the fight's own timer. */
    static final int STEP = 2;
    static final int INTRO_TICKS = 60;
    /** The first version of the mod in which bosses make an entrance ({@link Wire.Entrance}). */
    private static final String ENTRANCES_SINCE = "1.1.0";
    static final int PHASE_CHANGE_TICKS = 40;
    /** A charge line stops following its target this long before the attack: 0.4 s. */
    static final int AIM_LOCK = 8;
    /** One hit takes at most this share of max health. */
    static final double HIT_CAP = 0.1;
    /** 그로기: how much more damage each one needs than the one before ({@link BossZone#staggerShare} is the first). */
    static final double STAGGER_GROWTH = 1.25;
    /** How long a 그로기 lasts (4 seconds) and the factor on damage taken meanwhile. */
    static final int GROGGY_TICKS = 80;
    static final double GROGGY_TAKEN = 1.3;
    private static final int STAGGER_CELLS = 5;
    static final double KNOCKBACK_RESISTANCE = 0.7;
    /** Summons alive at once: this many, times the party factor, never above the hard cap. */
    static final int SUMMON_CAP = 6;
    static final int SUMMON_HARD_CAP = 10;
    /** Added to the hard cap for each member past the third: three already reach it. */
    static final int SUMMON_CAP_PER_EXTRA_MEMBER = 2;
    /** Enrage: attack and pattern waits. */
    static final double ENRAGE_ATTACK = 1.5;
    static final double ENRAGE_WAIT = 0.7;
    /** The awakened phase: pattern waits and size. */
    static final double AWAKENED_WAIT = 0.7;
    static final double AWAKENED_SCALE = 0.2;
    /** A boss that neither moved this far nor hurt anyone for this long is put next to a player. */
    static final int STUCK_TICKS = 160;
    static final double STUCK_DISTANCE = 0.5;
    /** Reward silver at depth 1 and the factors of the special forms. */
    static final double SILVER_BASE = 20;
    static final double SILVER_STRONG = 1.5;
    static final double SILVER_AWAKENED = 1.3;
    static final int SILVER_PILES = 6;
    /**
     * A slime or magma cube of the fight hurts the same player by touch at most once this often (1.5 s), like
     * the breath dungeon mobs take after a hit. Vanilla lets touch hit at every end of the player's immunity
     * (0.5 s), which punished melee fighters who must stand against the body.
     */
    static final int CONTACT_COOLDOWN = 30;
    /** A fan warning is drawn as strips this wide, about this far apart at its rim. */
    private static final float FAN_STRIP = 0.45f;
    private static final double FAN_STRIP_GAP = 1.1;
    /** How far from the floor a player still counts as standing in a line or a fan. */
    private static final double REACH_UP = 3;
    /** More than any player's max health: the kill heals to full whatever their healing factor is. */
    private static final double FULL_HEAL = 10000;
    /** Health of a summon when the mob module isn't there to say what an ordinary mob has. */
    private static final double SUMMON_HEALTH = 16;

    private static final NamespacedKey SWIFT_KEY = new NamespacedKey("mcutil", "boss_swift");
    private static final NamespacedKey AWAKENED_KEY = new NamespacedKey("mcutil", "boss_awakened");

    final BossModule module;
    final DungeonApi api;
    final DungeonRun run;
    final Room room;
    final BossType type;
    final boolean awakened;
    final boolean strong;
    final Random random;
    final World world;
    final Set<BossTrait> traits;

    double maxHealth;
    double health;
    double shield;
    private double baseAttack;
    /** Health fractions where the next phase begins; {@code phases} is one more than its length. */
    private final double[] bounds;
    final int phases;
    /** 1-based. */
    int phase = 1;
    /** The zone's telegraph time in ticks. */
    final int telegraph;
    private final BossBar.Color barColor;
    private final int enrageAt;
    boolean enraged;

    /** The main body. Extra bodies that share the health pool are added with {@link #adopt}. */
    Mob body;
    private final List<LivingEntity> bodies = new ArrayList<>();
    final List<LivingEntity> summons = new ArrayList<>();
    private final List<LivingEntity> escorts = new ArrayList<>();
    private final List<LivingEntity> fixtures = new ArrayList<>();
    private final Set<Entity> props = new HashSet<>();
    private final Set<Projectile> projectiles = new HashSet<>();
    private final Map<Block, TempBlock> tempBlocks = new HashMap<>();
    private final List<BossPattern> patterns = new ArrayList<>();
    private final List<Running> tickers = new ArrayList<>();
    private List<Player> fighters = List.of();
    private final Set<Player> viewers = new HashSet<>();
    /** Per cube of the fight, per player: the fight's {@link #age} of the last touch hit. */
    private final Map<UUID, Map<UUID, Integer>> touches = new HashMap<>();
    private BossBar bar;

    State state = State.INTRO;
    /** How long the boss stands there and cannot be hurt before the fight: as long as its entrance if somebody sees one. */
    private int introTicks = INTRO_TICKS;
    /** The side the party came in through; the boss faces it. */
    Dir toward = Dir.SOUTH;
    /** Where the boss stands during the intro. */
    private Location stage;
    /** Ticks since the fight began. */
    int age;
    /** How often {@link #tick} was called. */
    private int ticks;
    private int stateStart;
    private int stateEnd;
    private BossPattern current;
    private BossPattern previous;
    private int repeatsLeft;
    private int telegraphLength;
    private int nextPatternAt;
    private boolean chained;
    /** Ticks an idle boss waits between two patterns, before trait and enrage factors. */
    int patternGap = 40;
    /** The player the running pattern aims at. */
    @Nullable Player focus;
    /** A dash or leap in progress; there is only ever one. */
    private Ticker motion;
    private double stunTaken = 1;
    /** Damage piled up towards the next 그로기, and how much it takes (it grows after each one). */
    private double stagger;
    private double staggerNeed = -1;
    /** The boss is stunned by 그로기 (not by a wall it ran into). */
    private boolean groggy;
    /** The party size the health and attack are scaled to right now. */
    private int scaledParty;
    private int thornsAt;
    private int lastHurtSound;
    private Location anchor;
    private int anchorAge;
    private boolean finished;
    private boolean cleaned;
    /** Who struck the last blow. */
    @Nullable Player killer;

    /**
     * The body's vanilla AI stays off for the whole fight (a warden, whose own mind would dig it away): the
     * class moves it with {@link #walk} and attacks only through patterns.
     */
    boolean puppet;
    /** What the floor throws up where this boss's attacks land, and what its swings leave in the air. */
    Material debris = Material.COBBLED_DEEPSLATE;
    Material blade = Material.WHITE_STAINED_GLASS;
    /** A flyer may rise this many blocks above the floor; negative for no limit. */
    double heightLimit = -1;
    /** A flyer is pushed to the floor for {@code landFor} ticks out of every {@code landEvery}. */
    int landEvery;
    int landFor;

    private record TempBlock(BlockData original, int until) {
    }

    private static final class Running {
        final Ticker ticker;
        final int start;

        Running(Ticker ticker, int start) {
            this.ticker = ticker;
            this.start = start;
        }
    }

    BossFight(Spec spec) {
        this.module = spec.module();
        this.api = module.api;
        this.run = spec.run();
        this.room = spec.room();
        this.type = spec.type();
        this.awakened = spec.awakened();
        this.strong = spec.strong();
        this.random = api.random();
        this.world = room.origin.getWorld();

        int depth = Math.max(1, run.depth);
        Depth.Zone here = Depth.zone(depth);
        // A strong boss is measured against the next zone as if on its first floor; attack and telegraph stay here.
        Depth.Zone healthZone = strong ? here.deeper() : here;
        int healthFloor = strong ? 1 : Depth.floorInZone(depth);
        double own = type.health / BossZone.health(type.zone);
        this.maxHealth = BossZone.health(healthZone) * own * (strong ? BossZone.STRONG_HEALTH : 1)
                * Math.pow(BossZone.HEALTH_PER_FLOOR, healthFloor - 1)
                * BossZone.depthHealth(depth) * BossZone.runHealth(run.run) * BossZone.partyHealth(run.partySize);
        this.health = maxHealth;
        this.baseAttack = BossZone.attack(here) * type.attack / BossZone.attack(type.zone)
                * Math.pow(BossZone.ATTACK_PER_FLOOR, Depth.floorInZone(depth) - 1)
                * BossZone.runAttack(run.run) * BossZone.partyAttack(run.partySize);
        this.scaledParty = run.partySize;
        this.telegraph = BossZone.telegraph(here);
        this.barColor = BossZone.color(healthZone);
        this.enrageAt = BossZone.enrage(here);

        double[] home = BossZone.bounds(type.zone);
        if (awakened) {
            double[] more = new double[home.length + 1];
            System.arraycopy(home, 0, more, 0, home.length);
            more[home.length] = BossZone.AWAKENED_BOUND;
            home = more;
        }
        this.bounds = home;
        this.phases = home.length + 1;
        this.traits = type.drawn ? Set.of() : BossTrait.roll(random, run.run);
    }

    // ---- what a boss implements ---------------------------------------------------------

    /** Spawns the boss's mob at the location (use {@link #spawn}) and sets up its look and vanilla behaviour. */
    abstract Mob spawnBody(Location at);

    /** Registers the boss's attacks with {@link #pattern}. Called once, after the body exists. */
    abstract void patterns();

    /** A new phase has begun (2 and up); the boss is invulnerable and frozen for {@link #PHASE_CHANGE_TICKS}. */
    void onPhase(int phase) {
    }

    /** Every step while the boss is free to move (idle or recovering): chase, keep distance, retarget. */
    void onIdle() {
    }

    /** Every step of the whole fight after the intro, whatever the state. */
    void onStep() {
    }

    /** The pool lost {@code amount} to this player's hit (already capped, never across a phase boundary). */
    void onDamaged(Player attacker, double amount) {
    }

    /** A factor on a hit before the cap (a frontal shield, a weak spot). {@code hit} is the body that was hit. */
    double takenFactor(Player attacker, LivingEntity hit) {
        return 1;
    }

    /** One of this fight's projectiles ({@link #shoot}, {@link #shootFrom}) hit something. */
    void onProjectileHit(Projectile projectile, String kind, ProjectileHitEvent event) {
    }

    /**
     * A summon or a {@link #fixture} is about to take damage; {@code attacker} is the player behind it or
     * null. Cancel or change the event (for a fixture it is cancelled afterwards whatever happens here).
     */
    void onSummonDamaged(LivingEntity summon, @Nullable Player attacker, EntityDamageEvent event) {
    }

    /** A fighter swung a weapon at whatever is before them: for what {@link #damage} never hears of. */
    void onSwing(Player player) {
    }

    /**
     * Tells the player's mod more about the fight than its bar and its entrance, each time after those two were
     * looked at. {@code fresh} means that the mod has only just learned of the fight and knows nothing of it yet.
     */
    void tell(Player player, boolean fresh) {
    }

    /**
     * Whether the body stands where it is on purpose right now (a creaking held by a look): the rule that
     * moves a boss which has not stirred for a while then leaves it alone.
     */
    boolean holdsStill() {
        return false;
    }

    /** Whether the body turns players' projectiles away in vanilla (a breeze); the module then lands them itself. */
    boolean deflectsProjectiles() {
        return false;
    }

    /** The fight is over, whichever way; everything the base knows of is removed right after. */
    void onEnd() {
    }

    // ---- start --------------------------------------------------------------------------

    final void start(List<Player> players) {
        fighters = new ArrayList<>(players);
        stage = room.center();
        if (room.enteredBy != null) {
            toward = room.enteredBy;
        }
        stage.setDirection(new Vector(toward.dx, 0, toward.dz));
        if (players.stream().anyMatch(BossFight::seesEntrances)) {
            introTicks = (int) Math.round(type.entrance * 20);
        }
        body = spawnBody(stage.clone());
        adopt(body);
        bodies.forEach(mob -> mob.setCollidable(false));
        room.boss = body;
        patterns();
        freeze(true);
        anchor = body.getLocation();
        bar = BossBar.bossBar(barName(), 1f, barColor, BossBar.Overlay.PROGRESS);
        Component subtitle = Component.text(strong && awakened ? "강한 기운 · 각성한 보스" : strong ? "강한 기운이 느껴져요"
                : awakened ? "각성한 보스" : run.depth + "층 보스",
                strong ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.GRAY);
        Title title = Title.title(Component.text(type.name, NamedTextColor.RED), subtitle,
                Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(2000), Duration.ofMillis(500)));
        for (Player player : players) {
            // Those who see it come have its name on its bar and its own sounds.
            if (!seesEntrances(player)) {
                player.showTitle(title);
                player.playSound(body.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.5f, 1.2f);
            }
        }
        showBar();
    }

    static boolean seesEntrances(Player player) {
        return ModLink.has(player) && !ModLink.isOlder(player, ENTRANCES_SINCE);
    }

    /** How the boss comes in, for players with the mod; {@code age} seconds of it are over. */
    final Wire.Entrance entrance(boolean counted) {
        List<Integer> ids = new ArrayList<>(List.of(body.getEntityId()));
        for (LivingEntity mob : bodies) {
            if (mob != body) {
                ids.add(mob.getEntityId());
            }
        }
        return new Wire.Entrance(type.id, awakened, ids, counted ? age / 20.0 : 0, introTicks / 20.0, stage.getX(), stage.getY(), stage.getZ(),
                toward.dx, toward.dz, room.origin.getBlockX(), room.origin.getBlockY(), room.origin.getBlockZ(), Room.SIZE, Room.HEIGHT);
    }

    /**
     * Makes a mob a body of the boss: hits on it come out of the shared health pool and its own health never
     * changes. The main body is adopted by the base; a boss with a second body (a rider) adopts that itself.
     */
    final void adopt(LivingEntity mob) {
        // A factor given while the mob was spawned (vanillaDamage) stays.
        Double own = mob.getPersistentDataContainer().get(BossModule.DAMAGE, PersistentDataType.DOUBLE);
        tag(mob, "boss:" + type.id, own == null ? 1 : own);
        mob.getPersistentDataContainer().set(DungeonKeys.BOSS, PersistentDataType.BOOLEAN, true);
        mob.customName(Component.text(type.name, NamedTextColor.RED));
        mob.setCustomNameVisible(false);
        base(mob, Attribute.KNOCKBACK_RESISTANCE, traits.contains(BossTrait.TOUGH) ? 1 : KNOCKBACK_RESISTANCE);
        base(mob, Attribute.FOLLOW_RANGE, 48);
        if (traits.contains(BossTrait.SWIFT)) {
            modify(mob, Attribute.MOVEMENT_SPEED, SWIFT_KEY, BossTrait.SWIFT_SPEED);
        }
        bodies.add(mob);
        room.mobs.add(mob);
        api.track(room, mob);
        module.bodies.put(mob.getUniqueId(), this);
        module.owned.put(mob.getUniqueId(), this);
    }

    /** Spawns a mob for this fight without vanilla's random equipment, riders or baby forms. */
    final <T extends Mob> T spawn(Class<T> mobType, Location at, Consumer<T> setup) {
        return world.spawn(at, mobType, false, mob -> {
            mob.setPersistent(false);
            mob.setRemoveWhenFarAway(false);
            mob.setCanPickupItems(false);
            mob.getEquipment().clear();
            setup.accept(mob);
        });
    }

    /** The tags every mob of a fight carries; {@code damage} is the factor of {@link #attack()} its own hits deal. */
    private void tag(LivingEntity mob, String kind, double damage) {
        mob.getPersistentDataContainer().set(DungeonKeys.MOB, PersistentDataType.STRING, kind);
        mob.getPersistentDataContainer().set(DungeonKeys.RUN, PersistentDataType.INTEGER, run.id);
        mob.getPersistentDataContainer().set(BossModule.DAMAGE, PersistentDataType.DOUBLE, damage);
    }

    /** Whether a touch of the cube may hurt the player now; when it may, the cooldown starts. */
    final boolean touchReady(Entity cube, Player player) {
        Map<UUID, Integer> byPlayer = touches.computeIfAbsent(cube.getUniqueId(), id -> new HashMap<>());
        Integer last = byPlayer.get(player.getUniqueId());
        if (last != null && age - last < CONTACT_COOLDOWN) {
            return false;
        }
        byPlayer.put(player.getUniqueId(), age);
        return true;
    }

    /** Sets what the body's vanilla attacks (melee, its own arrows, contact) deal, as a factor of {@link #attack()}. */
    final void vanillaDamage(LivingEntity mob, double factor) {
        mob.getPersistentDataContainer().set(BossModule.DAMAGE, PersistentDataType.DOUBLE, factor);
    }

    static void base(LivingEntity mob, Attribute attribute, double value) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    /** Adds (or replaces) a "+fraction" modifier under the key. */
    static void modify(LivingEntity mob, Attribute attribute, NamespacedKey key, double fraction) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance != null) {
            instance.removeModifier(key);
            instance.addModifier(new AttributeModifier(key, fraction, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
    }

    /** Removes every vanilla goal: the boss then moves and attacks only as its class tells it. */
    static void stripGoals(Mob mob) {
        Bukkit.getMobGoals().removeAllGoals(mob);
    }

    final BossPattern pattern(String id, String name) {
        BossPattern pattern = new BossPattern(id, name);
        patterns.add(pattern);
        return pattern;
    }

    // ---- numbers ------------------------------------------------------------------------

    /** The boss's attack right now: zone base, floor, run, then 분노 and the enrage. Pattern damage is 0.5 to 2 times this. */
    final double attack() {
        double attack = baseAttack;
        if (traits.contains(BossTrait.FURY) && health < maxHealth * BossTrait.FURY_BELOW) {
            attack *= BossTrait.FURY_ATTACK;
        }
        return enraged ? attack * ENRAGE_ATTACK : attack;
    }

    /** The factor on pattern cooldowns and the wait between patterns. */
    private double waitFactor() {
        double factor = 1;
        if (traits.contains(BossTrait.SWIFT)) {
            factor *= BossTrait.SWIFT_WAIT;
        }
        if (enraged) {
            factor *= ENRAGE_WAIT;
        }
        if (awakened && lastPhase()) {
            factor *= AWAKENED_WAIT;
        }
        return factor;
    }

    final boolean lastPhase() {
        return phase >= phases;
    }

    /** The telegraph time of the pattern being announced (the zone's unless the pattern fixes its own). */
    final int telegraphLength() {
        return telegraphLength;
    }

    final boolean has(BossTrait trait) {
        return traits.contains(trait);
    }

    final int summonCap() {
        int hardCap = SUMMON_HARD_CAP + SUMMON_CAP_PER_EXTRA_MEMBER * Math.max(0, run.partySize - 3);
        return (int) Math.min(hardCap, Math.round(SUMMON_CAP * (1 + 0.5 * (run.partySize - 1))));
    }

    final int liveSummons() {
        summons.removeIf(summon -> !summon.isValid());
        return summons.size();
    }

    // ---- the room -----------------------------------------------------------------------

    /** Y of a foot standing on the room's floor. */
    final double floorY() {
        return room.origin.getY() + 1;
    }

    final Location center() {
        return room.center();
    }

    /** The same spot on the room's floor (no rotation). */
    final Location onFloor(Location at) {
        return new Location(world, at.getX(), floorY(), at.getZ());
    }

    /** Whether the spot is inside the walls, at least {@code margin} blocks away from them. */
    final boolean inside(Location at, double margin) {
        double x = at.getX() - room.origin.getX();
        double z = at.getZ() - room.origin.getZ();
        return x >= 1 + margin && x <= Room.SIZE - 1 - margin && z >= 1 + margin && z <= Room.SIZE - 1 - margin;
    }

    /** The spot moved inside the walls with the margin, on the floor. */
    final Location clamp(Location at, double margin) {
        double x = Math.clamp(at.getX(), room.origin.getX() + 1 + margin, room.origin.getX() + Room.SIZE - 1 - margin);
        double z = Math.clamp(at.getZ(), room.origin.getZ() + 1 + margin, room.origin.getZ() + Room.SIZE - 1 - margin);
        return new Location(world, x, floorY(), z);
    }

    /** A random spot on the floor, at least {@code margin} from the walls. */
    final Location randomSpot(double margin) {
        double span = Room.SIZE - 2 - margin * 2;
        return new Location(world, room.origin.getX() + 1 + margin + random.nextDouble() * span, floorY(),
                room.origin.getZ() + 1 + margin + random.nextDouble() * span);
    }

    /** A random floor spot at least {@code away} blocks from every fighter (the best of a few tries). */
    final Location spotAwayFromPlayers(double away, double margin) {
        Location best = randomSpot(margin);
        double bestGap = -1;
        for (int i = 0; i < 12; i++) {
            Location spot = randomSpot(margin);
            double gap = Double.MAX_VALUE;
            for (Player player : targets()) {
                gap = Math.min(gap, flatDistance(spot, player.getLocation()));
            }
            if (gap >= away && free(spot)) {
                return spot;
            }
            if (gap > bestGap && free(spot)) {
                best = spot;
                bestGap = gap;
            }
        }
        return best;
    }

    /** Whether a mob can stand at the floor spot (no block in the way). */
    final boolean free(Location at) {
        return at.getBlock().isPassable() && at.getBlock().getRelative(0, 1, 0).isPassable();
    }

    /** How far one can go from the spot along the horizontal direction before a wall or a block, up to {@code max}. */
    final double reach(Location from, Vector direction, double max) {
        Location probe = from.clone();
        for (double d = 0.5; d <= max; d += 0.5) {
            probe.set(from.getX() + direction.getX() * d, floorY() + 0.5, from.getZ() + direction.getZ() * d);
            if (!inside(probe, 0.3) || !probe.getBlock().isPassable()) {
                return d - 0.5;
            }
        }
        return max;
    }

    static double flatDistance(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** The horizontal unit vector from a to b, or a random one when they are on the same spot. */
    final Vector flatDirection(Location from, Location to) {
        Vector direction = new Vector(to.getX() - from.getX(), 0, to.getZ() - from.getZ());
        if (direction.lengthSquared() < 1.0e-4) {
            double angle = random.nextDouble() * Math.PI * 2;
            return new Vector(Math.cos(angle), 0, Math.sin(angle));
        }
        return direction.normalize();
    }

    /** The horizontal direction the body faces. */
    final Vector facing() {
        double yaw = Math.toRadians(body.getLocation().getYaw());
        return new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    static Vector rotate(Vector flat, double radians) {
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        return new Vector(flat.getX() * cos - flat.getZ() * sin, 0, flat.getX() * sin + flat.getZ() * cos);
    }

    // ---- the players --------------------------------------------------------------------

    /** The fighters who can be hit right now: online, on their feet, in this entry. */
    final List<Player> targets() {
        List<Player> targets = new ArrayList<>();
        for (Player player : fighters) {
            if (valid(player)) {
                targets.add(player);
            }
        }
        return targets;
    }

    final boolean valid(@Nullable Player player) {
        return player != null && player.isOnline() && !player.isDead() && player.getWorld() == world
                && api.run(player) == run && !api.isDown(player);
    }

    final @Nullable Player nearest(Location to) {
        Player nearest = null;
        double best = Double.MAX_VALUE;
        for (Player player : targets()) {
            double distance = player.getLocation().distanceSquared(to);
            if (distance < best) {
                best = distance;
                nearest = player;
            }
        }
        return nearest;
    }

    final @Nullable Player nearest() {
        return nearest(body.getLocation());
    }

    final @Nullable Player randomTarget() {
        List<Player> targets = targets();
        return targets.isEmpty() ? null : targets.get(random.nextInt(targets.size()));
    }

    /** Whether a fighter is within {@code distance} blocks of the body (horizontally). */
    final boolean near(double distance) {
        Player player = nearest();
        return player != null && flatDistance(player.getLocation(), body.getLocation()) <= distance;
    }

    /** Deals {@code factor} times {@link #attack()} to the player, with the boss as the attacker. */
    final void hurt(Player player, double factor) {
        if (valid(player) && state != State.DONE) {
            module.strike(player, attack() * factor, body);
        }
    }

    /**
     * Whether a wall or a pillar shields the player from an attack that comes from the floor spot: nothing
     * solid may lie between a point one block above the spot and the player's legs or head. Half behind
     * cover is not covered. A spot inside a block shields nobody.
     */
    final boolean covered(Location spot, Player player) {
        Location from = new Location(world, spot.getX(), spot.getY() + 1, spot.getZ());
        if (!from.getBlock().isPassable()) {
            return false;
        }
        Location feet = player.getLocation();
        return blocked(from, feet.clone().add(0, 0.4, 0)) && blocked(from, feet.clone().add(0, player.getEyeHeight(), 0));
    }

    private boolean blocked(Location from, Location to) {
        Vector path = to.toVector().subtract(from.toVector());
        double length = path.length();
        return length > 0.3
                && world.rayTraceBlocks(from, path.multiply(1 / length), length, FluidCollisionMode.NEVER, true) != null;
    }

    /** Hits every fighter within the radius of the floor spot (and not far above it), unless they are {@link #covered}. */
    final void blast(Location center, double radius, double factor, @Nullable Consumer<Player> onHit) {
        for (Player player : targets()) {
            Location at = player.getLocation();
            if (flatDistance(at, center) <= radius && Math.abs(at.getY() - center.getY()) < 3 && !covered(center, player)) {
                hurt(player, factor);
                if (onHit != null) {
                    onHit.accept(player);
                }
            }
        }
    }

    /** Deals {@code factor} times {@link #attack()} as damage that armour does not lessen (a sonic boom). */
    final void pierce(Player player, double factor) {
        if (valid(player) && state != State.DONE) {
            module.strike(player, attack() * factor, body, true);
        }
    }

    /**
     * The fighters standing within {@code halfWidth} of the floor segment that starts at the spot and runs
     * {@code length} blocks along the horizontal direction.
     */
    final List<Player> along(Location from, Vector direction, double length, double halfWidth) {
        Vector flat = direction.clone().setY(0).normalize();
        List<Player> found = new ArrayList<>();
        for (Player player : targets()) {
            Location at = player.getLocation();
            double dx = at.getX() - from.getX();
            double dz = at.getZ() - from.getZ();
            double forward = dx * flat.getX() + dz * flat.getZ();
            double side = Math.abs(dx * flat.getZ() - dz * flat.getX());
            if (forward >= -halfWidth && forward <= length + halfWidth && side <= halfWidth
                    && Math.abs(at.getY() - floorY()) < REACH_UP) {
                found.add(player);
            }
        }
        return found;
    }

    /** The fighters inside a fan: within the radius of the spot and within {@code halfAngle} radians of the direction, unless {@link #covered}. */
    final List<Player> inFan(Location from, Vector direction, double radius, double halfAngle) {
        Vector flat = direction.clone().setY(0).normalize();
        double cos = Math.cos(halfAngle);
        List<Player> found = new ArrayList<>();
        for (Player player : targets()) {
            Location at = player.getLocation();
            double distance = flatDistance(at, from);
            if (distance > radius || Math.abs(at.getY() - floorY()) >= REACH_UP || covered(from, player)) {
                continue;
            }
            // Someone standing on the spot itself is always inside.
            if (distance < 0.8 || flatDirection(from, at).dot(flat) >= cos) {
                found.add(player);
            }
        }
        return found;
    }

    /** Throws the player away from the spot. */
    final void knock(Player player, Location from, double strength, double up) {
        Vector push = flatDirection(from, player.getLocation()).multiply(strength).setY(up);
        player.setVelocity(push);
    }

    final void sound(Sound sound, float pitch) {
        world.playSound(body.getLocation(), sound, 1.6f, pitch);
    }

    final void actionBar(String text, NamedTextColor color) {
        Component line = Component.text(text, color);
        for (Player player : fighters) {
            if (player.isOnline() && api.run(player) == run) {
                player.sendActionBar(line);
            }
        }
    }

    /** The boss's outline colour by kind of attack ({@link BossPattern#MELEE} and so on), or null for none. */
    final void glow(@Nullable NamedTextColor color) {
        List<Player> online = api.players(run);
        for (LivingEntity mob : bodies) {
            if (mob.isValid()) {
                BossFx.glow(online, mob, color);
            }
        }
    }

    // ---- time ---------------------------------------------------------------------------

    /** Runs the ticker every step until it returns false or the fight ends. */
    final void every(Ticker ticker) {
        tickers.add(new Running(ticker, age));
    }

    /** Runs once after the delay, unless the fight has ended by then. */
    final void later(int ticks, Runnable action) {
        every(elapsed -> {
            if (elapsed < ticks) {
                return true;
            }
            action.run();
            return false;
        });
    }

    // ---- warnings -----------------------------------------------------------------------

    /** Registers a display or other prop so it goes with the fight. Returns it. */
    final <T extends Entity> T prop(T entity) {
        entity.setPersistent(false);
        props.add(entity);
        api.track(room, entity);
        return entity;
    }

    /** Removes a prop now. */
    final void discard(@Nullable Entity entity) {
        if (entity != null) {
            props.remove(entity);
            module.owned.remove(entity.getUniqueId());
            room.entities.remove(entity);
            entity.remove();
        }
    }

    /**
     * Registers an entity that only decorates an attack but would hurt on its own (evoker fangs): it goes
     * with the fight like a prop, and whatever it deals itself is cancelled, so the pattern alone decides
     * the damage.
     */
    final <T extends Entity> T harmless(T entity) {
        entity.getPersistentDataContainer().set(BossModule.DAMAGE, PersistentDataType.DOUBLE, 0.0);
        module.owned.put(entity.getUniqueId(), this);
        return prop(entity);
    }

    /** Evoker fangs snapping at the floor spot, for show; the pattern does the damage. */
    final void fangs(Location at) {
        harmless(world.spawn(onFloor(at), EvokerFangs.class, bite -> bite.setOwner(body)));
    }

    /**
     * A round warning on the floor: two glass plates forming an eight-pointed star inside the radius and a
     * dust ring on it. It grows over the time and flashes in the last {@link #AIM_LOCK} ticks when {@code flash}.
     */
    final void circle(Location center, double radius, int ticks, Material glass, Color color, boolean flash) {
        Location at = onFloor(center).add(0, 0.02, 0);
        float side = (float) (radius * Math.sqrt(2));
        BlockDisplay first = prop(BossFx.plate(at, glass, BossFx.flat(0.3f, 0.3f, 0), color));
        BlockDisplay second = prop(BossFx.plate(at.clone().add(0, 0.01, 0), glass, BossFx.flat(0.3f, 0.3f, (float) (Math.PI / 4)), color));
        int grow = Math.max(1, ticks - AIM_LOCK - STEP);
        every(elapsed -> {
            if (elapsed >= ticks || !first.isValid()) {
                discard(first);
                discard(second);
                return false;
            }
            if (elapsed == STEP) {
                BossFx.morph(first, BossFx.flat(side, side, 0), grow);
                BossFx.morph(second, BossFx.flat(side, side, (float) (Math.PI / 4)), grow);
            }
            if (elapsed % 4 == 0) {
                BossFx.ring(at, radius, color);
            }
            if (flash && elapsed >= ticks - AIM_LOCK) {
                Material now = (elapsed / STEP) % 2 == 0 ? BossFx.FLASH : glass;
                first.setBlock(now.createBlockData());
                second.setBlock(now.createBlockData());
            }
            return true;
        });
    }

    /** A rectangular warning on the floor, {@code halfX} by {@code halfZ} around the centre. */
    final void rect(Location center, double halfX, double halfZ, int ticks, Material glass, Color color, boolean flash) {
        Location at = onFloor(center).add(0, 0.02, 0);
        BlockDisplay plate = prop(BossFx.plate(at, glass, BossFx.flat(0.3f, 0.3f, 0), color));
        int grow = Math.max(1, Math.min(10, ticks - AIM_LOCK - STEP));
        every(elapsed -> {
            if (elapsed >= ticks || !plate.isValid()) {
                discard(plate);
                return false;
            }
            if (elapsed == STEP) {
                BossFx.morph(plate, BossFx.flat((float) (halfX * 2), (float) (halfZ * 2), 0), grow);
            }
            if (flash && elapsed >= ticks - AIM_LOCK) {
                plate.setBlock(((elapsed / STEP) % 2 == 0 ? BossFx.FLASH : glass).createBlockData());
            }
            return true;
        });
    }

    /** A green safe zone; only for attacks that hit the whole room. */
    final void safeZone(Location center, double halfX, double halfZ, int ticks) {
        rect(center, halfX, halfZ, ticks, BossFx.SAFE, BossFx.GREEN, false);
    }

    /**
     * A fan-shaped warning on the floor: strips from the spot spread {@code halfAngle} radians to each side
     * of the direction, growing to the radius and flashing in the last {@link #AIM_LOCK} ticks.
     */
    final void fan(Location from, Vector direction, double radius, double halfAngle, int ticks, Material glass, Color color) {
        Location at = onFloor(from).add(0, 0.03, 0);
        Vector flat = direction.clone().setY(0).normalize();
        int strips = Math.max(3, (int) Math.ceil(halfAngle * 2 * radius / FAN_STRIP_GAP) + 1);
        List<BlockDisplay> plates = new ArrayList<>();
        float[] yaws = new float[strips];
        for (int i = 0; i < strips; i++) {
            yaws[i] = BossFx.yaw(rotate(flat, -halfAngle + halfAngle * 2 * i / (strips - 1)));
            plates.add(prop(BossFx.plate(at, glass, BossFx.strip(FAN_STRIP, 0.2f, yaws[i]), color)));
        }
        int grow = Math.max(1, Math.min(8, ticks - AIM_LOCK - STEP));
        every(elapsed -> {
            if (elapsed >= ticks) {
                plates.forEach(this::discard);
                return false;
            }
            for (int i = 0; i < strips; i++) {
                BlockDisplay plate = plates.get(i);
                if (!plate.isValid()) {
                    continue;
                }
                if (elapsed == STEP) {
                    BossFx.morph(plate, BossFx.strip(FAN_STRIP, (float) radius, yaws[i]), grow);
                }
                if (elapsed >= ticks - AIM_LOCK) {
                    plate.setBlock(((elapsed / STEP) % 2 == 0 ? BossFx.FLASH : glass).createBlockData());
                }
            }
            return true;
        });
    }

    /**
     * The path of a charge or a straight shot: a strip on the floor that follows its target with
     * {@link #aim} and is locked {@link #AIM_LOCK} ticks before the attack.
     */
    final class Line {
        private final BlockDisplay display;
        private final float width;
        /** Where the line points, as of the last {@link #aim}. */
        Vector direction = new Vector(0, 0, 1);
        Location from;
        double length;
        boolean locked;

        Line(Location from, Material glass, Color color, double width) {
            this.width = (float) width;
            this.from = onFloor(from).add(0, 0.03, 0);
            this.display = prop(BossFx.plate(this.from, glass, BossFx.strip(this.width, 0.1f, 0), color));
            display.setTeleportDuration(STEP);
        }

        /** Points the line from the spot along the horizontal direction, up to the wall or {@code max}. */
        void aim(Location start, Vector toward, double max) {
            if (locked || !display.isValid()) {
                return;
            }
            from = onFloor(start).add(0, 0.03, 0);
            direction = toward.clone().setY(0).normalize();
            length = Math.max(1, reach(from, direction, max));
            display.teleport(from);
            BossFx.morph(display, BossFx.strip(width, (float) length, BossFx.yaw(direction)), STEP);
        }

        /** Fixes the line: it turns white and no longer follows. */
        void lock() {
            if (!locked && display.isValid()) {
                locked = true;
                display.setBlock(BossFx.FLASH.createBlockData());
            }
        }

        void remove() {
            discard(display);
        }
    }

    // ---- damage helpers -----------------------------------------------------------------

    /**
     * The standard floor attack: a red circle for {@code ticks}, then {@code factor} damage to everyone in
     * it. Under the 메아리 trait the same spot is warned and hit again a second later.
     *
     * @param onHit  extra effect on each player hit, or null
     * @param onFire runs once when the circle fires (particles, a zone left behind), or null
     */
    final void strike(Location center, double radius, int ticks, double factor, @Nullable Consumer<Player> onHit,
                      @Nullable Runnable onFire) {
        strike(center, radius, ticks, factor, BossFx.DANGER, BossFx.RED, onHit, onFire);
    }

    final void strike(Location center, double radius, int ticks, double factor, Material glass, Color color,
                      @Nullable Consumer<Player> onHit, @Nullable Runnable onFire) {
        Location at = onFloor(center);
        circle(at, radius, ticks, glass, color, true);
        later(ticks, () -> {
            blast(at, radius, factor, onHit);
            impact(at, radius, glass, color);
            if (onFire != null) {
                onFire.run();
            }
        });
        if (has(BossTrait.ECHO)) {
            later(ticks + STEP, () -> circle(at, radius, BossTrait.ECHO_DELAY - STEP, glass, color, true));
            later(ticks + BossTrait.ECHO_DELAY, () -> {
                blast(at, radius, factor, onHit);
                impact(at, radius, glass, color);
            });
        }
    }

    /**
     * The standard swing: a red fan in front of the spot for {@code ticks}, then {@code factor} damage to
     * everyone in it. Under the 메아리 trait the same fan is warned and hit again a second later.
     *
     * @param onHit  extra effect on each player hit, or null
     * @param onFire runs once when the swing lands, or null
     */
    final void slash(Location from, Vector direction, double radius, double halfAngle, int ticks, double factor,
                     @Nullable Consumer<Player> onHit, @Nullable Runnable onFire) {
        Location at = onFloor(from);
        Vector flat = direction.clone().setY(0).normalize();
        Runnable land = () -> {
            for (Player player : inFan(at, flat, radius, halfAngle)) {
                hurt(player, factor);
                if (onHit != null) {
                    onHit.accept(player);
                }
            }
            DisplayFx.sweep(at, flat, radius, halfAngle, blade, BossFx.WHITE);
        };
        fan(at, flat, radius, halfAngle, ticks, BossFx.DANGER, BossFx.RED);
        later(ticks, () -> {
            land.run();
            if (onFire != null) {
                onFire.run();
            }
        });
        if (has(BossTrait.ECHO)) {
            later(ticks + STEP, () -> fan(at, flat, radius, halfAngle, BossTrait.ECHO_DELAY - STEP, BossFx.DANGER, BossFx.RED));
            later(ticks + BossTrait.ECHO_DELAY, land);
        }
    }

    /**
     * A chain of {@link #slash}es in front of the body, for a pattern whose telegraph is {@code first} ticks
     * and which stays active for {@link #comboTicks} after it: the first swing lands after {@code first}, the
     * next ones {@code gap} apart, and the last one {@code pause} ticks later still. Before each swing the
     * body turns to the nearest player, and from the second swing on steps {@code lunge} toward them. The
     * chain stops when the pattern is cut short. Call it from the pattern's {@code onStart}.
     */
    final void combo(int swings, int first, int gap, int pause, double radius, double halfAngle, double factor,
                     double lunge, @Nullable Consumer<Player> onHit, @Nullable Runnable onSwing) {
        int at = 0;
        int warn = first;
        for (int i = 0; i < swings; i++) {
            int length = warn;
            boolean opening = i == 0;
            Runnable swing = () -> {
                if (state != State.TELEGRAPH && state != State.ACTIVE) {
                    return;
                }
                Player target = nearest();
                Vector direction = target == null ? facing() : flatDirection(body.getLocation(), target.getLocation());
                face(direction);
                if (!opening && lunge > 0) {
                    body.setVelocity(direction.clone().multiply(lunge).setY(body.getVelocity().getY()));
                }
                slash(body.getLocation(), direction, radius, halfAngle, length, factor, onHit, onSwing);
            };
            if (opening) {
                swing.run();
            } else {
                later(at, swing);
            }
            at += warn;
            warn = i == swings - 2 ? gap + pause : gap;
        }
    }

    /** Ticks from the first swing of a {@link #combo} landing to its last. */
    static int comboTicks(int swings, int gap, int pause) {
        return swings <= 1 ? 0 : (swings - 1) * gap + pause;
    }

    /** What every floor attack shows as it lands: a ring racing out to its edge and the floor breaking up. */
    final void impact(Location at, double radius, Material glass, Color color) {
        DisplayFx.shockwave(at, radius, glass, color);
        DisplayFx.debris(at, radius, debris, (int) Math.clamp(radius * 3, 5, 12));
    }

    /** A patch of the block lying on the floor for the ticks: what a {@link #hazard} looks like from above. */
    final void puddle(Location center, double radius, int ticks, Material block) {
        List<BlockDisplay> plates = DisplayFx.patch(onFloor(center), radius, block, null);
        plates.forEach(this::prop);
        later(ticks, () -> plates.forEach(this::discard));
    }

    /**
     * A zone that stays on the floor: every {@code period} ticks {@code each} runs for the fighters inside,
     * and {@code visual} draws it every 4 ticks.
     */
    final void hazard(Location center, double radius, int ticks, int period, Consumer<Player> each, Consumer<Location> visual) {
        Location at = onFloor(center);
        every(elapsed -> {
            if (elapsed >= ticks) {
                return false;
            }
            if (elapsed % 4 == 0) {
                visual.accept(at);
            }
            if (elapsed % period == 0) {
                for (Player player : targets()) {
                    Location feet = player.getLocation();
                    if (flatDistance(feet, at) <= radius && Math.abs(feet.getY() - at.getY()) < 2.5) {
                        each.accept(player);
                    }
                }
            }
            return true;
        });
    }

    // ---- movement -----------------------------------------------------------------------

    /** Stops (or frees) the body's AI. A frozen body still falls and can be thrown with a velocity. */
    final void freeze(boolean frozen) {
        if (body == null || !body.isValid()) {
            return;
        }
        body.setAware(!frozen && !puppet);
        if (frozen) {
            body.getPathfinder().stopPathfinding();
        }
    }

    final void face(Vector direction) {
        Location look = body.getLocation().setDirection(direction);
        body.setRotation(look.getYaw(), 0);
    }

    /**
     * Moves a body whose AI is off one step toward the spot along the floor and turns it that way; call it
     * every step while the body should walk.
     */
    final void walk(Location to, double speed) {
        Location at = body.getLocation();
        if (motion != null || flatDistance(at, to) < 0.3) {
            return;
        }
        Vector direction = flatDirection(at, to);
        face(direction);
        body.setVelocity(new Vector(direction.getX() * speed, body.getVelocity().getY(), direction.getZ() * speed));
    }

    /** For a boss without goals: walk toward the player when too far, back off when too close, and look at them. */
    final void keepRange(Player target, double min, double max) {
        Location me = body.getLocation();
        Location them = target.getLocation();
        double distance = flatDistance(me, them);
        if (distance > max) {
            body.getPathfinder().moveTo(them, 1.0);
        } else if (distance < min) {
            Vector away = flatDirection(them, me).multiply(4);
            body.getPathfinder().moveTo(clamp(me.clone().add(away), 1.5), 1.2);
        } else {
            body.getPathfinder().stopPathfinding();
        }
        body.lookAt(target);
    }

    /**
     * Throws the body along the floor until it meets a wall or {@code maxTicks} pass. Fighters it passes
     * within {@code hitRadius} take {@code factor} damage once.
     *
     * @param onWall runs when a wall or block stopped it, or null
     * @param onDone runs when it ended without a wall, or null
     */
    final void dash(Vector direction, double speed, int maxTicks, double hitRadius, double factor,
                    @Nullable Consumer<Player> onHit, @Nullable Runnable onWall, @Nullable Runnable onDone) {
        Vector flat = direction.clone().setY(0).normalize();
        Set<Player> hit = new HashSet<>();
        double halfWidth = body.getBoundingBox().getWidthX() / 2;
        face(flat);
        Ticker dash = new Ticker() {
            @Override
            public boolean tick(int elapsed) {
                if (motion != this) {
                    return false;
                }
                Location at = body.getLocation();
                if (reach(at, flat, 3) < halfWidth + 0.8) {
                    motion = null;
                    body.setVelocity(new Vector());
                    if (onWall != null) {
                        onWall.run();
                    }
                    return false;
                }
                if (elapsed >= maxTicks) {
                    motion = null;
                    body.setVelocity(new Vector());
                    if (onDone != null) {
                        onDone.run();
                    }
                    return false;
                }
                body.setVelocity(flat.clone().multiply(speed).setY(-0.1));
                for (Player player : targets()) {
                    if (!hit.contains(player) && flatDistance(player.getLocation(), at) <= hitRadius + halfWidth
                            && Math.abs(player.getLocation().getY() - at.getY()) < 2.5) {
                        hit.add(player);
                        hurt(player, factor);
                        if (onHit != null) {
                            onHit.accept(player);
                        }
                    }
                }
                return true;
            }
        };
        motion = dash;
        every(dash);
    }

    /** Throws the body in an arc that lands on the floor spot after {@code ticks}; {@code onLand} runs there. */
    final void leap(Location to, int ticks, @Nullable Runnable onLand) {
        Location target = clamp(to, 0.8);
        Ticker leap = new Ticker() {
            @Override
            public boolean tick(int elapsed) {
                if (motion != this) {
                    return false;
                }
                int left = ticks - elapsed;
                Location at = body.getLocation();
                if (left <= 0) {
                    motion = null;
                    body.setVelocity(new Vector(0, -0.3, 0));
                    if (flatDistance(at, target) > 1.5) {
                        Location snap = target.clone();
                        snap.setYaw(at.getYaw());
                        body.teleport(snap);
                    }
                    if (onLand != null) {
                        onLand.run();
                    }
                    return false;
                }
                // Air drag takes 9% of the horizontal speed a tick, so the push is renewed every step.
                Vector velocity = body.getVelocity();
                double push = STEP / (left * 1.91);
                velocity.setX((target.getX() - at.getX()) * push);
                velocity.setZ((target.getZ() - at.getZ()) * push);
                if (elapsed <= STEP) {
                    velocity.setY(0.04 * ticks + 0.1);
                }
                body.setVelocity(velocity);
                return true;
            }
        };
        motion = leap;
        every(leap);
    }

    /** Whether a {@link #dash} or {@link #leap} is still going. */
    final boolean moving() {
        return motion != null;
    }

    /** Moves the body to the floor spot at once. */
    final void teleportBody(Location to) {
        Location spot = clamp(to, 0.8);
        spot.setYaw(body.getLocation().getYaw());
        body.teleport(spot);
        anchor = spot;
        anchorAge = age;
    }

    /**
     * Stuns the boss: the running pattern is dropped, it stands still and glows yellow, and hits on it are
     * multiplied by {@code taken} meanwhile (1.5 for a charge that met a wall).
     */
    final void stun(int ticks, double taken) {
        if (state == State.DYING || state == State.DONE || state == State.PHASE_CHANGE || state == State.INTRO) {
            return;
        }
        cancelPattern();
        state = State.STUNNED;
        stateEnd = age + ticks;
        stunTaken = taken;
        freeze(true);
        glow(BossPattern.MELEE);
        world.spawnParticle(Particle.CRIT, body.getLocation().add(0, body.getHeight() + 0.3, 0), 20, 0.4, 0.2, 0.4, 0.1);
    }

    // ---- summons, projectiles, blocks ---------------------------------------------------

    /**
     * Spawns a helper of the boss: no silver, no drops, counted against the summon cap. Its health is that
     * of an ordinary mob of the depth times {@code healthFactor}; its hits deal {@code damage} times
     * {@link #attack()}. Returns null when the cap is reached.
     */
    final <T extends Mob> @Nullable T summon(Class<T> mobType, Location at, String name, double healthFactor, double damage,
                                             Consumer<T> setup) {
        if (state == State.DONE || liveSummons() >= summonCap()) {
            return null;
        }
        double health = (Services.mobs != null ? Services.mobs.referenceHealth(run)
                : SUMMON_HEALTH * Math.pow(1.12, run.depth - 1) * BossZone.runHealth(run.run)) * healthFactor;
        T mob = spawn(mobType, clamp(at, 0.8), summon -> {
            setup.accept(summon);
            tag(summon, "boss_summon:" + type.id, damage);
            summon.getPersistentDataContainer().set(DungeonKeys.NO_REWARD, PersistentDataType.BOOLEAN, true);
            summon.customName(Component.text(name, NamedTextColor.RED));
            summon.setCustomNameVisible(false);
            base(summon, Attribute.MAX_HEALTH, health);
            summon.setHealth(Math.min(health, api.maxHealth(summon)));
            base(summon, Attribute.FOLLOW_RANGE, 48);
        });
        summons.add(mob);
        module.owned.put(mob.getUniqueId(), this);
        api.track(room, mob);
        Player target = nearest(mob.getLocation());
        if (target != null) {
            mob.setTarget(target);
        }
        return mob;
    }

    /**
     * Something of the fight that players break (a heart on a pillar, a ward): an unseen mob that never
     * moves, about {@code size / 2} blocks wide, standing in for whatever display the class puts there. It
     * can't be hurt; every hit on it comes to {@link #onSummonDamaged}, where the class counts them. It is
     * no summon (no cap), and goes with {@link #dismiss} or with the fight.
     */
    final LivingEntity fixture(Location at, int size, String name) {
        return fixture(at, size, slime -> {
            tag(slime, "boss_fixture:" + type.id, 0);
            slime.getPersistentDataContainer().set(DungeonKeys.NO_REWARD, PersistentDataType.BOOLEAN, true);
            slime.customName(Component.text(name, NamedTextColor.RED));
            slime.setCustomNameVisible(false);
        });
    }

    /**
     * A {@link #fixture} no client is ever told of ({@link BossModule#onTrack}), for something that only the mod draws.
     * Arrows, tridents and the cannon find it, because the server flies them. A swing does not and has to be looked at in
     * {@link #onSwing}, and to relics, power-ups and allies it is not there at all.
     */
    final LivingEntity ghost(Location at, int size) {
        return fixture(at, size, slime -> {
            slime.getPersistentDataContainer().set(DungeonKeys.GHOST, PersistentDataType.BOOLEAN, true);
            slime.getPersistentDataContainer().set(BossModule.DAMAGE, PersistentDataType.DOUBLE, 0.0);
        });
    }

    private LivingEntity fixture(Location at, int size, Consumer<Slime> setup) {
        Slime box = spawn(Slime.class, at, slime -> {
            shapeless(slime, size);
            setup.accept(slime);
        });
        fixtures.add(box);
        module.owned.put(box.getUniqueId(), this);
        api.track(room, box);
        return box;
    }

    /**
     * Makes the slime something that is only there to be hit: unseen, unheard, and it never moves by itself. It stays
     * collidable, because arrows and tridents fly through whatever is not.
     */
    static void shapeless(Slime slime, int size) {
        slime.setSize(size);
        slime.setAI(false);
        slime.setGravity(false);
        slime.setSilent(true);
        slime.setInvisible(true);
    }

    final boolean isFixture(LivingEntity mob) {
        return fixtures.contains(mob);
    }

    /** Removes a summon or a fixture with a puff. */
    final void dismiss(LivingEntity summon) {
        if (summon.isValid()) {
            world.spawnParticle(Particle.POOF, summon.getLocation().add(0, 0.6, 0), 12, 0.3, 0.4, 0.3, 0.02);
        }
        withdraw(summon);
    }

    /** Removes a summon or a fixture as if it had never been there. */
    final void withdraw(LivingEntity summon) {
        if (summon.isGlowing()) {
            BossFx.glow(api.players(run), summon, null);
        }
        summons.remove(summon);
        fixtures.remove(summon);
        module.owned.remove(summon.getUniqueId());
        room.entities.remove(summon);
        summon.remove();
    }

    /**
     * Shoots a projectile from the eyes of the shooter (the body or a summon), tagged for this fight:
     * {@link #onProjectileHit} gets it with its {@code kind}, and a direct hit deals {@code damage} times
     * {@link #attack()} (0 for one that only carries an effect).
     */
    final <T extends Projectile> T shoot(LivingEntity shooter, Class<T> projectileType, Vector velocity, String kind,
                                         double damage, @Nullable Consumer<T> setup) {
        return launch(shooter, shooter.getEyeLocation(), projectileType, velocity, kind, damage, setup);
    }

    /** Shoots a projectile of the body from a spot of its own (an arrow flying along a floor line). */
    final <T extends Projectile> T shootFrom(Location from, Class<T> projectileType, Vector velocity, String kind,
                                             double damage, @Nullable Consumer<T> setup) {
        return launch(body, from, projectileType, velocity, kind, damage, setup);
    }

    private <T extends Projectile> T launch(LivingEntity shooter, Location from, Class<T> projectileType, Vector velocity,
                                            String kind, double damage, @Nullable Consumer<T> setup) {
        Location at = new Location(world, from.getX(), from.getY(), from.getZ());
        T projectile = world.spawn(at, projectileType, shot -> {
            shot.setShooter(shooter);
            shot.setVelocity(velocity);
            if (setup != null) {
                setup.accept(shot);
            }
        });
        projectile.setPersistent(false);
        projectile.getPersistentDataContainer().set(BossModule.PROJECTILE, PersistentDataType.STRING, kind);
        projectile.getPersistentDataContainer().set(BossModule.DAMAGE, PersistentDataType.DOUBLE, damage);
        if (projectile instanceof AbstractArrow arrow) {
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
        projectiles.add(projectile);
        module.owned.put(projectile.getUniqueId(), this);
        api.track(room, projectile);
        return projectile;
    }

    /** Removes one of the fight's projectiles now. */
    final void discard(Projectile projectile) {
        projectiles.remove(projectile);
        module.owned.remove(projectile.getUniqueId());
        room.entities.remove(projectile);
        projectile.remove();
    }

    /** Changes a block for a while; it is put back after the ticks or when the fight ends, whichever is first. */
    final void tempBlock(Block block, Material material, int ticks) {
        TempBlock known = tempBlocks.get(block);
        if (known != null) {
            tempBlocks.put(block, new TempBlock(known.original, age + ticks));
            return;
        }
        tempBlocks.put(block, new TempBlock(block.getBlockData(), age + ticks));
        block.setType(material, false);
    }

    /** Puts a block of {@link #tempBlock} back before its time. */
    final void restore(Block block) {
        TempBlock changed = tempBlocks.remove(block);
        if (changed != null) {
            block.setBlockData(changed.original, false);
        }
    }

    /** Heals the pool, never above max health. */
    final void heal(double amount) {
        if (state != State.DYING && state != State.DONE) {
            health = Math.min(maxHealth, health + amount);
            updateBar();
        }
    }

    // ---- taking damage ------------------------------------------------------------------

    boolean invulnerable() {
        return state == State.INTRO || state == State.PHASE_CHANGE;
    }

    /**
     * A player's hit on a body, already computed by the core. Takes it out of the pool: trait and stun
     * factors, the per-hit cap, the shield, then never past the current phase's boundary.
     *
     * @return true when this hit kills the boss (the caller lets the event through so the body dies of it)
     */
    boolean damage(Player attacker, LivingEntity hit, double amount, boolean melee) {
        if (state == State.DYING || state == State.DONE) {
            return false;
        }
        if (invulnerable() || amount <= 0) {
            return false;
        }
        amount *= takenFactor(attacker, hit);
        if (has(BossTrait.TOUGH)) {
            amount *= BossTrait.TOUGH_TAKEN;
        }
        if (state == State.STUNNED) {
            amount *= stunTaken;
        }
        amount = Math.min(amount, maxHealth * HIT_CAP);
        double dealt = amount;
        if (melee && has(BossTrait.THORNS) && age >= thornsAt) {
            thornsAt = age + BossTrait.THORNS_COOLDOWN;
            later(STEP, () -> {
                if (valid(attacker)) {
                    module.strike(attacker, BossTrait.THORNS_DAMAGE, body);
                }
            });
        }
        if (shield > 0) {
            double absorbed = Math.min(shield, amount);
            shield -= absorbed;
            amount -= absorbed;
            if (shield <= 0) {
                world.playSound(hit.getLocation(), Sound.ITEM_SHIELD_BREAK, 1f, 1f);
            }
        }
        if (amount > 0) {
            double floor = lastPhase() ? 0 : maxHealth * bounds[phase - 1];
            double before = health;
            health = Math.max(floor, health - amount);
            onDamaged(attacker, before - health);
            if (health <= 0) {
                cancelPattern();
                state = State.DYING;
                stateEnd = age + 6;
                killer = attacker;
                updateBar();
                return true;
            }
            if (!lastPhase() && health <= floor) {
                beginPhase(phase + 1);
            }
        }
        // What the shield took counts towards 그로기 too.
        addStagger(dealt);
        updateBar();
        return false;
    }

    /**
     * 그로기: damage piles up, and once {@link BossZone#staggerShare} of the boss's health (more after each one)
     * has been dealt, the boss reels: the running pattern is dropped, it stands dazed for {@link #GROGGY_TICKS}
     * and takes {@link #GROGGY_TAKEN} times the damage meanwhile. Nothing piles up while it is stunned,
     * changing phase, not yet fighting, or in the awakened phase (which has no 그로기 at all).
     */
    private void addStagger(double amount) {
        if (amount <= 0 || state == State.STUNNED || state == State.PHASE_CHANGE || state == State.INTRO
                || state == State.DYING || state == State.DONE || (awakened && lastPhase())) {
            return;
        }
        if (staggerNeed < 0) {
            staggerNeed = maxHealth * BossZone.staggerShare(run.depth);
        }
        stagger += amount;
        if (stagger < staggerNeed) {
            return;
        }
        stagger = 0;
        staggerNeed *= STAGGER_GROWTH;
        stun(GROGGY_TICKS, GROGGY_TAKEN);
        groggy = true;
        Location at = body.getLocation();
        Location head = at.clone().add(0, body.getHeight() + 0.4, 0);
        world.playSound(at, Sound.BLOCK_ANVIL_LAND, 1f, 0.6f);
        world.playSound(at, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.8f);
        DisplayFx.shockwave(onFloor(at), 3.5, Material.YELLOW_STAINED_GLASS, Color.YELLOW);
        DisplayFx.burst(head, Material.NETHER_STAR, 6, 1.0, 0.35f);
        Title title = Title.title(Component.empty(), Component.text("그로기! 지금이 기회예요", NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1200), Duration.ofMillis(300)));
        for (Player player : targets()) {
            player.showTitle(title);
        }
    }

    /**
     * A weak point of the boss broke: whatever health the current phase had left is gone at once and the
     * next phase begins, past the per-hit cap and any damage reduction.
     *
     * @return false when there is no next phase or the boss can't be hurt right now; nothing happens then
     */
    final boolean breakPhase() {
        if (state == State.DYING || state == State.DONE || invulnerable() || lastPhase()) {
            return false;
        }
        health = Math.min(health, maxHealth * bounds[phase - 1]);
        beginPhase(phase + 1);
        return true;
    }

    /** The feel of a hit that was taken out of the event: the hurt flash and the mob's own hurt sound. */
    void hurtFeedback(LivingEntity hit) {
        hit.playHurtAnimation(0);
        if (age - lastHurtSound >= 4) {
            lastHurtSound = age;
            Sound hurt = hit.getHurtSound();
            if (hurt != null) {
                world.playSound(hit.getLocation(), hurt, 1f, 1f);
            }
        }
    }

    /** One of this fight's mobs or projectiles has just damaged a player. */
    final void dealt(Player victim) {
        anchorAge = age;
        if (has(BossTrait.VAMPIRIC)) {
            heal(maxHealth * BossTrait.VAMPIRIC_HEAL);
        }
    }

    private void beginPhase(int next) {
        cancelPattern();
        phase = next;
        state = State.PHASE_CHANGE;
        stateEnd = age + PHASE_CHANGE_TICKS;
        // A phase change cuts a running 그로기 short (its damage bonus only applies while stunned), so drop the label too.
        groggy = false;
        freeze(true);
        Location at = body.getLocation();
        boolean awakenedPhase = awakened && lastPhase();
        Title title = Title.title(Component.empty(),
                Component.text(awakenedPhase ? "각성 페이즈" : phase + " 페이즈", awakenedPhase ? NamedTextColor.DARK_RED : NamedTextColor.GOLD),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1400), Duration.ofMillis(400)));
        for (Player player : targets()) {
            player.showTitle(title);
            if (flatDistance(player.getLocation(), at) <= 7) {
                knock(player, at, 0.7, 0.3);
            }
        }
        world.playSound(at, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.8f, 1.3f);
        world.spawnParticle(Particle.EXPLOSION, at.clone().add(0, 1, 0), 3, 0.5, 0.5, 0.5, 0);
        DisplayFx.shockwave(onFloor(at), 4, Material.WHITE_STAINED_GLASS, BossFx.WHITE);
        if (awakenedPhase) {
            // Awakening restores a good part of the pool: the fight is far from over.
            health = Math.min(maxHealth, health + maxHealth
                    * (BossZone.AWAKENED_HEAL_MIN + random.nextDouble() * (BossZone.AWAKENED_HEAL_MAX - BossZone.AWAKENED_HEAL_MIN)));
            // No 그로기 in the awakened phase: drop the gauge so the bar stops showing it.
            stagger = 0;
            world.playSound(at, Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.4f);
            world.spawnParticle(Particle.HEART, at.clone().add(0, body.getHeight(), 0), 8, 0.8, 0.4, 0.8, 0);
            for (LivingEntity mob : bodies) {
                modify(mob, Attribute.SCALE, AWAKENED_KEY, AWAKENED_SCALE);
            }
            bar.addFlag(BossBar.Flag.DARKEN_SCREEN);
        } else if (lastPhase() && type.zone == Depth.Zone.ABYSS) {
            bar.addFlag(BossBar.Flag.DARKEN_SCREEN);
        }
        startPhaseTraits();
        onPhase(phase);
        updateBar();
    }

    /**
     * The party got smaller mid-fight ({@link DungeonRun#partySize} went down): health, the shield, the
     * 그로기 gauge and the attack are scaled down to the new size, keeping the share of health already taken.
     */
    final void rescaleParty() {
        int now = run.partySize;
        if (now >= scaledParty || state == State.DYING || state == State.DONE) {
            return;
        }
        double health = BossZone.partyHealth(now) / BossZone.partyHealth(scaledParty);
        double attack = BossZone.partyAttack(now) / BossZone.partyAttack(scaledParty);
        scaledParty = now;
        maxHealth *= health;
        this.health *= health;
        shield *= health;
        if (staggerNeed > 0) {
            staggerNeed *= health;
            stagger *= health;
        }
        baseAttack *= attack;
        updateBar();
    }

    /** Yellow stars turning over the head of a boss in 그로기. */
    private void dizzy() {
        Location head = body.getLocation().add(0, body.getHeight() + 0.35, 0);
        double radius = Math.max(0.5, body.getWidth() * 0.6);
        Particle.DustOptions star = new Particle.DustOptions(Color.YELLOW, 1.3f);
        for (int i = 0; i < 3; i++) {
            double angle = age * 0.35 + Math.PI * 2 * i / 3;
            world.spawnParticle(Particle.DUST, head.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius),
                    1, 0, 0, 0, 0, star);
        }
    }

    /** What the traits do when a phase starts: the shield and the escort. */
    private void startPhaseTraits() {
        if (has(BossTrait.SHIELD)) {
            shield = maxHealth * BossTrait.SHIELD_SHARE;
        }
        if (has(BossTrait.ESCORT) && phase > 1 && Services.mobs != null) {
            escorts.removeIf(escort -> !escort.isValid());
            for (int i = 0; i < BossTrait.ESCORT_COUNT; i++) {
                LivingEntity escort = Services.mobs.spawnRegular(run, room, spotAwayFromPlayers(4, 2), false, true);
                if (escort != null) {
                    escorts.add(escort);
                }
            }
        }
    }

    // ---- the state machine --------------------------------------------------------------

    /** Called by the module in every tick. */
    void tick() {
        if (++ticks % STEP == 0) {
            step();
        }
    }

    /** One step of a fight of patterns, every {@link #STEP} ticks. */
    private void step() {
        if (state == State.DONE) {
            return;
        }
        if (body == null) {
            return;
        }
        age += STEP;
        if (!body.isValid()) {
            // Gone in a way the damage handler never saw (a command, the void): the fight still has to end.
            finish(body.getLocation());
            return;
        }
        if (state == State.DYING) {
            if (age >= stateEnd) {
                // The killing blow should have taken the body with it; make sure it does not stand there.
                body.setKiller(killer);
                body.setHealth(0);
                if (state != State.DONE) {
                    finish(body.getLocation());
                }
            }
            return;
        }
        runTickers();
        if (state == State.DONE || state == State.DYING) {
            return;
        }
        if (age % 10 == 0) {
            restoreBlocks(false);
        }
        keepLow();
        switch (state) {
            case INTRO -> {
                if (age >= introTicks) {
                    state = State.IDLE;
                    bodies.forEach(mob -> mob.setCollidable(true));
                    // It stood still on purpose: only from now on does that mean it is stuck.
                    anchorAge = age;
                    nextPatternAt = age + 30;
                    freeze(false);
                    startPhaseTraits();
                    updateBar();
                }
                return;
            }
            case PHASE_CHANGE, STUNNED -> {
                if (groggy && state == State.STUNNED && age % 4 == 0) {
                    dizzy();
                }
                if (age >= stateEnd) {
                    state = State.IDLE;
                    stunTaken = 1;
                    nextPatternAt = age + 10;
                    freeze(false);
                    glow(null);
                    if (groggy) {
                        groggy = false;
                        updateBar();
                    }
                }
            }
            case IDLE -> {
                onIdle();
                if (age >= nextPatternAt && !targets().isEmpty()) {
                    BossPattern next = choose();
                    if (next != null) {
                        current = next;
                        repeatsLeft = Math.max(1, next.repeats.getAsInt()) - 1;
                        announce(next, next.telegraph >= 0 ? next.telegraph : telegraph);
                    }
                }
            }
            case TELEGRAPH -> telegraphStep();
            case ACTIVE -> activeStep();
            case RECOVER -> {
                onIdle();
                if (age >= stateEnd) {
                    state = State.IDLE;
                }
            }
            default -> {
            }
        }
        if (state != State.DONE && state != State.DYING) {
            onStep();
        }
    }

    private void runTickers() {
        if (tickers.isEmpty()) {
            return;
        }
        List<Running> now = new ArrayList<>(tickers);
        for (Running running : now) {
            if (state == State.DONE) {
                return;
            }
            if (!tickers.contains(running)) {
                continue;
            }
            if (!running.ticker.tick(age - running.start)) {
                tickers.remove(running);
            }
        }
    }

    private @Nullable BossPattern choose() {
        List<BossPattern> ready = new ArrayList<>();
        int total = 0;
        for (BossPattern pattern : patterns) {
            if (phase < pattern.minPhase || phase > pattern.maxPhase || age < pattern.readyAt || !pattern.when.getAsBoolean()) {
                continue;
            }
            if (pattern.urgent) {
                return pattern;
            }
            ready.add(pattern);
            total += pattern.weight;
        }
        if (ready.size() > 1 && ready.remove(previous)) {
            total -= previous.weight;
        }
        if (ready.isEmpty() || total <= 0) {
            return null;
        }
        int roll = random.nextInt(total);
        for (BossPattern pattern : ready) {
            roll -= pattern.weight;
            if (roll < 0) {
                return pattern;
            }
        }
        return ready.getLast();
    }

    private void announce(BossPattern pattern, int ticks) {
        state = State.TELEGRAPH;
        stateStart = age;
        telegraphLength = ticks;
        focus = randomTarget();
        if (pattern.freeze) {
            freeze(true);
        }
        glow(pattern.glow);
        if (pattern.sound != null) {
            sound(pattern.sound, pattern.pitch);
        }
        if (pattern.big) {
            actionBar(pattern.name, NamedTextColor.RED);
        }
        pattern.onStart.run();
    }

    private void telegraphStep() {
        BossPattern pattern = current;
        int elapsed = age - stateStart;
        if (elapsed < telegraphLength) {
            pattern.onTelegraph.accept(elapsed);
            return;
        }
        pattern.onFire.run();
        if (state != State.TELEGRAPH || current != pattern) {
            return;
        }
        state = State.ACTIVE;
        stateStart = age;
        activeStep();
    }

    private void activeStep() {
        BossPattern pattern = current;
        int elapsed = age - stateStart;
        boolean more = elapsed < pattern.active && pattern.onActive.test(elapsed);
        if (state != State.ACTIVE || current != pattern || more) {
            return;
        }
        pattern.onEnd.run();
        if (state != State.ACTIVE || current != pattern) {
            return;
        }
        if (repeatsLeft > 0) {
            repeatsLeft--;
            announce(pattern, pattern.repeatTelegraph >= 0 ? pattern.repeatTelegraph : telegraphLength);
            return;
        }
        endPattern(pattern, pattern.recover);
    }

    private void endPattern(BossPattern pattern, int recover) {
        double wait = waitFactor();
        pattern.readyAt = age + (int) (pattern.cooldown * wait);
        previous = pattern;
        current = null;
        motion = null;
        state = State.RECOVER;
        stateEnd = age + recover;
        // In the awakened phase patterns come in pairs: the second follows the first without the usual wait.
        boolean pair = awakened && lastPhase() && !chained;
        chained = pair;
        nextPatternAt = stateEnd + (pair ? 0 : (int) (patternGap * wait));
        freeze(false);
        glow(null);
    }

    /** Drops the running pattern without its end: its warning is removed and any dash or leap stops. */
    private void cancelPattern() {
        motion = null;
        if (current != null) {
            BossPattern pattern = current;
            current = null;
            pattern.readyAt = age + (int) (pattern.cooldown * waitFactor());
            previous = pattern;
            pattern.onCancel.run();
        }
        glow(null);
    }

    /** Keeps a flyer within its height above the floor and brings it down at its landing times. */
    private void keepLow() {
        if (heightLimit < 0) {
            return;
        }
        double above = body.getLocation().getY() - floorY();
        boolean landing = landEvery > 0 && age % landEvery < landFor && above > 0.1;
        if (above > heightLimit || landing) {
            Vector velocity = body.getVelocity();
            velocity.setY(Math.min(velocity.getY(), -0.35));
            body.setVelocity(velocity);
        }
    }

    private void restoreBlocks(boolean all) {
        Iterator<Map.Entry<Block, TempBlock>> iterator = tempBlocks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Block, TempBlock> entry = iterator.next();
            if (all || age >= entry.getValue().until) {
                entry.getKey().setBlockData(entry.getValue().original, false);
                iterator.remove();
            }
        }
    }

    // ---- the core's slower tick ---------------------------------------------------------

    /** Every 10 ticks from the room handler: the bar, the enrage, the anti-cheese rules. True once the boss is dead. */
    final boolean coreTick(List<Player> players) {
        if (finished) {
            return true;
        }
        fighters = new ArrayList<>(players);
        showBar();
        projectiles.removeIf(projectile -> {
            if (projectile.isValid()) {
                return false;
            }
            module.owned.remove(projectile.getUniqueId());
            room.entities.remove(projectile);
            return true;
        });
        // Props that ended on their own (fangs) are forgotten.
        props.removeIf(prop -> {
            if (prop.isValid()) {
                return false;
            }
            module.owned.remove(prop.getUniqueId());
            room.entities.remove(prop);
            return true;
        });
        if (state != State.INTRO && state != State.DYING && body != null && body.isValid()) {
            watch();
        }
        return false;
    }

    /** Every 10 ticks while the boss fights: the enrage, and the rules for a body that is stuck or out of the room. */
    void watch() {
        if (!enraged && age >= enrageAt) {
            enraged = true;
            actionBar("보스가 광폭해졌어요!", NamedTextColor.RED);
            world.playSound(body.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.6f);
        }
        if (enraged) {
            boolean blink = (age / 10) % 2 == 0;
            bar.color(blink ? (barColor == BossBar.Color.RED ? BossBar.Color.YELLOW : BossBar.Color.RED) : barColor);
        }
        Location at = body.getLocation();
        if (!room.contains(at)) {
            cancelMotion();
            teleportBody(center());
            return;
        }
        if (holdsStill() || anchor == null || anchor.getWorld() != world
                || anchor.distanceSquared(at) > STUCK_DISTANCE * STUCK_DISTANCE) {
            anchor = at;
            anchorAge = age;
        } else if (age - anchorAge >= STUCK_TICKS && (state == State.IDLE || state == State.RECOVER)) {
            Player player = nearest();
            if (player != null) {
                Location to = player.getLocation().add(flatDirection(player.getLocation(), center()).multiply(2));
                world.spawnParticle(Particle.POOF, at.clone().add(0, 1, 0), 15, 0.4, 0.6, 0.4, 0.02);
                teleportBody(to);
            }
        }
    }

    private void cancelMotion() {
        motion = null;
    }

    private void showBar() {
        if (bar == null) {
            return;
        }
        Set<Player> now = new HashSet<>();
        for (Player player : api.players(run)) {
            if (room.contains(player.getLocation()) || api.isDown(player)) {
                now.add(player);
            }
        }
        for (Player player : now) {
            if (viewers.add(player)) {
                if (ModLink.has(player)) {
                    ModBoss.show(player, this);
                } else {
                    player.showBossBar(bar);
                }
            }
        }
        viewers.removeIf(player -> {
            if (now.contains(player)) {
                return false;
            }
            player.hideBossBar(bar);
            return true;
        });
    }

    /** Takes the bar and the glow teams away from a player who is leaving the entry. */
    final void forget(Player player) {
        if (bar != null && viewers.remove(player)) {
            player.hideBossBar(bar);
        }
        for (LivingEntity mob : bodies) {
            BossFx.glow(List.of(player), mob, null);
        }
    }

    private Component barName() {
        Component name = Component.empty();
        if (!traits.isEmpty()) {
            List<String> labels = new ArrayList<>();
            for (BossTrait trait : traits) {
                labels.add(trait.label);
            }
            name = name.append(Component.text("[" + String.join("·", labels) + "] ", NamedTextColor.GRAY));
        }
        if (strong) {
            name = name.append(Component.text("강한 기운 ", NamedTextColor.LIGHT_PURPLE));
        }
        if (awakened) {
            name = name.append(Component.text("각성한 ", NamedTextColor.DARK_RED));
        }
        name = name.append(Component.text(type.name, NamedTextColor.RED, TextDecoration.BOLD));
        if (phase > 1) {
            name = name.append(Component.text(awakened && lastPhase() ? " · 각성 페이즈" : " · " + phase + " 페이즈", NamedTextColor.GOLD));
        }
        if (groggy) {
            name = name.append(Component.text(" · 그로기!", NamedTextColor.YELLOW, TextDecoration.BOLD));
        } else if (staggerNeed > 0 && stagger > 0) {
            int filled = (int) Math.clamp(Math.round(stagger / staggerNeed * STAGGER_CELLS), 0, STAGGER_CELLS);
            name = name.append(Component.text(" · 그로기 ", NamedTextColor.GRAY))
                    .append(Component.text("■".repeat(filled), NamedTextColor.YELLOW))
                    .append(Component.text("■".repeat(STAGGER_CELLS - filled), NamedTextColor.DARK_GRAY));
        }
        return name;
    }

    /** Shows everybody how the fight stands now; a player with the mod is only sent what has changed. */
    final void updateBar() {
        if (bar == null) {
            return;
        }
        bar.name(barName());
        bar.progress((float) Math.clamp(health / maxHealth, 0, 1));
        if (!enraged) {
            bar.color(shield > 0 ? BossBar.Color.WHITE : barColor);
        }
        // Right away and not with the next tick of the screens: a hit has to show at once.
        for (Player player : viewers) {
            ModBoss.show(player, this);
        }
    }

    /** How far the 그로기 gauge is full, 0 to 1. The awakened phase has no 그로기, and its bar no gauge. */
    double gauge() {
        return staggerNeed > 0 ? Math.clamp(stagger / staggerNeed, 0, 1) : 0;
    }

    /** For how many more seconds the boss is in 그로기, 0 when it is not. */
    double helpless() {
        return groggy ? Math.max(0, stateEnd - age) / 20.0 : 0;
    }

    /** Whether the player is shown this fight's bar. */
    final boolean shownTo(Player player) {
        return viewers.contains(player);
    }

    /** All that the bar tells, for players with the mod. */
    final Wire.Boss wire() {
        String now = finished ? "DYING" : switch (state) {
            case INTRO -> "INTRO";
            case PHASE_CHANGE -> "PHASE";
            case DYING, DONE -> "DYING";
            default -> "FIGHT";
        };
        return new Wire.Boss(type.id, type.name, now, health, maxHealth, phase, phases,
                Arrays.stream(bounds).boxed().toList(), strong, awakened, enraged,
                has(BossTrait.SHIELD) ? shield / maxHealth : -1, awakened && lastPhase() ? -1 : gauge(), helpless(),
                traits.stream().map(trait -> trait.label).toList(), bar.hasFlag(BossBar.Flag.DARKEN_SCREEN));
    }

    // ---- the end ------------------------------------------------------------------------

    /** A body died. The first death of the fight ends it; the other bodies follow. */
    final void bodyDied(LivingEntity mob) {
        finish(mob.getLocation());
    }

    /** The boss is dead: summons vanish, silver bursts out, the party is healed and the reward altar appears. */
    final void finish(Location at) {
        if (finished) {
            return;
        }
        finished = true;
        cancelPattern();
        health = 0;
        updateBar();
        Location spot = room.contains(at) ? onFloor(at) : center();
        for (LivingEntity mob : new ArrayList<>(bodies)) {
            if (mob.isValid() && !mob.isDead()) {
                mob.setKiller(killer);
                mob.setHealth(0);
            }
        }
        world.playSound(spot, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
        dropSilver(spot);
        for (Player player : api.alive(run)) {
            api.heal(player, FULL_HEAL);
        }
        spawnAltar();
        cleanup();
    }

    private void dropSilver(Location spot) {
        int total = (int) Math.round(SILVER_BASE * Depth.scale(run.depth) * (strong ? SILVER_STRONG : 1)
                * (awakened ? SILVER_AWAKENED : 1));
        int piles = Math.min(SILVER_PILES, Math.max(1, total));
        for (int i = 0; i < piles; i++) {
            int amount = total / piles + (i < total % piles ? 1 : 0);
            double angle = Math.PI * 2 * i / piles;
            Location at = clamp(spot.clone().add(Math.cos(angle) * 1.6, 0, Math.sin(angle) * 1.6), 0.5).add(0, 0.4, 0);
            Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
                if (room.origin != null && run.rooms.contains(room)) {
                    api.dropSilver(run, room, at, amount, DungeonApi.SilverSource.BOSS);
                    world.spawnParticle(Particle.CRIT, at, 6, 0.2, 0.3, 0.2, 0.2);
                }
            }, 4L * i);
        }
    }

    /**
     * The reward altar: a display with a click box, a few blocks north of the middle so it never sits on
     * whatever the core puts there. It belongs to the room, not the fight, and goes with the floor.
     */
    private void spawnAltar() {
        Location at = center().add(0, 0, -BossModule.ALTAR_OFFSET);
        Location corner = new Location(world, at.getX() - 0.5, at.getY(), at.getZ() - 0.5);
        api.track(room, world.spawn(corner, BlockDisplay.class, display -> {
            display.setPersistent(false);
            display.setBlock(Material.ENCHANTING_TABLE.createBlockData());
            display.setGlowing(true);
            display.setGlowColorOverride(Color.YELLOW);
        }));
        api.track(room, world.spawn(at.clone().add(0, 1.5, 0), TextDisplay.class, text -> {
            text.setPersistent(false);
            text.setBillboard(Display.Billboard.CENTER);
            text.text(Component.text("보상 제단", NamedTextColor.GOLD)
                    .append(Component.newline())
                    .append(Component.text("우클릭해서 파워업을 골라요", NamedTextColor.WHITE)));
        }));
        api.track(room, world.spawn(at, Interaction.class, click -> {
            click.setPersistent(false);
            click.setInteractionWidth(1.4f);
            click.setInteractionHeight(1.3f);
            click.setResponsive(true);
            click.getPersistentDataContainer().set(BossModule.ALTAR, PersistentDataType.STRING,
                    run.depth + ":" + (strong ? 1 : 0));
        }));
        world.spawnParticle(Particle.END_ROD, at.clone().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.03);
    }

    /**
     * Removes everything the fight made and forgets it: bodies still standing, summons, escorts, displays,
     * projectiles, temporary blocks, the bar and the glow teams. Safe to call twice.
     */
    final void cleanup() {
        if (cleaned) {
            return;
        }
        cleaned = true;
        cancelPattern();
        onEnd();
        state = State.DONE;
        tickers.clear();
        List<Player> online = api.players(run);
        for (LivingEntity mob : bodies) {
            BossFx.glow(online, mob, null);
            module.bodies.remove(mob.getUniqueId());
            module.owned.remove(mob.getUniqueId());
            room.mobs.remove(mob);
            if (mob.isValid() && !mob.isDead()) {
                room.entities.remove(mob);
                mob.remove();
            }
        }
        for (LivingEntity summon : new ArrayList<>(summons)) {
            dismiss(summon);
        }
        for (LivingEntity escort : escorts) {
            if (escort.isValid()) {
                world.spawnParticle(Particle.POOF, escort.getLocation().add(0, 0.6, 0), 12, 0.3, 0.4, 0.3, 0.02);
                room.mobs.remove(escort);
                escort.remove();
            }
        }
        escorts.clear();
        for (LivingEntity fixture : new ArrayList<>(fixtures)) {
            dismiss(fixture);
        }
        for (Entity entity : props) {
            module.owned.remove(entity.getUniqueId());
            room.entities.remove(entity);
            entity.remove();
        }
        props.clear();
        for (Projectile projectile : projectiles) {
            module.owned.remove(projectile.getUniqueId());
            room.entities.remove(projectile);
            projectile.remove();
        }
        projectiles.clear();
        restoreBlocks(true);
        if (bar != null) {
            for (Player player : viewers) {
                player.hideBossBar(bar);
            }
            viewers.clear();
        }
    }

    final boolean finished() {
        return finished;
    }
}
