package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.AbstractCubeMob;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.Player;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Vex;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Puts the module's mobs into the world: name, equipment, attributes and tags are set before the mob
 * appears, then it is registered with the module, tracked for its room and given its behaviours.
 */
final class MobSpawner {

    /** Scoreboard team that colours an elite's glow yellow. */
    private static final String ELITE_TEAM = "mcutil_dgn_elite";
    private static final double FOLLOW_RANGE = 32;
    private static final EquipmentSlot[] GEAR_SLOTS = {EquipmentSlot.HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HEAD,
            EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** Id, name and base damage of a summoner's vex. */
    static final String VEX_ID = "vex";
    private static final String VEX_LABEL = "망령";
    private static final double VEX_ATTACK = 2;
    /** A split piece hits for this much of what its parent did. */
    private static final double PIECE_ATTACK = 0.6;
    private static final String RIDER_LABEL = "파성추 기수";
    /** An elite of a caller's type hits this many times as hard as a plain melee mob. */
    private static final double CUSTOM_ELITE_ATTACK = 1.5;

    private final MobModule module;
    private final DungeonApi api;

    MobSpawner(MobModule module) {
        this.module = module;
        this.api = module.api;
    }

    // ---- wave mobs ----------------------------------------------------------------------

    /**
     * Spawns the kind (all bodies of a pack, the ram with its rider) and returns the bodies.
     *
     * @param silver  what the mob (or the pack together) drops when it dies, if {@code reward}
     * @param counted whether the bodies are added to {@link Room#mobs}
     */
    List<LivingEntity> spawnKind(DungeonRun run, Room room, Location at, MobKind kind, boolean elite, int silver,
                                 boolean reward, boolean counted) {
        return spawnKind(run, room, at, kind, elite, silver, reward, counted, Set.of());
    }

    /** As above; an elite takes {@code forced} as its affixes when it is not empty (the practice room). */
    List<LivingEntity> spawnKind(DungeonRun run, Room room, Location at, MobKind kind, boolean elite, int silver,
                                 boolean reward, boolean counted, Set<MobAffix> forced) {
        Random random = api.random();
        int depth = Math.max(run.depth, 1);
        Set<MobAffix> affixes = EnumSet.noneOf(MobAffix.class);
        if (elite && !forced.isEmpty()) {
            affixes.addAll(forced);
        } else if (elite) {
            affixes.addAll(MobAffix.roll(random, depth, MobAffix.count(random, run.run),
                    kind.has(MobKind.Trait.STALK) || MobAffix.teleports(entityType(kind.type))));
        }
        double health = MobPlanner.healthFactor(run) * (elite ? MobPlanner.ELITE_HEALTH : 1);
        double attack = kind.attack * MobPlanner.attackFactor(run);
        MobData.Pack pack = kind.heads() > 1 ? new MobData.Pack() : null;
        int bodies = kind.has(MobKind.Trait.PACK) ? MobKind.PACK_SIZE : 1;
        List<MobData> spawned = new ArrayList<>();
        for (int i = 0; i < bodies; i++) {
            Location spot = i == 0 ? at : at.clone().add(random.nextDouble() - 0.5, 0, random.nextDouble() - 0.5);
            spawned.add(create(run, room, spot, kind.type, kind, kind.id, kind.label, kind.health, health, attack,
                    affixes, elite, reward, 1, false));
        }
        if (kind.has(MobKind.Trait.RIDER)) {
            MobKind riderKind = MobKind.WRAITH_SUMMONER;
            MobData rider = create(run, room, at, Evoker.class, riderKind, riderKind.id, RIDER_LABEL, riderKind.health,
                    health, riderKind.attack * MobPlanner.attackFactor(run), affixes, false, reward, 1, false);
            spawned.getFirst().entity.addPassenger(rider.entity);
            spawned.add(rider);
        }
        List<LivingEntity> bodiesOut = new ArrayList<>();
        for (MobData data : spawned) {
            data.counted = counted;
            if (pack != null) {
                data.pack = pack;
                pack.alive++;
            } else {
                data.silver = reward ? silver : 0;
            }
            if (counted) {
                room.mobs.add(data.entity);
            }
            bodiesOut.add(data.entity);
        }
        if (pack != null) {
            pack.silver = reward ? silver : 0;
        }
        return bodiesOut;
    }

    /** An elite of a vanilla type the caller chose (a mimic): elite numbers and affixes, no reward of its own. */
    LivingEntity spawnCustomElite(DungeonRun run, Room room, Location at, EntityType type, String name) {
        Random random = api.random();
        Class<?> raw = type.getEntityClass();
        Class<? extends LivingEntity> entityClass = raw != null && LivingEntity.class.isAssignableFrom(raw)
                ? raw.asSubclass(LivingEntity.class) : Zombie.class;
        Set<MobAffix> affixes = MobAffix.roll(random, Math.max(run.depth, 1), MobAffix.count(random, run.run),
                MobAffix.teleports(type));
        double health = module.referenceHealth(run) * MobPlanner.ELITE_HEALTH;
        double attack = module.referenceDamage(run) * CUSTOM_ELITE_ATTACK;
        String id = type.getKey().getKey();
        LivingEntity elite = create(run, room, at, entityClass, null, id, name, health, 1, attack, affixes, true, false,
                1, true).entity;
        // It pays nothing itself, but it is a real kill for whoever rewards it.
        elite.getPersistentDataContainer().remove(DungeonKeys.NO_REWARD);
        return elite;
    }

    /** The two small copies a {@link MobAffix#SPLIT} elite dies into. Returns how many appeared. */
    int spawnCopies(MobData parent, Location at) {
        Class<?> raw = parent.entity.getType().getEntityClass();
        if (raw == null || !LivingEntity.class.isAssignableFrom(raw)) {
            return 0;
        }
        int copies = MobAffix.SPLIT_COPIES;
        if (parent.counted) {
            // The dying parent may still be listed, so this errs on the side of fewer copies.
            copies = Math.min(copies, MobPlanner.aliveCap(parent.run) - module.aliveIn(parent.room));
        }
        Random random = api.random();
        double health = api.maxHealth(parent.entity) * MobAffix.SPLIT_HEALTH;
        int made = 0;
        for (int i = 0; i < copies; i++) {
            Location spot = at.clone().add(random.nextDouble() - 0.5, 0, random.nextDouble() - 0.5);
            if (!module.standable(parent.room, spot)) {
                spot = at.clone();
            }
            MobData copy = create(parent.run, parent.room, spot, raw.asSubclass(LivingEntity.class), parent.kind,
                    parent.id, parent.label, health, 1, parent.attack, EnumSet.noneOf(MobAffix.class), false, false,
                    MobAffix.SPLIT_SCALE, false);
            copy.counted = parent.counted;
            if (copy.counted) {
                parent.room.mobs.add(copy.entity);
            }
            made++;
        }
        return made;
    }

    // ---- mobs the game spawns for ours --------------------------------------------------

    /** A piece of a split slime or magma cube, taken in before it enters the world: no reward, waited for. */
    void adoptPiece(MobData parent, LivingEntity piece) {
        tag(piece, parent.id, parent.run, false, false);
        piece.customName(name(parent.label, Set.of()));
        piece.setCustomNameVisible(false);
        piece.setPersistent(false);
        AttributeInstance health = piece.getAttribute(Attribute.MAX_HEALTH);
        if (health != null) {
            double value = health.getBaseValue() * parent.healthScale;
            health.setBaseValue(value);
            piece.setHealth(value);
        }
        setBase(piece, Attribute.FOLLOW_RANGE, FOLLOW_RANGE);
        MobData data = new MobData(piece, parent.kind, parent.id, parent.label, parent.run, parent.room);
        data.attack = Math.max(1, parent.attack * PIECE_ATTACK);
        data.healthScale = parent.healthScale;
        register(data, parent.counted);
    }

    /** A vex an evoker of ours has just summoned: no reward, waited for, gone when the summoner dies. */
    void adoptVex(MobData summoner, Vex vex) {
        tag(vex, VEX_ID, summoner.run, false, false);
        vex.customName(name(VEX_LABEL, Set.of()));
        vex.setCustomNameVisible(false);
        vex.setPersistent(false);
        MobData data = new MobData(vex, null, VEX_ID, VEX_LABEL, summoner.run, summoner.room);
        data.attack = VEX_ATTACK * MobPlanner.attackFactor(summoner.run);
        register(data, summoner.counted);
        summoner.vexes.add(vex);
        summoner.vexTotal++;
    }

    private void register(MobData data, boolean counted) {
        int now = Bukkit.getCurrentTick();
        data.counted = counted;
        data.lastMoved = now;
        module.mobs.put(data.entity.getUniqueId(), data);
        api.track(data.room, data.entity);
        if (counted) {
            data.room.mobs.add(data.entity);
        }
    }

    // ---- building one mob ---------------------------------------------------------------

    /**
     * @param baseHealth  health before {@code healthScale}, or 0 to scale the type's own
     * @param randomize   let the game give the mob its usual equipment (types without a row in the table)
     */
    private <T extends LivingEntity> MobData create(DungeonRun run, Room room, Location at, Class<T> type,
                                                    @Nullable MobKind kind, String id, String label, double baseHealth,
                                                    double healthScale, double attack, Set<MobAffix> affixes,
                                                    boolean elite, boolean reward, double scale, boolean randomize) {
        int steps = kind == null ? 0
                : Math.max(0, Depth.zone(Math.max(run.depth, 1)).ordinal() - kind.zone().ordinal());
        T entity = at.getWorld().spawn(at, type, CreatureSpawnEvent.SpawnReason.CUSTOM, randomize, mob -> {
            tag(mob, id, run, elite, reward);
            mob.customName(name(label, affixes));
            mob.setCustomNameVisible(elite);
            mob.setPersistent(false);
            mob.setCanPickupItems(false);
            vanillaQuirks(mob);
            if (kind != null && kind.cubeSize() > 0 && mob instanceof AbstractCubeMob cube) {
                cube.setSize(kind.cubeSize());
            }
            if (mob instanceof Mob creature) {
                // Never despawns on its own, yet is not written to disk either.
                creature.setPersistenceRequired(true);
                equip(creature, kind, steps);
            }
            AttributeInstance maxHealth = mob.getAttribute(Attribute.MAX_HEALTH);
            if (maxHealth != null) {
                double value = (baseHealth > 0 ? baseHealth : maxHealth.getBaseValue()) * healthScale;
                maxHealth.setBaseValue(value);
                mob.setHealth(value);
            }
            setBase(mob, Attribute.FOLLOW_RANGE, FOLLOW_RANGE);
            double speed = (kind == null ? 1 : kind.speed()) * (affixes.contains(MobAffix.SWIFT) ? MobAffix.SWIFT_SPEED : 1);
            if (speed != 1) {
                multiplyBase(mob, Attribute.MOVEMENT_SPEED, speed);
                multiplyBase(mob, Attribute.FLYING_SPEED, speed);
            }
            double size = scale * (kind == null ? 1 : kind.scale()) * (elite ? MobPlanner.ELITE_SCALE : 1);
            if (size != 1) {
                multiplyBase(mob, Attribute.SCALE, size);
            }
            if (elite) {
                AttributeInstance knockback = mob.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
                if (knockback != null) {
                    knockback.setBaseValue(knockback.getBaseValue() + MobPlanner.ELITE_KNOCKBACK_RESISTANCE);
                }
            }
            if (affixes.contains(MobAffix.SHIELD)) {
                setBase(mob, Attribute.MAX_ABSORPTION, MobAffix.SHIELD_AMOUNT);
            }
            if (affixes.contains(MobAffix.FLAME)) {
                mob.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, PotionEffect.INFINITE_DURATION, 0,
                        false, false));
            }
        });
        MobData data = new MobData(entity, kind, id, label, run, room);
        data.affixes.addAll(affixes);
        data.elite = elite;
        data.reward = reward;
        data.attack = attack;
        data.healthScale = healthScale;
        int now = Bukkit.getCurrentTick();
        data.lastSpot = entity.getLocation();
        data.lastMoved = now;
        data.nextCharge = now + MobBrains.FIRST_CHARGE_DELAY;
        data.nextAbility = now + MobBrains.abilityPeriod(data);
        module.mobs.put(entity.getUniqueId(), data);
        api.track(room, entity);
        if (elite) {
            markElite(data);
        }
        module.brains.attach(data);
        if (entity instanceof Mob creature && !data.has(MobKind.Trait.HEALER)) {
            Player target = module.nearest(run, room, at, 64);
            if (target != null) {
                creature.setTarget(target);
            }
        }
        return data;
    }

    private static void tag(LivingEntity mob, String id, DungeonRun run, boolean elite, boolean reward) {
        PersistentDataContainer data = mob.getPersistentDataContainer();
        data.set(DungeonKeys.MOB, PersistentDataType.STRING, id);
        data.set(DungeonKeys.RUN, PersistentDataType.INTEGER, run.id);
        if (elite) {
            data.set(DungeonKeys.ELITE, PersistentDataType.BOOLEAN, true);
        }
        if (!reward) {
            data.set(DungeonKeys.NO_REWARD, PersistentDataType.BOOLEAN, true);
        }
    }

    /** "[가시·흡혈] 방패병" with the prefix in yellow, or the plain name. */
    private static Component name(String label, Set<MobAffix> affixes) {
        Component name = Component.text(label, NamedTextColor.RED);
        if (affixes.isEmpty()) {
            return name;
        }
        StringJoiner prefix = new StringJoiner("·", "[", "] ");
        affixes.forEach(affix -> prefix.add(affix.label));
        return Component.text(prefix.toString(), NamedTextColor.YELLOW).append(name);
    }

    /** Switches off what the vanilla mob would do on its own that has no place here. */
    private static void vanillaQuirks(LivingEntity mob) {
        if (mob instanceof Ageable ageable) {
            ageable.setAdult();
        }
        if (mob instanceof Zombie zombie) {
            zombie.setShouldBurnInDay(false);
        }
        if (mob instanceof AbstractSkeleton skeleton) {
            skeleton.setShouldBurnInDay(false);
        }
        if (mob instanceof Hoglin hoglin) {
            hoglin.setImmuneToZombification(true);
            hoglin.setIsAbleToBeHunted(false);
        }
        if (mob instanceof PiglinAbstract piglin) {
            piglin.setImmuneToZombification(true);
        }
        if (mob instanceof Raider raider) {
            // No patrol captain, so no bad omen; never part of a raid.
            raider.setPatrolLeader(false);
            raider.setCanJoinRaid(false);
        }
        if (mob instanceof Creeper creeper) {
            creeper.setMaxFuseTicks(MobModule.CREEPER_FUSE_TICKS);
        }
    }

    /** The table's equipment, one armor tier up per zone passed; nothing ever drops. A caller's type keeps its own. */
    private static void equip(Mob mob, @Nullable MobKind kind, int steps) {
        EntityEquipment equipment = mob.getEquipment();
        if (kind != null) {
            equipment.clear();
            MobKind.Gear gear = kind.gear;
            set(equipment, EquipmentSlot.HAND, gear.hand());
            set(equipment, EquipmentSlot.OFF_HAND, gear.offHand());
            set(equipment, EquipmentSlot.HEAD, gear.helmet(steps));
            set(equipment, EquipmentSlot.CHEST, gear.chest(steps));
        }
        for (EquipmentSlot slot : GEAR_SLOTS) {
            equipment.setDropChance(slot, 0);
        }
    }

    private static void set(EntityEquipment equipment, EquipmentSlot slot, @Nullable Material item) {
        if (item != null) {
            equipment.setItem(slot, new ItemStack(item));
        }
    }

    private static void setBase(LivingEntity mob, Attribute attribute, double value) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    private static void multiplyBase(LivingEntity mob, Attribute attribute, double factor) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(instance.getBaseValue() * factor);
        }
    }

    static @Nullable EntityType entityType(Class<? extends Mob> type) {
        for (EntityType entityType : EntityType.values()) {
            if (type.equals(entityType.getEntityClass())) {
                return entityType;
            }
        }
        return null;
    }

    // ---- the elite glow -----------------------------------------------------------------

    /** The scoreboards the party looks at: glow colour comes from the viewer's team list. */
    private Set<Scoreboard> boards(DungeonRun run) {
        Set<Scoreboard> boards = new HashSet<>();
        boards.add(Bukkit.getScoreboardManager().getMainScoreboard());
        for (Player player : api.players(run)) {
            boards.add(player.getScoreboard());
        }
        return boards;
    }

    private void markElite(MobData data) {
        data.entity.setGlowing(true);
        for (Scoreboard board : boards(data.run)) {
            Team team = board.getTeam(ELITE_TEAM);
            if (team == null) {
                team = board.registerNewTeam(ELITE_TEAM);
                team.color(NamedTextColor.YELLOW);
            }
            team.addEntry(data.entity.getUniqueId().toString());
        }
    }

    /** Takes a dead or removed elite out of the glow team again. */
    void unmarkElite(MobData data) {
        if (!data.elite) {
            return;
        }
        String entry = data.entity.getUniqueId().toString();
        for (Scoreboard board : boards(data.run)) {
            Team team = board.getTeam(ELITE_TEAM);
            if (team != null) {
                team.removeEntry(entry);
            }
        }
    }
}
