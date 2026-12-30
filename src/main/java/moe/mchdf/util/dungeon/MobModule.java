package moe.mchdf.util.dungeon;

import com.destroystokyo.paper.event.entity.WitchThrowPotionEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import moe.mchdf.util.mod.Wire;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.AbstractCubeMob;
import org.bukkit.entity.Breeze;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.EvokerFangs;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.entity.Vex;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.SlimeSplitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The dungeon's ordinary mobs: the table of kinds, the waves of combat rooms, elites and their affixes,
 * the damage the mobs deal, what they drop and the rules that keep a fight from getting stuck.
 *
 * The pieces: {@link MobKind} and {@link MobAffix} are the tables, {@link MobPlanner} the arithmetic,
 * {@link MobSpawner} builds the entities, {@link MobBrains} drives their behaviours, {@link MobWaves} runs a
 * room's fight and {@link MobDrops} pays out. This class holds what they share and listens to the game.
 */
final class MobModule implements DungeonModule, Listener, Services.MobSpawns {

    static final int CREEPER_FUSE_TICKS = 30;
    private static final double CREEPER_RADIUS = 2.5;
    /** A blast still does this much of its damage at the edge of its radius. */
    private static final double BLAST_EDGE = 0.25;
    private static final int VEX_ALIVE_CAP = 3;
    private static final int VEX_LIFE_CAP = 6;
    private static final double SHIELD_BLOCK = 0.3;
    private static final int SHIELD_DOWN_TICKS = 60;
    /** Facing · direction-to-attacker above this is a hit from the front. */
    private static final double FRONT_DOT = 0.3;
    private static final double AURA_FACTOR = 0.6;
    private static final int POISON_TICKS = 40;
    /** How long a hunger hit shows the Hunger effect and slows (Slowness I); hunger itself never drops inside. */
    private static final int HUNGER_TICKS = 60;
    private static final int WITHER_TICKS = 60;
    /** How long the fight waits for a dead slime to split, and how long a magma cube's split burns. */
    private static final int SPLIT_WAIT_TICKS = 40;
    private static final int FIRE_PATCH_TICKS = 60;
    private static final double FIRE_PATCH_RADIUS = 1.5;
    private static final Particle.DustOptions RED = new Particle.DustOptions(Color.RED, 1.2f);

    /** What the module keeps per entry. */
    static final class RunRecord {
        /** Items dropped by mobs and room clears on the current floor. */
        int items;
        /** Blasts waiting to go off and fire patches still burning. */
        final List<Effect> effects = new ArrayList<>();
    }

    /**
     * Something that happens at a place a little later.
     *
     * @param blast  an explosion at {@code when}; otherwise a fire patch that burns until {@code when}
     * @param damage the blast's damage at its centre
     */
    record Effect(boolean blast, Room room, Location at, int when, double damage) {
    }

    final DungeonApi api;
    final MobSpawner spawner;
    final MobBrains brains;
    final MobDrops drops;
    private final MobWaves waves;

    /** Every living mob of the module, by entity id. */
    final Map<UUID, MobData> mobs = new HashMap<>();
    /** Dead slimes and magma cubes that have not split yet, by entity id. */
    private final Map<UUID, MobData> splitting = new HashMap<>();
    private final Map<DungeonRun, RunRecord> runs = new HashMap<>();
    /** Players hit this tick by a mob whose kind replaces the vanilla on-hit effect, and the tick. */
    private final Map<UUID, Integer> struck = new HashMap<>();
    private final BukkitTask task;

    /** Set while the module itself moves a mob, so its own teleport is not taken for an enderman's. */
    private boolean ownTeleport;
    /** Set while the module deals damage in a mob's name: the amount the hit is to have. */
    private @Nullable Double forced;
    /** Set while thorns damage is being dealt, so it cannot answer itself. */
    private boolean reflecting;
    /** The slime or magma cube whose pieces are spawning right now, and the tick that is true for. */
    private @Nullable MobData splitParent;
    private int splitTick;

    MobModule(DungeonApi api) {
        this.api = api;
        this.spawner = new MobSpawner(this);
        this.brains = new MobBrains(this);
        this.drops = new MobDrops(this);
        this.waves = new MobWaves(this);
        Services.mobs = this;
        Services.handlers.put(RoomType.COMBAT, waves);
        this.task = Bukkit.getScheduler().runTaskTimer(api.plugin(), this::tickMobs, MobBrains.STEP, MobBrains.STEP);
    }

    // ---- shared helpers -----------------------------------------------------------------

    @Nullable MobData data(Entity entity) {
        return mobs.get(entity.getUniqueId());
    }

    @Nullable MobFight fight(Room room) {
        return room.data.get(MobFight.KEY) instanceof MobFight fight ? fight : null;
    }

    @Override
    public Wire.@Nullable Wave wave(DungeonRun run) {
        for (Room room : run.rooms) {
            MobFight fight = room.state == Room.State.FIGHTING ? fight(room) : null;
            if (fight != null && fight.waves.size() > 1) {
                return new Wire.Wave(fight.phase.name(), fight.index + 1, fight.waves.size(), room.mobs.size());
            }
        }
        return null;
    }

    RunRecord record(DungeonRun run) {
        return runs.computeIfAbsent(run, key -> new RunRecord());
    }

    /** The players on their feet inside the room's walls. */
    List<Player> fighters(DungeonRun run, Room room) {
        List<Player> inside = new ArrayList<>();
        for (Player player : api.alive(run)) {
            if (room.contains(player.getLocation())) {
                inside.add(player);
            }
        }
        return inside;
    }

    /** The nearest player on their feet in the room within {@code range} blocks of the location, or null. */
    @Nullable Player nearest(DungeonRun run, Room room, Location at, double range) {
        Player best = null;
        double bestDistance = range * range;
        for (Player player : fighters(run, room)) {
            double distance = player.getLocation().distanceSquared(at);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = player;
            }
        }
        return best;
    }

    /** Whether a mob can be put there: inside the room, two free blocks, something to stand on. */
    boolean standable(Room room, Location at) {
        return room.contains(at) && at.getBlock().isPassable() && at.clone().add(0, 1, 0).getBlock().isPassable()
                && !at.clone().add(0, -1, 0).getBlock().isPassable();
    }

    void teleport(LivingEntity mob, Location to) {
        ownTeleport = true;
        try {
            mob.teleport(to);
        } finally {
            ownTeleport = false;
        }
    }

    /** Mobs of the room that are alive right now. */
    int aliveIn(Room room) {
        int alive = 0;
        for (LivingEntity mob : room.mobs) {
            if (mob.isValid() && !mob.isDead()) {
                alive++;
            }
        }
        return alive;
    }

    /** Whether something of the room is still on its way: a slime about to split, a blast about to go off. */
    boolean pending(Room room, int now) {
        for (MobData data : splitting.values()) {
            if (data.room == room && now < data.splitUntil) {
                return true;
            }
        }
        for (RunRecord record : runs.values()) {
            for (Effect effect : record.effects) {
                if (effect.blast() && effect.room() == room) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Damage to a player that is not a vanilla hit (a charge, a blast). With a living source it goes out in
     * that mob's name and keeps exactly this amount through the module's own damage handler.
     */
    void hurt(Player player, double amount, @Nullable LivingEntity source, boolean explosion) {
        if (amount <= 0 || !player.isValid()) {
            return;
        }
        if (source == null || !source.isValid()) {
            player.damage(amount);
            return;
        }
        forced = amount;
        try {
            player.damage(amount, DamageSource.builder(explosion ? DamageType.EXPLOSION : DamageType.MOB_ATTACK)
                    .withCausingEntity(source).withDirectEntity(source).build());
        } finally {
            forced = null;
        }
    }

    /** An explosion that hurts only players and breaks nothing: full damage at the centre, a quarter at the edge. */
    void blast(DungeonRun run, Location at, double radius, double damage, @Nullable LivingEntity source) {
        World world = at.getWorld();
        world.spawnParticle(Particle.EXPLOSION, at, 3, radius / 4, radius / 4, radius / 4, 0);
        DisplayFx.shockwave(at, radius, Material.ORANGE_STAINED_GLASS, Color.ORANGE);
        DisplayFx.debris(at, radius, Material.COBBLED_DEEPSLATE, 8);
        world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.1f);
        for (Player player : api.alive(run)) {
            if (!player.getWorld().equals(world)) {
                continue;
            }
            double distance = player.getLocation().distance(at);
            if (distance <= radius) {
                hurt(player, damage * (1 - (1 - BLAST_EDGE) * distance / radius), source, true);
            }
        }
    }

    /** Forgets a mob that is gone: out of the glow team, its vexes with it. */
    private void retire(MobData data) {
        spawner.unmarkElite(data);
        for (LivingEntity vex : data.vexes) {
            if (vex.isValid()) {
                vex.getWorld().spawnParticle(Particle.POOF, vex.getLocation(), 6, 0.2, 0.2, 0.2, 0.02);
                vex.remove();
            }
        }
        data.vexes.clear();
    }

    /** The room is going away: nothing of it is remembered. */
    void forgetRoom(DungeonRun run, Room room) {
        mobs.values().removeIf(data -> {
            if (data.room != room) {
                return false;
            }
            retire(data);
            return true;
        });
        splitting.values().removeIf(data -> data.room == room);
        RunRecord record = runs.get(run);
        if (record != null) {
            record.effects.removeIf(effect -> effect.room() == room);
        }
    }

    // ---- Services.MobSpawns -------------------------------------------------------------

    @Override
    public LivingEntity spawnRegular(DungeonRun run, Room room, Location at, boolean reward, boolean counted) {
        int depth = Math.max(run.depth, 1);
        MobKind kind = MobPlanner.ordinary(api.random(), depth);
        return spawner.spawnKind(run, room, at, kind, false, reward ? MobPlanner.looseSilver(kind, depth) : 0, reward,
                counted).getFirst();
    }

    @Override
    public LivingEntity spawnElite(DungeonRun run, Room room, Location at, EntityType type, String name) {
        return spawner.spawnCustomElite(run, room, at, type, name);
    }

    @Override
    public List<String> kindIds() {
        List<String> ids = new ArrayList<>();
        for (MobKind kind : MobKind.values()) {
            ids.add(kind.id);
        }
        return ids;
    }

    @Override
    public String kindName(String id) {
        MobKind kind = kind(id);
        return kind == null ? id : kind.label;
    }

    @Override
    public List<Services.WaitingMob> waiting(DungeonRun run, Room room) {
        return waves.waiting(run, room);
    }

    @Override
    public EntityType kindType(String id) {
        MobKind kind = kind(id);
        EntityType type = kind == null ? null : MobSpawner.entityType(kind.type);
        return type == null ? EntityType.ZOMBIE : type;
    }

    @Override
    public List<String> affixIds() {
        List<String> ids = new ArrayList<>();
        for (MobAffix affix : MobAffix.values()) {
            ids.add(affix.name().toLowerCase(java.util.Locale.ROOT));
        }
        return ids;
    }

    @Override
    public String affixName(String id) {
        MobAffix affix = affix(id);
        return affix == null ? id : affix.label;
    }

    @Override
    public List<LivingEntity> spawnKind(DungeonRun run, Room room, Location at, String id, boolean elite,
                                        java.util.Collection<String> affixes) {
        MobKind kind = kind(id);
        if (kind == null) {
            return List.of();
        }
        java.util.Set<MobAffix> forced = java.util.EnumSet.noneOf(MobAffix.class);
        for (String name : affixes) {
            MobAffix affix = affix(name);
            if (affix != null) {
                forced.add(affix);
            }
        }
        int silver = MobPlanner.looseSilver(kind, Math.max(run.depth, 1));
        return spawner.spawnKind(run, room, at, kind, elite, silver, true, false, forced);
    }

    private static @Nullable MobKind kind(String id) {
        for (MobKind kind : MobKind.values()) {
            if (kind.id.equals(id)) {
                return kind;
            }
        }
        return null;
    }

    private static @Nullable MobAffix affix(String id) {
        for (MobAffix affix : MobAffix.values()) {
            if (affix.name().equalsIgnoreCase(id)) {
                return affix;
            }
        }
        return null;
    }

    @Override
    public double referenceHealth(DungeonRun run) {
        return MobKind.HUNGRY_CORPSE.health * MobPlanner.healthFactor(run);
    }

    @Override
    public double referenceDamage(DungeonRun run) {
        return MobKind.HUNGRY_CORPSE.attack * MobPlanner.attackFactor(run);
    }

    // ---- lifecycle ----------------------------------------------------------------------

    private void tickMobs() {
        if (mobs.isEmpty()) {
            return;
        }
        int now = Bukkit.getCurrentTick();
        for (MobData data : List.copyOf(mobs.values())) {
            brains.tick(data, now);
        }
    }

    @Override
    public void tick(DungeonRun run, int tick) {
        int now = Bukkit.getCurrentTick();
        // A mob that is gone without having died (a creeper that blew up, a vex past its time).
        for (Iterator<MobData> iterator = mobs.values().iterator(); iterator.hasNext(); ) {
            MobData data = iterator.next();
            if (data.run != run || data.entity.isValid()) {
                continue;
            }
            iterator.remove();
            retire(data);
            if (data.reward) {
                drops.mobVanished(data, fight(data.room));
            }
        }
        splitting.values().removeIf(data -> data.run == run && now >= data.splitUntil);
        RunRecord record = runs.get(run);
        if (record == null) {
            return;
        }
        for (Iterator<Effect> iterator = record.effects.iterator(); iterator.hasNext(); ) {
            Effect effect = iterator.next();
            World world = effect.at().getWorld();
            if (effect.blast()) {
                if (now < effect.when()) {
                    world.spawnParticle(Particle.DUST, effect.at(), 20, 0.5, 0.5, 0.5, 0, RED);
                    continue;
                }
                iterator.remove();
                blast(run, effect.at(), MobAffix.BLAST_RADIUS, effect.damage(), null);
                continue;
            }
            if (now >= effect.when()) {
                iterator.remove();
                continue;
            }
            world.spawnParticle(Particle.FLAME, effect.at(), 14, 0.7, 0.2, 0.7, 0.01);
            for (Player player : api.alive(run)) {
                if (player.getWorld().equals(world)
                        && player.getLocation().distanceSquared(effect.at()) <= FIRE_PATCH_RADIUS * FIRE_PATCH_RADIUS) {
                    player.setFireTicks(Math.max(player.getFireTicks(), FIRE_PATCH_TICKS));
                }
            }
        }
    }

    @Override
    public void onFloorStart(DungeonRun run) {
        RunRecord record = record(run);
        record.items = 0;
        record.effects.clear();
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        struck.remove(player.getUniqueId());
        for (Room room : run.rooms) {
            MobFight fight = fight(room);
            if (fight != null) {
                MobPlanner.rescale(fight, run);
            }
        }
    }

    @Override
    public void onRunEnd(DungeonRun run) {
        mobs.values().removeIf(data -> {
            if (data.run != run) {
                return false;
            }
            retire(data);
            return true;
        });
        splitting.values().removeIf(data -> data.run == run);
        runs.remove(run);
    }

    @Override
    public void shutdown() {
        task.cancel();
        for (MobData data : List.copyOf(mobs.values())) {
            retire(data);
            data.entity.remove();
        }
        mobs.clear();
        splitting.clear();
        runs.clear();
        struck.clear();
    }

    // ---- damage -------------------------------------------------------------------------

    /** The mob behind a hit: the shooter of a projectile, the caster of fangs, or the damager itself. */
    private static @Nullable Entity source(Entity damager) {
        if (damager instanceof Projectile projectile) {
            return projectile.getShooter() instanceof Entity shooter ? shooter : null;
        }
        if (damager instanceof EvokerFangs fangs) {
            return fangs.getOwner();
        }
        return damager;
    }

    /**
     * Sets what a hit of one of the module's mobs does to a player (melee, arrow, potion, fang, wind charge
     * alike): the kind's attack with the depth and run factors, whatever the vanilla number was. Also keeps
     * the dungeon's mobs from hurting each other.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMobAttack(EntityDamageByEntityEvent event) {
        Entity source = source(event.getDamager());
        MobData attacker = source == null ? null : data(source);
        if (event.getEntity() instanceof Player victim) {
            if (attacker == null) {
                return;
            }
            if (forced != null) {
                event.setDamage(forced);
                return;
            }
            int now = Bukkit.getCurrentTick();
            if (now < attacker.stunnedUntil || attacker.attack <= 0) {
                event.setCancelled(true);
                return;
            }
            event.setDamage(attacker.attack);
            if (attacker.has(MobKind.Trait.POISON_BITE) || attacker.has(MobKind.Trait.HUNGER_HIT)
                    || attacker.has(MobKind.Trait.WITHER_HIT)) {
                struck.put(victim.getUniqueId(), now);
            }
            return;
        }
        if (source != null && !(source instanceof Player) && (attacker != null || api.isDungeonMob(source))
                && (data(event.getEntity()) != null || api.isDungeonMob(event.getEntity()))) {
            event.setCancelled(true);
        }
    }

    /** The vanilla poison, hunger or wither of a hit is dropped; the kind's own effect is applied instead. */
    @EventHandler(ignoreCancelled = true)
    public void onVanillaHitEffect(EntityPotionEffectEvent event) {
        if (event.getCause() != EntityPotionEffectEvent.Cause.ATTACK || !(event.getEntity() instanceof Player player)
                || event.getAction() == EntityPotionEffectEvent.Action.REMOVED
                || event.getAction() == EntityPotionEffectEvent.Action.CLEARED) {
            return;
        }
        Integer tick = struck.get(player.getUniqueId());
        if (tick != null && tick == Bukkit.getCurrentTick()) {
            event.setCancelled(true);
        }
    }

    /**
     * What a mob's defences take off a player's weapon hit: the shield bearer's frontal block and the
     * guardian knight's aura. Done as a hit hook, so effects that react to the damage dealt (lifesteal, echo)
     * see what really landed. Plugin damage (a bomb, a bleed) has no direction and is not blocked.
     */
    @Override
    public void onHit(Hit hit) {
        MobData data = data(hit.victim);
        if (data == null) {
            return;
        }
        LivingEntity mob = hit.victim;
        Player player = hit.attacker;
        int now = Bukkit.getCurrentTick();
        if (data.has(MobKind.Trait.FRONT_SHIELD) && data.shieldDownUntil == 0) {
            if (hit.melee() && Tag.ITEMS_AXES.isTagged(player.getInventory().getItemInMainHand().getType())) {
                // An axe knocks the shield down: this hit and the next 3 seconds land in full.
                data.shieldDownUntil = now + SHIELD_DOWN_TICKS;
                if (mob.getEquipment() != null) {
                    mob.getEquipment().setItem(EquipmentSlot.OFF_HAND, null);
                }
                mob.getWorld().playSound(mob.getLocation(), Sound.ITEM_SHIELD_BREAK, 1f, 1f);
            } else if (fromFront(mob, player)) {
                hit.damage *= SHIELD_BLOCK;
                mob.getWorld().playSound(mob.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
            }
        }
        if (guarded(data, mob)) {
            hit.damage *= AURA_FACTOR;
        }
    }

    private static boolean fromFront(LivingEntity mob, Entity attacker) {
        Vector facing = mob.getLocation().getDirection().setY(0);
        Vector toAttacker = attacker.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
        if (facing.lengthSquared() < 1.0E-4 || toAttacker.lengthSquared() < 1.0E-4) {
            return true;
        }
        return facing.normalize().dot(toAttacker.normalize()) > FRONT_DOT;
    }

    /** Whether another living guardian knight of the room stands within its aura's reach. */
    private boolean guarded(MobData data, LivingEntity mob) {
        for (LivingEntity other : data.room.mobs) {
            if (other == mob || !other.isValid() || other.isDead()) {
                continue;
            }
            MobData otherData = data(other);
            if (otherData != null && otherData.has(MobKind.Trait.AURA)
                    && other.getLocation().distanceSquared(mob.getLocation()) <= MobBrains.AURA_RANGE * MobBrains.AURA_RANGE) {
                return true;
            }
        }
        return false;
    }

    /** What follows from a hit that landed: on-hit effects of mobs and affixes, thorns, the teleport affix. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterDamage(EntityDamageByEntityEvent event) {
        Entity source = source(event.getDamager());
        double dealt = event.getFinalDamage();
        int now = Bukkit.getCurrentTick();
        if (event.getEntity() instanceof Player victim) {
            MobData attacker = source == null ? null : data(source);
            if (attacker != null && dealt > 0) {
                afterMobHit(attacker, victim, dealt);
            }
            return;
        }
        MobData data = data(event.getEntity());
        if (data == null) {
            return;
        }
        MobFight fight = fight(data.room);
        if (fight != null) {
            fight.lastDamageTick = now;
        }
        if (!(source instanceof Player attacker) || dealt <= 0) {
            return;
        }
        boolean melee = !api.pluginDamage() && event.getDamager() == attacker && (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK);
        if (melee && data.affixes.contains(MobAffix.THORNS) && !reflecting) {
            reflecting = true;
            try {
                attacker.damage(Math.min(MobAffix.THORNS_CAP, dealt * MobAffix.THORNS_SHARE));
            } finally {
                reflecting = false;
            }
        }
        if (data.affixes.contains(MobAffix.TELEPORT) && now >= data.nextBlink && data.alive()
                && !data.entity.isInsideVehicle() && data.room.origin != null) {
            blink(data, now);
        }
    }

    private void afterMobHit(MobData attacker, Player victim, double dealt) {
        if (attacker.has(MobKind.Trait.POISON_BITE)) {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.POISON, POISON_TICKS, 0));
        }
        if (attacker.has(MobKind.Trait.HUNGER_HIT)) {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, HUNGER_TICKS, 0));
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, HUNGER_TICKS, 0));
        }
        if (attacker.has(MobKind.Trait.WITHER_HIT)) {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, WITHER_TICKS, 1));
        }
        if (attacker.affixes.contains(MobAffix.FROST)) {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, MobAffix.FROST_TICKS, 1));
        }
        if (attacker.affixes.contains(MobAffix.FLAME)) {
            victim.setFireTicks(Math.max(victim.getFireTicks(), MobAffix.FLAME_TICKS));
        }
        if (attacker.affixes.contains(MobAffix.VAMPIRIC) && attacker.alive()) {
            LivingEntity mob = attacker.entity;
            mob.setHealth(Math.min(api.maxHealth(mob), mob.getHealth() + dealt * MobAffix.VAMPIRIC_SHARE));
            mob.getWorld().spawnParticle(Particle.DUST, mob.getLocation().add(0, mob.getHeight() / 2, 0), 10, 0.3, 0.4,
                    0.3, 0, RED);
        }
    }

    /** The teleport affix: to a random free spot of the room within 6 blocks. */
    private void blink(MobData data, int now) {
        Random random = api.random();
        Location here = data.entity.getLocation();
        for (int i = 0; i < 10; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = 2 + random.nextDouble() * (MobAffix.TELEPORT_RANGE - 2);
            Location spot = here.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
            if (!standable(data.room, spot)) {
                continue;
            }
            data.nextBlink = now + MobAffix.TELEPORT_COOLDOWN;
            World world = here.getWorld();
            world.spawnParticle(Particle.PORTAL, here.clone().add(0, 1, 0), 20, 0.3, 0.6, 0.3, 0.2);
            teleport(data.entity, spot);
            world.playSound(spot, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.4f);
            return;
        }
    }

    /**
     * An enderman lets every arrow and trident pass and a breeze turns them back, which would leave the void
     * stalker and the gust spirit untouchable for ranged weapons: the shot is turned into a hit of the
     * shooter's weapon power instead.
     */
    @EventHandler(ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event) {
        LivingEntity target = event.getHitEntity() instanceof Enderman || event.getHitEntity() instanceof Breeze
                ? (LivingEntity) event.getHitEntity() : null;
        if (target == null || !(event.getEntity() instanceof AbstractArrow arrow)
                || !(arrow.getShooter() instanceof Player shooter)) {
            return;
        }
        MobData data = data(target);
        if (data == null || api.run(shooter) != data.run || api.isDown(shooter)) {
            return;
        }
        api.damage(shooter, target, api.weaponPower(shooter));
        if (target instanceof Breeze) {
            event.setCancelled(true);
            Projectiles.spend(arrow);
        } else if (!(arrow instanceof Trident)) {
            event.setCancelled(true);
            arrow.remove();
        }
    }

    /** The shield affix: no knockback while any of the absorption is left. */
    @EventHandler(ignoreCancelled = true)
    public void onKnockback(EntityKnockbackEvent event) {
        MobData data = data(event.getEntity());
        if (data != null && data.affixes.contains(MobAffix.SHIELD) && data.entity.getAbsorptionAmount() > 0) {
            event.setCancelled(true);
        }
    }

    // ---- what the mobs may and may not do -----------------------------------------------

    /** Mobs fight the players of their own entry who are on their feet, and nobody else; a healer fights nobody. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        MobData data = data(event.getEntity());
        LivingEntity target = event.getTarget();
        if (data == null || target == null) {
            return;
        }
        if (target.getPersistentDataContainer().has(DungeonKeys.ALLY) && !data.has(MobKind.Trait.HEALER)) {
            // Wolves and other helpers of the players may be fought back.
            return;
        }
        if (data.has(MobKind.Trait.HEALER) || !(target instanceof Player player) || api.run(player) != data.run
                || api.isDown(player)) {
            event.setCancelled(true);
        }
    }

    /** An enderman of ours never teleports on its own; the module moves it. */
    @EventHandler(ignoreCancelled = true)
    public void onTeleport(EntityTeleportEvent event) {
        if (!ownTeleport && event.getEntity() instanceof Enderman && data(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    /** No picking up blocks, no silverfish in the walls, no trampling. */
    @EventHandler(ignoreCancelled = true)
    public void onChangeBlock(EntityChangeBlockEvent event) {
        if (data(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    /** A creeper of ours blows up the module's way: players only, no blocks, 2.5 blocks wide. */
    @EventHandler(ignoreCancelled = true)
    public void onPrime(ExplosionPrimeEvent event) {
        if (!(event.getEntity() instanceof Creeper creeper)) {
            return;
        }
        MobData data = data(creeper);
        if (data == null) {
            return;
        }
        event.setCancelled(true);
        blast(data.run, creeper.getLocation().add(0, 0.5, 0), CREEPER_RADIUS, data.attack, creeper);
        creeper.remove();
    }

    /** Whatever else of ours explodes (a wind charge) breaks no blocks. */
    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        Entity source = source(event.getEntity());
        if (source != null && data(source) != null) {
            event.blockList().clear();
        }
    }

    /** A herb witch throws only slowness and weakness; a healer throws nothing. */
    @EventHandler(ignoreCancelled = true)
    public void onWitchThrow(WitchThrowPotionEvent event) {
        MobData data = data(event.getEntity());
        if (data == null) {
            return;
        }
        if (data.has(MobKind.Trait.HEALER)) {
            event.setCancelled(true);
        } else if (data.has(MobKind.Trait.DEBUFF_POTIONS)) {
            ItemStack potion = new ItemStack(Material.SPLASH_POTION);
            PotionType type = api.random().nextBoolean() ? PotionType.SLOWNESS : PotionType.WEAKNESS;
            potion.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(type));
            event.setPotion(potion);
        }
    }

    /** Counts a bogged's arrows; after the second it moves ({@link MobBrains}). */
    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        MobData data = data(event.getEntity());
        if (data != null && data.has(MobKind.Trait.REPOSITION)) {
            data.shots++;
        }
    }

    /** A mob that just hit a player catches its breath before it can attack again ({@link MobBrains}). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMobStrike(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || event.getDamager().getPersistentDataContainer().has(DungeonKeys.BOSS)) {
            return;
        }
        MobData data = data(event.getDamager());
        if (data != null) {
            data.recoverFrom = Bukkit.getCurrentTick();
            data.recoverUntil = data.recoverFrom + MobBrains.MELEE_RECOVER_TICKS;
        }
    }

    /** So does one that just fired an arrow, a fireball, a potion or a wind charge. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMobShot(org.bukkit.event.entity.ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof LivingEntity shooter)
                || shooter.getPersistentDataContainer().has(DungeonKeys.BOSS)) {
            return;
        }
        MobData data = data(shooter);
        if (data != null) {
            MobBrains.recoverFromShot(data);
        }
    }

    // ---- pieces and summons -------------------------------------------------------------

    /** A slime or magma cube of ours splits: within the room's head count, and a magma cube leaves fire. */
    @EventHandler(ignoreCancelled = true)
    public void onSplit(SlimeSplitEvent event) {
        MobData data = splitting.remove(event.getEntity().getUniqueId());
        if (data == null) {
            return;
        }
        if (data.counted) {
            int free = MobPlanner.aliveCap(data.run) - aliveIn(data.room);
            if (free <= 0) {
                event.setCancelled(true);
                return;
            }
            event.setCount(Math.min(event.getCount(), free));
        }
        int now = Bukkit.getCurrentTick();
        splitParent = data;
        splitTick = now;
        if (data.has(MobKind.Trait.FIRE_SPLIT)) {
            record(data.run).effects.add(new Effect(false, data.room, event.getEntity().getLocation().add(0, 0.2, 0),
                    now + FIRE_PATCH_TICKS, 0));
            DisplayFx.patch(event.getEntity().getLocation(), FIRE_PATCH_RADIUS, Material.MAGMA_BLOCK, null, FIRE_PATCH_TICKS);
        }
    }

    /** Takes in the pieces of a split and the vexes of a summoner as the game spawns them. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        LivingEntity entity = event.getEntity();
        if (event.getSpawnReason() == CreatureSpawnEvent.SpawnReason.SLIME_SPLIT) {
            MobData parent = splitParent;
            if (parent != null && splitTick == Bukkit.getCurrentTick() && entity instanceof AbstractCubeMob
                    && entity.getType() == parent.entity.getType()) {
                spawner.adoptPiece(parent, entity);
            }
        } else if (event.getSpawnReason() == CreatureSpawnEvent.SpawnReason.SPELL && entity instanceof Vex vex) {
            MobData summoner = vex.getOwner() == null ? null : data(vex.getOwner());
            if (summoner == null) {
                return;
            }
            summoner.vexes.removeIf(other -> !other.isValid() || other.isDead());
            if (summoner.vexes.size() >= VEX_ALIVE_CAP || summoner.vexTotal >= VEX_LIFE_CAP
                    || summoner.counted && aliveIn(summoner.room) >= MobPlanner.aliveCap(summoner.run)) {
                event.setCancelled(true);
                return;
            }
            spawner.adoptVex(summoner, vex);
        }
    }

    // ---- death --------------------------------------------------------------------------

    /** A mob of ours died: nothing vanilla drops; its vexes go, its affixes fire, its silver and item fall. */
    @EventHandler(ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        LivingEntity mob = event.getEntity();
        MobData data = mobs.remove(mob.getUniqueId());
        if (data == null) {
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        retire(data);
        int now = Bukkit.getCurrentTick();
        Location at = mob.getLocation();
        MobFight fight = fight(data.room);
        if (fight != null) {
            fight.lastDamageTick = now;
        }
        boolean leavesMore = false;
        if (mob instanceof AbstractCubeMob cube && cube.getSize() > 1) {
            // The pieces appear when the death animation ends; the fight waits for them.
            data.splitUntil = now + SPLIT_WAIT_TICKS;
            splitting.put(mob.getUniqueId(), data);
            leavesMore = true;
        }
        if (data.affixes.contains(MobAffix.SPLIT) && data.room.origin != null) {
            leavesMore |= spawner.spawnCopies(data, at) > 0;
        }
        if (data.affixes.contains(MobAffix.BLAST)) {
            record(data.run).effects.add(new Effect(true, data.room, at.clone().add(0, 0.5, 0),
                    now + MobAffix.BLAST_DELAY, MobAffix.BLAST_DAMAGE * MobPlanner.attackFactor(data.run)));
            // The warning is a red patch the size of the blast, there until it goes off.
            DisplayFx.patch(at, MobAffix.BLAST_RADIUS, Material.RED_STAINED_GLASS, Color.RED, MobAffix.BLAST_DELAY);
        }
        if (data.reward) {
            boolean last = !leavesMore && fight != null && fight.phase == MobFight.Phase.ACTIVE && fight.lastWave()
                    && data.room.mobs.stream().noneMatch(other -> other != mob && other.isValid() && !other.isDead());
            drops.mobDied(data, at, fight, last);
        }
    }
}
