package moe.mchdf.util.dungeon;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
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
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.Bogged;
import org.bukkit.entity.Illusioner;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Spider;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Random;
import java.util.UUID;

/**
 * What the dungeon's mobs do beyond their vanilla selves. Timed abilities (charge, heal, stalk, aura, roar,
 * the affix pulses) are driven by the module's mob tick; moving away from players is a Paper goal, so it
 * properly takes the legs away from the vanilla attack goals while it runs.
 */
final class MobBrains {

    /** How often the module calls {@link #tick}, in ticks. */
    static final int STEP = 2;
    /** How far above the floor a spider may get against a wall, and the fall it is given past that. */
    private static final double CLIMB_ALLOWED = 1.3;
    private static final double CLIMB_PUSH = -0.35;

    static final int FIRST_CHARGE_DELAY = 60;
    private static final double CHARGE_MIN_RANGE = 3;
    private static final double CHARGE_MAX_RANGE = 12;
    private static final int CHARGE_WINDUP = 20;
    private static final int CHARGE_RUN = 30;
    private static final int CHARGE_STUN = 40;
    private static final int CHARGE_COOLDOWN = 120;
    private static final double CHARGE_SPEED = 0.85;
    private static final double CHARGE_DAMAGE = 1.5;

    private static final int HEAL_PERIOD = 100;
    private static final double HEAL_RANGE = 8;
    private static final double HEAL_SHARE = 0.25;
    /** A stalk is announced this long before it lands. */
    private static final int STALK_WARNING = 10;
    private static final int ROAR_PERIOD = 160;
    private static final double ROAR_RANGE = 4;
    private static final int RISE_PERIOD = 40;
    static final double AURA_RANGE = 5;
    private static final int PULSE = 10;

    private static final double KEEP_DISTANCE_RANGE = 3;
    private static final double FLEE_RANGE = 6;
    private static final int SHOTS_BEFORE_MOVE = 2;

    private static final NamespacedKey FREEZE = new NamespacedKey("mcutil", "dungeon_mob_freeze");
    private static final NamespacedKey RETREAT = new NamespacedKey("mcutil", "dungeon_mob_retreat");
    private static final NamespacedKey RECOVER = new NamespacedKey("mcutil", "dungeon_mob_recover");
    /**
     * The pause after a mob's attack. Vanilla melee mobs hit once a second; with the pause they hit about every
     * 1.4 seconds. Ranged mobs wait this much longer between shots. Bosses keep their own pace.
     */
    static final int MELEE_RECOVER_TICKS = 28;
    static final int RANGED_RECOVER_TICKS = 12;
    /** An archer is held this long before its interval ends: goals only change every other tick. */
    private static final int BOW_HOLD_LEAD = 4;
    private static final Particle.DustOptions PURPLE = new Particle.DustOptions(Color.fromRGB(0xA040E0), 1.1f);

    private final MobModule module;
    private final DungeonApi api;

    MobBrains(MobModule module) {
        this.module = module;
        this.api = module.api;
    }

    /** Ticks between two uses of the kind's timed ability, or a very long time for a kind without one. */
    static int abilityPeriod(MobData data) {
        if (data.has(MobKind.Trait.HEALER)) {
            return HEAL_PERIOD;
        }
        if (data.has(MobKind.Trait.STALK)) {
            return data.kind.stalkPeriod();
        }
        if (data.has(MobKind.Trait.ROAR)) {
            return ROAR_PERIOD;
        }
        return data.has(MobKind.Trait.RISE) ? RISE_PERIOD : Integer.MAX_VALUE / 2;
    }

    /** Gives a freshly spawned mob the goals of its kind, and every one the pause after its attacks. */
    void attach(MobData data) {
        if (!(data.entity instanceof Mob mob)) {
            return;
        }
        if (data.has(MobKind.Trait.KEEP_DISTANCE) || data.has(MobKind.Trait.REPOSITION) || data.has(MobKind.Trait.HEALER)) {
            Bukkit.getMobGoals().addGoal(mob, 1, new Retreat(mob, data));
        }
        if (!mob.getPersistentDataContainer().has(DungeonKeys.BOSS)) {
            Bukkit.getMobGoals().addGoal(mob, 0, new Recover(mob, data));
        }
    }

    /**
     * Starts the pause after a shot. A vanilla bow goal forgets how long it has to wait when it stops, and
     * draws at once when it starts again: holding an archer right after its shot would make it shoot faster.
     * So it keeps its vanilla interval, moving about as usual, and is held just before it would draw again.
     */
    static void recoverFromShot(MobData data) {
        int now = Bukkit.getCurrentTick();
        int interval = bowInterval(data.entity);
        data.recoverFrom = now + Math.max(0, interval - BOW_HOLD_LEAD);
        data.recoverUntil = now + interval + RANGED_RECOVER_TICKS;
    }

    /** Ticks a vanilla archer waits after a shot before it draws again (normal difficulty), 0 for other mobs. */
    private static int bowInterval(LivingEntity entity) {
        return switch (entity) {
            case Bogged ignored -> 70;
            case AbstractSkeleton ignored -> 40;
            case Illusioner ignored -> 20;
            default -> 0;
        };
    }

    // ---- the mob tick -------------------------------------------------------------------

    void tick(MobData data, int now) {
        if (!(data.entity instanceof Mob mob) || !data.alive() || data.room.origin == null) {
            return;
        }
        if (data.frozen && data.chargePhase == 0 && now >= data.stunnedUntil) {
            freeze(mob, data, false);
        }
        if (!mob.hasAI() || !mob.isAware()) {
            // A relic holds it: no ability comes of its own will.
            return;
        }
        keepOffWalls(mob);
        if (data.has(MobKind.Trait.CHARGE)) {
            charge(mob, data, now);
        }
        if (data.shieldDownUntil != 0 && now >= data.shieldDownUntil) {
            data.shieldDownUntil = 0;
            mob.getEquipment().setItem(EquipmentSlot.OFF_HAND, new ItemStack(Material.SHIELD));
        }
        if (data.has(MobKind.Trait.HEALER)) {
            heal(mob, data, now);
        } else if (data.has(MobKind.Trait.STALK)) {
            stalk(mob, data, now);
        } else if (data.has(MobKind.Trait.ROAR)) {
            roar(mob, data, now);
        } else if (data.has(MobKind.Trait.RISE)) {
            rise(mob, data, now);
        }
        if (data.affixes.contains(MobAffix.SHIELD) && now >= data.nextShield) {
            data.nextShield = now + MobAffix.SHIELD_PERIOD;
            mob.setAbsorptionAmount(MobAffix.SHIELD_AMOUNT);
            mob.getWorld().spawnParticle(Particle.ENCHANTED_HIT, mob.getLocation().add(0, mob.getHeight() / 2, 0), 12,
                    0.4, 0.5, 0.4, 0.05);
        }
        if (now >= data.nextPulse) {
            data.nextPulse = now + PULSE;
            pulse(mob, data, now);
        }
    }

    /**
     * A spider stays on the floor: up a wall it can only be reached with a ranged weapon. The game gives a
     * spider pressed against a wall an upward speed every tick and has no switch for it, so one that is
     * climbing with nothing under it within {@link #CLIMB_ALLOWED} blocks is pushed back down here. A step
     * or a jump of a block still works.
     */
    private static void keepOffWalls(Mob mob) {
        if (!(mob instanceof Spider) || !mob.isClimbing() || mob.isOnGround()) {
            return;
        }
        Location feet = mob.getLocation().add(0, 0.1, 0);
        if (mob.getWorld().rayTraceBlocks(feet, new Vector(0, -1, 0), CLIMB_ALLOWED, FluidCollisionMode.NEVER, true) == null) {
            mob.setVelocity(mob.getVelocity().setY(CLIMB_PUSH));
        }
    }

    /** The particles that show what a mob is. */
    private void pulse(Mob mob, MobData data, int now) {
        World world = mob.getWorld();
        Location feet = mob.getLocation();
        if (data.has(MobKind.Trait.AURA)) {
            DisplayFx.pulse(feet, AURA_RANGE, Material.PURPLE_STAINED_GLASS, PURPLE.getColor());
        }
        if (now < data.stunnedUntil) {
            world.spawnParticle(Particle.CRIT, feet.clone().add(0, mob.getHeight() + 0.3, 0), 6, 0.3, 0.1, 0.3, 0.02);
        }
        if (data.affixes.contains(MobAffix.SWIFT)) {
            world.spawnParticle(Particle.CLOUD, feet, 2, 0.2, 0.02, 0.2, 0.01);
        }
        if (data.affixes.contains(MobAffix.FROST)) {
            world.spawnParticle(Particle.SNOWFLAKE, feet.clone().add(0, mob.getHeight() / 2, 0), 3, 0.4, 0.5, 0.4, 0.01);
        }
        if (data.affixes.contains(MobAffix.FLAME)) {
            world.spawnParticle(Particle.SMALL_FLAME, feet.clone().add(0, mob.getHeight() / 2, 0), 2, 0.3, 0.4, 0.3, 0.01);
        }
    }

    // ---- charge -------------------------------------------------------------------------

    private void charge(Mob mob, MobData data, int now) {
        World world = mob.getWorld();
        switch (data.chargePhase) {
            case 0 -> {
                if (now < data.nextCharge || now < data.stunnedUntil) {
                    return;
                }
                Player target = module.nearest(data.run, data.room, mob.getLocation(), CHARGE_MAX_RANGE);
                if (target == null || !mob.hasLineOfSight(target)
                        || target.getLocation().distanceSquared(mob.getLocation()) < CHARGE_MIN_RANGE * CHARGE_MIN_RANGE) {
                    data.nextCharge = now + 10;
                    return;
                }
                data.chargePhase = 1;
                data.chargeTick = now;
                data.aim = target.getUniqueId();
                freeze(mob, data, true);
                world.playSound(mob.getLocation(), Sound.ENTITY_HOGLIN_ANGRY, 1.2f, 0.7f);
            }
            case 1 -> {
                Player target = fighter(data, data.aim);
                if (target == null) {
                    endCharge(mob, data, now, 40);
                    return;
                }
                mob.lookAt(target);
                world.spawnParticle(Particle.POOF, mob.getLocation(), 3, 0.4, 0.05, 0.4, 0.02);
                if (now - data.chargeTick >= CHARGE_WINDUP) {
                    Vector direction = target.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
                    if (direction.lengthSquared() < 0.01) {
                        endCharge(mob, data, now, 40);
                        return;
                    }
                    data.chargeDir = direction.normalize();
                    data.chargePhase = 2;
                    data.chargeTick = now;
                    data.chargeHit.clear();
                }
            }
            default -> {
                Vector direction = data.chargeDir;
                if (direction == null || now - data.chargeTick >= CHARGE_RUN) {
                    endCharge(mob, data, now, CHARGE_COOLDOWN);
                    return;
                }
                Location chest = mob.getLocation().add(0, 0.6, 0);
                if (world.rayTraceBlocks(chest, direction, mob.getWidth() / 2 + 0.8, FluidCollisionMode.NEVER, true) != null) {
                    // Ran into a wall: it stands dazed, and its hits do nothing until it has recovered.
                    data.chargePhase = 0;
                    data.stunnedUntil = now + CHARGE_STUN;
                    data.nextCharge = data.stunnedUntil + CHARGE_COOLDOWN;
                    mob.setVelocity(new Vector());
                    world.playSound(mob.getLocation(), Sound.ENTITY_RAVAGER_STUNNED, 1f, 1f);
                    world.spawnParticle(Particle.CRIT, chest, 20, 0.5, 0.5, 0.5, 0.2);
                    DisplayFx.debris(mob.getLocation(), 1.5, Material.COBBLESTONE, 8);
                    return;
                }
                mob.setVelocity(direction.clone().multiply(CHARGE_SPEED).setY(mob.getVelocity().getY()));
                world.spawnParticle(Particle.POOF, mob.getLocation(), 2, 0.3, 0.05, 0.3, 0.01);
                for (Player player : module.fighters(data.run, data.room)) {
                    if (!data.chargeHit.contains(player.getUniqueId())
                            && mob.getBoundingBox().clone().expand(0.4).overlaps(player.getBoundingBox())) {
                        data.chargeHit.add(player.getUniqueId());
                        module.hurt(player, data.attack * CHARGE_DAMAGE, mob, false);
                        player.setVelocity(direction.clone().multiply(0.9).setY(0.4));
                    }
                }
            }
        }
    }

    private void endCharge(Mob mob, MobData data, int now, int cooldown) {
        data.chargePhase = 0;
        data.chargeDir = null;
        data.nextCharge = now + cooldown;
        freeze(mob, data, false);
    }

    /** Takes the mob's legs away (or gives them back) with a speed modifier of -100%. */
    private static void freeze(Mob mob, MobData data, boolean on) {
        AttributeInstance speed = mob.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(FREEZE);
            if (on) {
                speed.addModifier(new AttributeModifier(FREEZE, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
        }
        if (on) {
            mob.getPathfinder().stopPathfinding();
        }
        data.frozen = on;
    }

    // ---- timed abilities ----------------------------------------------------------------

    /** Every 5 seconds: the ally within 8 blocks with the lowest share of its health gets a quarter back. */
    private void heal(Mob mob, MobData data, int now) {
        if (now < data.nextAbility) {
            return;
        }
        data.nextAbility = now + HEAL_PERIOD;
        LivingEntity best = null;
        double lowest = 1;
        for (LivingEntity other : data.room.mobs) {
            if (other == mob || !other.isValid() || other.isDead() || module.data(other) == null
                    || other.getLocation().distanceSquared(mob.getLocation()) > HEAL_RANGE * HEAL_RANGE) {
                continue;
            }
            double share = other.getHealth() / api.maxHealth(other);
            if (share < lowest) {
                lowest = share;
                best = other;
            }
        }
        if (best == null) {
            return;
        }
        double max = api.maxHealth(best);
        best.setHealth(Math.min(max, best.getHealth() + max * HEAL_SHARE));
        World world = mob.getWorld();
        Location from = mob.getLocation().add(0, mob.getHeight() * 0.7, 0);
        Vector line = best.getLocation().add(0, best.getHeight() / 2, 0).toVector().subtract(from.toVector());
        Location to = from.clone().add(line);
        DisplayFx.beam(from, to, Material.LIME_STAINED_GLASS, Color.fromRGB(0x50C850), 0.12f, 5);
        world.spawnParticle(Particle.HAPPY_VILLAGER, to, 6, 0.3, 0.4, 0.3, 0);
        world.playSound(best.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
    }

    /** Teleports behind a player, with an enderman's scream at that player half a second earlier. */
    private void stalk(Mob mob, MobData data, int now) {
        if (data.aim == null) {
            if (now < data.nextAbility - STALK_WARNING) {
                return;
            }
            Player target = module.nearest(data.run, data.room, mob.getLocation(), 64);
            if (target == null || mob.isInsideVehicle()) {
                data.nextAbility = now + 20;
                return;
            }
            data.aim = target.getUniqueId();
            data.nextAbility = now + STALK_WARNING;
            target.getWorld().playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_SCREAM, 0.8f, 1.3f);
            return;
        }
        if (now < data.nextAbility) {
            return;
        }
        Player target = fighter(data, data.aim);
        data.aim = null;
        data.nextAbility = now + abilityPeriod(data);
        if (target == null || mob.isInsideVehicle()) {
            return;
        }
        Vector facing = target.getLocation().getDirection().setY(0);
        if (facing.lengthSquared() > 0.001) {
            facing.normalize();
        }
        for (double back : new double[]{1.5, 1.0, 0.5}) {
            Location spot = target.getLocation().subtract(facing.clone().multiply(back));
            if (!module.standable(data.room, spot)) {
                continue;
            }
            spot.setDirection(target.getLocation().toVector().subtract(spot.toVector()));
            World world = mob.getWorld();
            world.spawnParticle(Particle.PORTAL, mob.getLocation().add(0, 1, 0), 24, 0.3, 0.8, 0.3, 0.2);
            module.teleport(mob, spot);
            world.spawnParticle(Particle.PORTAL, spot.clone().add(0, 1, 0), 24, 0.3, 0.8, 0.3, 0.2);
            world.playSound(spot, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
            mob.setTarget(target);
            return;
        }
    }

    /** Every 8 seconds, if a player stands close: a roar that throws everyone near it back. */
    private void roar(Mob mob, MobData data, int now) {
        if (now < data.nextAbility || data.chargePhase != 0 || now < data.stunnedUntil) {
            return;
        }
        boolean any = false;
        for (Player player : module.fighters(data.run, data.room)) {
            Vector away = player.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
            if (away.lengthSquared() > ROAR_RANGE * ROAR_RANGE) {
                continue;
            }
            any = true;
            if (away.lengthSquared() < 0.01) {
                away = new Vector(1, 0, 0);
            }
            player.setVelocity(away.normalize().multiply(1.2).setY(0.45));
        }
        if (!any) {
            data.nextAbility = now + 20;
            return;
        }
        data.nextAbility = now + ROAR_PERIOD;
        mob.getWorld().playSound(mob.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.3f, 1f);
        mob.getWorld().spawnParticle(Particle.POOF, mob.getLocation().add(0, 1, 0), 30, 1.5, 0.4, 1.5, 0.1);
        DisplayFx.shockwave(mob.getLocation(), ROAR_RANGE, Material.WHITE_STAINED_GLASS, Color.WHITE);
    }

    /** Below half health: up into the air every 2 seconds. */
    private void rise(Mob mob, MobData data, int now) {
        if (now < data.nextAbility) {
            return;
        }
        data.nextAbility = now + RISE_PERIOD;
        if (mob.getHealth() < api.maxHealth(mob) * 0.5) {
            mob.setVelocity(mob.getVelocity().setY(0.9));
            mob.getWorld().spawnParticle(Particle.FLAME, mob.getLocation(), 12, 0.3, 0.1, 0.3, 0.05);
            DisplayFx.burst(mob.getLocation().add(0, 0.3, 0), Material.BLAZE_POWDER, 4, 1, 0.5f);
        }
    }

    /** The player with this id, if still fighting in the mob's room. */
    private @Nullable Player fighter(MobData data, @Nullable UUID id) {
        if (id == null) {
            return null;
        }
        for (Player player : module.fighters(data.run, data.room)) {
            if (player.getUniqueId().equals(id)) {
                return player;
            }
        }
        return null;
    }

    // ---- moving away --------------------------------------------------------------------

    /**
     * The pause after an attack, which slows the mobs' vanilla attacks down: while {@link MobData#recoverUntil}
     * has not passed this goal holds the mob's legs (it still looks at its target), so its melee or ranged attack goal stops. A melee
     * goal attacks at once when it starts again, so a pause of {@link #MELEE_RECOVER_TICKS} after a hit sets
     * the time between hits; a ranged one starts its interval again after it. A bow goal forgets its interval
     * when it stops, so an archer is only held once that has passed ({@link #recoverFromShot}).
     */
    private static final class Recover implements Goal<Mob> {
        private final GoalKey<Mob> key = GoalKey.of(Mob.class, RECOVER);
        private final Mob mob;
        private final MobData data;

        Recover(Mob mob, MobData data) {
            this.mob = mob;
            this.data = data;
        }

        @Override
        public boolean shouldActivate() {
            int now = Bukkit.getCurrentTick();
            return data.alive() && now >= data.recoverFrom && now < data.recoverUntil;
        }

        @Override
        public boolean shouldStayActive() {
            return shouldActivate();
        }

        @Override
        public void start() {
            mob.getPathfinder().stopPathfinding();
        }

        @Override
        public GoalKey<Mob> getKey() {
            return key;
        }

        @Override
        public EnumSet<GoalType> getTypes() {
            return EnumSet.of(GoalType.MOVE);
        }
    }

    /**
     * Walks away from the players: an archer when one comes within 3 blocks, a healer within 6, a bogged
     * after every second arrow. While it runs the vanilla attack goals have no legs, so the mob does not
     * shoot on the way.
     */
    private final class Retreat implements Goal<Mob> {
        private final GoalKey<Mob> key = GoalKey.of(Mob.class, RETREAT);
        private final Mob mob;
        private final MobData data;
        private @Nullable Location destination;
        private int nextCheck;
        private int until;

        Retreat(Mob mob, MobData data) {
            this.mob = mob;
            this.data = data;
        }

        @Override
        public boolean shouldActivate() {
            int now = Bukkit.getCurrentTick();
            if (now < nextCheck || !data.alive() || data.room.origin == null) {
                return false;
            }
            nextCheck = now + 5;
            if (data.has(MobKind.Trait.REPOSITION)) {
                if (data.shots < SHOTS_BEFORE_MOVE) {
                    return false;
                }
            } else if (module.nearest(data.run, data.room, mob.getLocation(),
                    data.has(MobKind.Trait.HEALER) ? FLEE_RANGE : KEEP_DISTANCE_RANGE) == null) {
                return false;
            }
            destination = destination();
            return destination != null;
        }

        /** The spot farthest from every player among a few random ones 4 to 8 blocks away, inside the room. */
        private @Nullable Location destination() {
            Random random = api.random();
            Location origin = data.room.origin;
            Location here = mob.getLocation();
            Location best = null;
            double bestScore = -1;
            for (int i = 0; i < 8; i++) {
                double angle = random.nextDouble() * Math.PI * 2;
                double distance = 4 + random.nextDouble() * 4;
                Location spot = here.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
                spot.setX(Math.clamp(spot.getX(), origin.getX() + 2.5, origin.getX() + Room.SIZE - 2.5));
                spot.setZ(Math.clamp(spot.getZ(), origin.getZ() + 2.5, origin.getZ() + Room.SIZE - 2.5));
                if (!module.standable(data.room, spot)) {
                    continue;
                }
                Player near = module.nearest(data.run, data.room, spot, 64);
                double score = near == null ? 0 : near.getLocation().distanceSquared(spot);
                if (score > bestScore) {
                    bestScore = score;
                    best = spot;
                }
            }
            return best;
        }

        @Override
        public void start() {
            until = Bukkit.getCurrentTick() + 50;
            if (destination != null) {
                // Walking pace: a faster retreat read as a sudden jerk rather than as backing away.
                mob.getPathfinder().moveTo(destination, 1.0);
            }
        }

        @Override
        public boolean shouldStayActive() {
            return Bukkit.getCurrentTick() < until && data.alive() && mob.getPathfinder().hasPath();
        }

        @Override
        public void stop() {
            data.shots = 0;
            // Walking off stopped the bow goal, which forgot its interval: wait out the rest of it here.
            data.recoverFrom = 0;
            destination = null;
            nextCheck = Bukkit.getCurrentTick() + 20;
        }

        @Override
        public GoalKey<Mob> getKey() {
            return key;
        }

        @Override
        public EnumSet<GoalType> getTypes() {
            return EnumSet.of(GoalType.MOVE);
        }
    }
}
