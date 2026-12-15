package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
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
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What the power-ups do in a fight: the hit, hurt and kill effects, the weapon-specific moves, the dash and
 * the shield. Flat and percentage changes are not here; they sit in {@link Stats} (see {@link PowerModule}).
 *
 * Every extra hit goes through {@link #extraDamage}, which uses {@link DungeonApi#damage}: the core runs no
 * hit hooks for it, so nothing here can feed itself. Kill effects mark their victims with how deep in a
 * chain they are, which is how the one-step (two with 연쇄 반응) limit holds.
 */
final class PowerEffects {

    // ---- caps -------------------------------------------------------------------------------
    static final double LIFESTEAL_CAP = 0.15;
    static final double LIFESTEAL_CAP_BLOOD_STORM = 0.20;
    /** Health per second lifesteal and soul harvest may restore together. */
    static final double HEAL_PER_SECOND = 2;
    static final double ABSORPTION_CAP = 8;
    /** Mobs one kill effect (or any other area effect here) hits at once, nearest first. */
    static final int MAX_TARGETS = 8;
    /** Poison clouds one player can have in the air; a kill beyond that leaves none. */
    static final int MAX_CLOUDS = 6;

    // ---- kill effects -----------------------------------------------------------------------
    static final double EXPLOSION_BASE = 0.50;
    static final double EXPLOSION_PER_STACK = 0.25;
    static final double EXPLOSION_RADIUS = 3;
    static final double EXPLOSION_RADIUS_PER_STACK = 0.5;
    static final double CLOUD_RADIUS = 2.5;
    static final double CLOUD_RADIUS_POISON_BOMB = 1.5;
    static final double CLOUD_DAMAGE_PER_SECOND = 0.15;
    static final double LIGHTNING_CHANCE = 0.25;
    static final double LIGHTNING_DAMAGE = 0.60;
    static final int LIGHTNING_TARGETS = 3;
    static final double LIGHTNING_RANGE = 8;

    // ---- moves ------------------------------------------------------------------------------
    static final int DOUBLE_SNEAK_TICKS = 6;
    /** Horizontal launch speed of the dash; with the small hop it carries about six blocks. */
    static final double DASH_SPEED = 0.95;
    static final double DASH_HOP = 0.25;
    static final int DASH_INVULNERABLE_TICKS = 8;
    static final double GALE_DAMAGE = 0.50;
    static final double GALE_REACH = 1.6;
    static final double WAVE_LENGTH = 7;
    static final double WAVE_WIDTH = 1.2;
    static final double WAVE_DAMAGE = 0.60;
    static final int WAVE_COOLDOWN_TICKS = 30;
    static final double SLAM_RADIUS = 3;
    static final double SLAM_DAMAGE = 0.80;
    static final double SLAM_LIFT = 0.45;
    static final int SLAM_COOLDOWN_TICKS = 100;
    static final float SLAM_FALL_DISTANCE = 1;
    static final double SPLIT_ANGLE_DEGREES = 8;
    static final double SPLIT_SIDE_DAMAGE = 0.50;
    static final int SPLIT_ARROW_LIFE_TICKS = 100;
    static final double TIDAL_RADIUS = 2.5;
    static final double TIDAL_DAMAGE = 0.50;
    static final int TIDAL_SLOW_TICKS = 40;
    static final double BURST_RADIUS = 2.5;
    static final double BURST_BASE = 0.35;
    static final double BURST_PER_STACK = 0.20;
    static final double THORN_ARMOR_BONUS = 0.40;
    static final int CLIFF_EDGE_TICKS = 200;

    // ---- 마력 사격 ------------------------------------------------------------------------------
    static final double ARCANE_BLAST_RADIUS = 2.5;
    static final double ARCANE_BLAST_DAMAGE = 0.40;
    static final double ARCANE_FROST_DAMAGE = 0.20;
    static final int ARCANE_FROST_TICKS = 60;
    static final int ARCANE_FROST_AMPLIFIER = 2;
    static final double ARCANE_SPARK_RANGE = 6;
    static final int ARCANE_SPARK_TARGETS = 2;
    static final double ARCANE_SPARK_DAMAGE = 0.50;
    static final int ARCANE_BLEED_SECONDS = 3;
    static final double ARCANE_BLEED_PER_SECOND = 0.15;
    static final int ARCANE_MARK_TICKS = 80;
    static final double ARCANE_MARK_DAMAGE = 0.20;

    /** The custom effects of 마력 사격, one rolled per proc. */
    enum Arcane { BLAST, FROST, SPARK, BLEED, MARK }

    /** On a mob hit by this module's extra damage: 0 for a direct effect, n for the nth step of a kill chain. */
    private static final NamespacedKey CHAIN = new NamespacedKey("mcutil", "power_chain");
    /** On a side arrow of 분열 화살. */
    private static final NamespacedKey SPLIT = new NamespacedKey("mcutil", "power_split");
    private static final NamespacedKey SHIELD_MODIFIER = new NamespacedKey("mcutil", "power_shield");

    private final PowerModule module;
    private final DungeonApi api;
    private final Set<BukkitRunnable> clouds = new HashSet<>();
    /** Mobs under 마력 사격's weak-spot mark: the server tick the mark wears off. */
    private final Map<UUID, Integer> marks = new HashMap<>();

    PowerEffects(PowerModule module, DungeonApi api) {
        this.module = module;
        this.api = api;
    }

    // ---- numbers by stacks --------------------------------------------------------------------

    static int dashCooldownTicks(int stacks, boolean gale) {
        return ((stacks >= 2 ? 4 : 6) - (gale ? 2 : 0)) * 20;
    }

    static double explosionFraction(int stacks) {
        return EXPLOSION_BASE + EXPLOSION_PER_STACK * (stacks - 1);
    }

    static double burstFraction(int stacks) {
        return BURST_BASE + BURST_PER_STACK * (stacks - 1);
    }

    static int cloudSeconds(int stacks) {
        return stacks >= 2 ? 5 : 3;
    }

    /** The share of dealt damage that comes back as health, after its cap. */
    static double lifestealFraction(PowerState ps, boolean berserk) {
        double fraction = Math.min(LIFESTEAL_CAP, PowerType.LIFESTEAL_FRACTION * ps.count(PowerType.LIFESTEAL));
        if (berserk && ps.combos.contains(PowerCombo.BLOOD_STORM)) {
            fraction = Math.min(LIFESTEAL_CAP_BLOOD_STORM, fraction * 2);
        }
        return fraction;
    }

    // ---- hits ---------------------------------------------------------------------------------

    /** The conditional factors of the damage formula and the critical roll. */
    void onHit(DungeonModule.Hit hit, PowerState ps) {
        LivingEntity victim = hit.victim;
        boolean boss = api.isBoss(victim);
        int hunter = ps.count(PowerType.GIANT_HUNTER);
        if (hunter > 0 && (boss || api.isElite(victim))) {
            hit.damage *= 1 + PowerType.GIANT_DAMAGE * hunter;
        }
        int executioner = ps.count(PowerType.EXECUTIONER);
        if (executioner > 0) {
            if (Services.healthFraction(victim) <= PowerType.EXECUTE_THRESHOLD) {
                hit.damage *= 1 + PowerType.EXECUTE_DAMAGE * executioner * (boss ? 0.5 : 1);
            }
        }
        if (hit.projectile != null) {
            PersistentDataContainer data = hit.projectile.getPersistentDataContainer();
            if (data.has(SPLIT, PersistentDataType.BOOLEAN)) {
                hit.damage *= SPLIT_SIDE_DAMAGE;
            }
        }
        if (marked(victim)) {
            // The mark is on the mob, so every member's hit counts it, whatever they hold.
            hit.damage *= 1 + ARCANE_MARK_DAMAGE;
            victim.getWorld().spawnParticle(Particle.ENCHANTED_HIT, victim.getLocation().add(0, victim.getHeight() * 0.6, 0),
                    8, 0.3, 0.3, 0.3, 0.05);
        }
        int critical = ps.count(PowerType.CRITICAL);
        if (critical > 0 && !hit.critical && api.random().nextDouble() < PowerType.CRIT_CHANCE * critical) {
            hit.critical = true;
            hit.damage *= PowerType.CRIT_FACTOR;
            victim.getWorld().spawnParticle(Particle.DUST, victim.getLocation().add(0, victim.getHeight() * 0.6, 0),
                    12, 0.3, 0.3, 0.3, 0, new Particle.DustOptions(Color.RED, 1.2f));
        }
    }

    /** Lifesteal, the echo and the axe's shockwave. */
    void afterHit(DungeonModule.Hit hit, PowerState ps) {
        Player attacker = hit.attacker;
        LivingEntity victim = hit.victim;
        DungeonRun run = hit.run;
        int now = Bukkit.getCurrentTick();
        if (ps.has(PowerType.LIFESTEAL) && hit.damage > 0) {
            module.limitedHeal(attacker, ps, hit.damage * lifestealFraction(ps, ps.berserkLevel > 0));
        }
        int echo = ps.count(PowerType.ECHO);
        if (echo > 0 && hit.damage > 0 && api.random().nextDouble() < PowerType.ECHO_CHANCE * echo) {
            double amount = hit.damage * PowerType.ECHO_FRACTION;
            later(PowerType.ECHO_DELAY_TICKS, attacker, run, () -> {
                if (alive(victim)) {
                    victim.getWorld().spawnParticle(Particle.ENCHANTED_HIT,
                            victim.getLocation().add(0, victim.getHeight() * 0.6, 0), 10, 0.3, 0.3, 0.3, 0.1);
                    victim.getWorld().playSound(victim.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.6f);
                    extraDamage(attacker, victim, amount, 0);
                }
            });
        }
        int arcane = ps.count(PowerType.ARCANE_SHOT);
        if (arcane > 0 && !hit.melee() && hit.damage > 0
                && api.random().nextDouble() < PowerType.ARCANE_CHANCE * arcane) {
            Arcane kind = Arcane.values()[api.random().nextInt(Arcane.values().length)];
            later(1, attacker, run, () -> arcane(attacker, run, victim, kind));
        }
        int burst = ps.count(PowerType.RESONANT_BURST);
        if (burst > 0 && hit.damage > 0 && hit.projectile != null && "echo".equals(
                hit.projectile.getPersistentDataContainer().get(DungeonKeys.RESONANCE, PersistentDataType.STRING))) {
            Location at = victim.getLocation();
            later(1, attacker, run, () -> resonantBurst(attacker, run, victim, at, burst));
        }
        if (hit.melee() && ps.has(PowerType.AXE_SLAM) && "axe".equals(module.family(attacker))
                && attacker.getFallDistance() > SLAM_FALL_DISTANCE && now >= ps.slamReady) {
            ps.slamReady = now + SLAM_COOLDOWN_TICKS;
            Location center = victim.getLocation();
            later(1, attacker, run, () -> slam(attacker, run, center));
        }
    }

    /** One proc of 마력 사격 on the mob the projectile hit, a tick after the hit. */
    private void arcane(Player attacker, DungeonRun run, LivingEntity victim, Arcane kind) {
        if (!alive(victim)) {
            // The shot killed it: only the blast still has something to do.
            if (kind != Arcane.BLAST) {
                return;
            }
        }
        World world = victim.getWorld();
        Location feet = victim.getLocation();
        Location chest = feet.clone().add(0, victim.getHeight() * 0.6, 0);
        double power = api.weaponPower(attacker);
        switch (kind) {
            case BLAST -> {
                DisplayFx.shockwave(feet, ARCANE_BLAST_RADIUS, Material.MAGMA_BLOCK, Color.ORANGE);
                world.spawnParticle(Particle.EXPLOSION, chest, 1, 0, 0, 0, 0);
                world.playSound(feet, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.4f);
                for (LivingEntity mob : mobsNear(run, feet, ARCANE_BLAST_RADIUS, MAX_TARGETS)) {
                    if (!mob.equals(victim)) {
                        extraDamage(attacker, mob, power * ARCANE_BLAST_DAMAGE, 0);
                    }
                }
            }
            case FROST -> {
                DisplayFx.burst(chest, Material.ICE, 6, 0.8, 0.35f);
                world.spawnParticle(Particle.SNOWFLAKE, chest, 20, 0.4, 0.5, 0.4, 0.02);
                world.playSound(feet, Sound.BLOCK_GLASS_BREAK, 0.8f, 1.6f);
                extraDamage(attacker, victim, power * ARCANE_FROST_DAMAGE, 0);
                if (alive(victim)) {
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ARCANE_FROST_TICKS,
                            ARCANE_FROST_AMPLIFIER));
                }
            }
            case SPARK -> {
                world.playSound(feet, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.5f, 1.8f);
                world.spawnParticle(Particle.ELECTRIC_SPARK, chest, 15, 0.3, 0.4, 0.3, 0.1);
                int jumps = 0;
                for (LivingEntity mob : mobsNear(run, feet, ARCANE_SPARK_RANGE, ARCANE_SPARK_TARGETS + 1)) {
                    if (mob.equals(victim) || jumps >= ARCANE_SPARK_TARGETS) {
                        continue;
                    }
                    jumps++;
                    DisplayFx.beam(chest, mob.getLocation().add(0, mob.getHeight() * 0.6, 0),
                            Material.LIGHT_BLUE_CONCRETE, Color.AQUA, 0.08f, 3);
                    extraDamage(attacker, mob, power * ARCANE_SPARK_DAMAGE, 0);
                }
            }
            case BLEED -> {
                world.playSound(feet, Sound.ENTITY_PLAYER_HURT_SWEET_BERRY_BUSH, 0.8f, 0.8f);
                for (int second = 1; second <= ARCANE_BLEED_SECONDS; second++) {
                    later(second * 20, attacker, run, () -> {
                        if (alive(victim)) {
                            victim.getWorld().spawnParticle(Particle.DUST,
                                    victim.getLocation().add(0, victim.getHeight() * 0.5, 0), 10, 0.25, 0.4, 0.25, 0,
                                    new Particle.DustOptions(Color.fromRGB(0x8B0000), 1.3f));
                            extraDamage(attacker, victim, api.weaponPower(attacker) * ARCANE_BLEED_PER_SECOND, 0);
                        }
                    });
                }
            }
            case MARK -> {
                int now = Bukkit.getCurrentTick();
                marks.values().removeIf(until -> until <= now);
                marks.put(victim.getUniqueId(), now + ARCANE_MARK_TICKS);
                DisplayFx.burst(chest, Material.ENDER_EYE, 5, 0.6, 0.35f);
                world.playSound(feet, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 1.4f);
            }
        }
    }

    /** 공명 폭발: an echo of the resonance cannon bursts where it caught a mob and hits the mobs around it. */
    private void resonantBurst(Player attacker, DungeonRun run, LivingEntity source, Location at, int stacks) {
        World world = at.getWorld();
        Location chest = at.clone().add(0, 1, 0);
        DisplayFx.shockwave(at, BURST_RADIUS, Material.AMETHYST_BLOCK, Color.fromRGB(0xB57BFF));
        DisplayFx.burst(chest, Material.AMETHYST_SHARD, 8, 1.2, 0.35f);
        DisplayFx.burst(chest, Material.ECHO_SHARD, 4, 0.9, 0.3f);
        world.spawnParticle(Particle.SONIC_BOOM, chest, 1, 0, 0, 0, 0);
        world.playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 0.7f);
        world.playSound(at, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.35f, 2f);
        double amount = api.weaponPower(attacker) * burstFraction(stacks);
        for (LivingEntity mob : mobsNear(run, at, BURST_RADIUS, MAX_TARGETS)) {
            if (!mob.equals(source)) {
                extraDamage(attacker, mob, amount, 0);
            }
        }
    }

    /** Whether 마력 사격's weak-spot mark is on the mob right now. */
    private boolean marked(LivingEntity mob) {
        Integer until = marks.get(mob.getUniqueId());
        if (until == null) {
            return false;
        }
        if (until <= Bukkit.getCurrentTick()) {
            marks.remove(mob.getUniqueId());
            return false;
        }
        return true;
    }

    private void slam(Player attacker, DungeonRun run, Location center) {
        World world = center.getWorld();
        world.spawnParticle(Particle.EXPLOSION, center.clone().add(0, 0.3, 0), 1, 0, 0, 0, 0);
        DisplayFx.shockwave(center, SLAM_RADIUS, Material.COBBLESTONE, null);
        DisplayFx.spikes(center, SLAM_RADIUS, Material.STONE, 6, 1.6f, 0.45f, 6);
        DisplayFx.debris(center, SLAM_RADIUS, Material.COBBLESTONE, 10);
        world.playSound(center, Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.9f);
        double amount = api.weaponPower(attacker) * SLAM_DAMAGE;
        for (LivingEntity mob : mobsNear(run, center, SLAM_RADIUS, MAX_TARGETS)) {
            extraDamage(attacker, mob, amount, 0);
            if (alive(mob) && !api.isBoss(mob)) {
                mob.setVelocity(mob.getVelocity().setY(SLAM_LIFT));
            }
        }
    }

    // ---- taking damage --------------------------------------------------------------------------

    /** Thorns for the victim, then the share a guardian takes over. */
    void onHurt(DungeonModule.Hurt hurt, @Nullable PowerState ps) {
        Player victim = hurt.victim;
        DungeonRun run = hurt.run;
        if (hurt.damage <= 0) {
            return;
        }
        LivingEntity attacker = hurt.attacker;
        if (ps != null && ps.has(PowerType.THORNS) && attacker != null && api.isDungeonMob(attacker)
                && hurt.event instanceof EntityDamageByEntityEvent byEntity && byEntity.getDamager() == attacker) {
            boolean armor = ps.combos.contains(PowerCombo.THORN_ARMOR);
            double fraction = PowerType.THORNS_FRACTION * ps.count(PowerType.THORNS) + (armor ? THORN_ARMOR_BONUS : 0);
            boolean boss = api.isBoss(attacker);
            double amount = hurt.damage * fraction * (boss ? 0.5 : 1);
            later(1, victim, run, () -> {
                if (!alive(attacker)) {
                    return;
                }
                extraDamage(victim, attacker, amount, 0);
                if (armor && !boss && alive(attacker) && attacker.getWorld().equals(victim.getWorld())) {
                    Vector away = attacker.getLocation().toVector().subtract(victim.getLocation().toVector()).setY(0);
                    if (away.lengthSquared() > 1.0E-4) {
                        attacker.setVelocity(away.normalize().multiply(0.5).setY(0.2));
                    }
                }
            });
        }
        if (!module.partyActive(run)) {
            return;
        }
        for (Player guardian : api.alive(run)) {
            PowerState gs = module.state(guardian);
            if (guardian.equals(victim) || gs == null || !gs.has(PowerType.GUARDIAN_BOND)
                    || !guardian.getWorld().equals(victim.getWorld())
                    || guardian.getLocation().distanceSquared(victim.getLocation())
                    > PowerType.BOND_RANGE * PowerType.BOND_RANGE) {
                continue;
            }
            double share = hurt.damage * PowerType.BOND_SHARE;
            // A share that would kill the guardian is not taken over.
            if (guardian.getHealth() + guardian.getAbsorptionAmount() <= share) {
                continue;
            }
            double absorbed = Math.min(guardian.getAbsorptionAmount(), share);
            guardian.setAbsorptionAmount(guardian.getAbsorptionAmount() - absorbed);
            guardian.setHealth(Math.max(0.5, guardian.getHealth() - (share - absorbed)));
            guardian.playHurtAnimation(0);
            guardian.getWorld().spawnParticle(Particle.ENCHANTED_HIT, guardian.getLocation().add(0, 1, 0), 6, 0.3, 0.4,
                    0.3, 0.05);
            hurt.damage -= share;
            return;
        }
    }

    // ---- kills ----------------------------------------------------------------------------------

    void onKill(DungeonModule.Kill kill, PowerState ps) {
        LivingEntity mob = kill.mob();
        PersistentDataContainer data = mob.getPersistentDataContainer();
        if (data.has(DungeonKeys.NO_REWARD, PersistentDataType.BOOLEAN)) {
            return;
        }
        Player killer = kill.killer();
        int soul = ps.count(PowerType.SOUL_HARVEST);
        if (soul > 0) {
            module.limitedHeal(killer, ps, PowerType.SOUL_HEAL * soul);
        }
        // How deep in a chain of kill effects this death is: 0 for a weapon or a direct effect of this module,
        // the mark of the kill effect that did it otherwise. Plugin damage of another module counts as a step.
        Integer mark = data.get(CHAIN, PersistentDataType.INTEGER);
        int depth = !kill.extra() ? 0 : mark != null ? mark : 1;
        int allowed = ps.combos.contains(PowerCombo.CHAIN_REACTION) ? 1 : 0;
        if (depth > allowed) {
            return;
        }
        if (!ps.has(PowerType.KILL_EXPLOSION) && !ps.has(PowerType.POISON_CLOUD) && !ps.has(PowerType.CHAIN_LIGHTNING)) {
            return;
        }
        DungeonRun run = kill.run();
        Location at = mob.getLocation();
        // One tick later, so the effects do not run inside the death they answer.
        later(1, killer, run, () -> killEffects(killer, run, ps, at, depth + 1));
    }

    private void killEffects(Player killer, DungeonRun run, PowerState ps, Location at, int chain) {
        World world = at.getWorld();
        double power = api.weaponPower(killer);
        int explosion = ps.count(PowerType.KILL_EXPLOSION);
        if (explosion > 0) {
            double radius = EXPLOSION_RADIUS + EXPLOSION_RADIUS_PER_STACK * (explosion - 1);
            world.spawnParticle(Particle.EXPLOSION, at.clone().add(0, 0.8, 0), 2, 0.4, 0.3, 0.4, 0);
            world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.2f);
            for (LivingEntity mob : mobsNear(run, at, radius, MAX_TARGETS)) {
                extraDamage(killer, mob, power * explosionFraction(explosion), chain);
            }
        }
        int lightning = ps.count(PowerType.CHAIN_LIGHTNING);
        if (lightning > 0 && api.random().nextDouble() < LIGHTNING_CHANCE * lightning) {
            for (LivingEntity mob : mobsNear(run, at, LIGHTNING_RANGE, LIGHTNING_TARGETS)) {
                world.strikeLightningEffect(mob.getLocation());
                extraDamage(killer, mob, power * LIGHTNING_DAMAGE, chain);
            }
        }
        int cloud = ps.count(PowerType.POISON_CLOUD);
        if (cloud > 0 && ps.clouds < MAX_CLOUDS) {
            double radius = CLOUD_RADIUS * (ps.combos.contains(PowerCombo.POISON_BOMB) ? CLOUD_RADIUS_POISON_BOMB : 1);
            poisonCloud(killer, run, ps, at, radius, cloudSeconds(cloud), chain);
        }
    }

    /** Particles every half second, damage every second, until the time is up or the floor or the player is gone. */
    private void poisonCloud(Player owner, DungeonRun run, PowerState ps, Location at, double radius, int seconds,
                             int chain) {
        int floor = run.floorsBuilt;
        ps.clouds++;
        BukkitRunnable runner = new BukkitRunnable() {
            private int step;

            @Override
            public void run() {
                step++;
                if (step > seconds * 2 || !owner.isOnline() || api.run(owner) != run || api.isDown(owner)
                        || run.floorsBuilt != floor || module.state(owner) != ps) {
                    cancel();
                    ps.clouds = Math.max(0, ps.clouds - 1);
                    clouds.remove(this);
                    return;
                }
                at.getWorld().spawnParticle(Particle.DUST, at.clone().add(0, 0.6, 0), (int) (radius * radius * 6),
                        radius * 0.5, 0.4, radius * 0.5, 0, new Particle.DustOptions(Color.fromRGB(0x4E9A2E), 1.6f));
                if (step % 2 == 0) {
                    double amount = api.weaponPower(owner) * CLOUD_DAMAGE_PER_SECOND;
                    for (LivingEntity mob : mobsNear(run, at, radius, MAX_TARGETS)) {
                        extraDamage(owner, mob, amount, chain);
                    }
                }
            }
        };
        clouds.add(runner);
        runner.runTaskTimer(api.plugin(), 10, 10);
    }

    // ---- lethal hits ----------------------------------------------------------------------------

    /** 두 번째 숨 of the player, then a party member's 부활의 맹세. */
    boolean onLethal(DungeonRun run, Player player, @Nullable PowerState ps) {
        if (ps != null && ps.has(PowerType.SECOND_WIND) && !ps.secondWindUsed) {
            ps.secondWindUsed = true;
            if (ps.combos.contains(PowerCombo.CLIFF_EDGE)) {
                ps.edgeUntil = Bukkit.getCurrentTick() + CLIFF_EDGE_TICKS;
            }
            survive(player, PowerType.SECOND_WIND_HEALTH);
            player.sendActionBar(PowerDisplay.line("두 번째 숨으로 버텼어요!", PowerType.Rarity.MYSTIC.color));
            api.refreshIndicator(player);
            return true;
        }
        if (!module.partyActive(run)) {
            return false;
        }
        for (Player keeper : api.alive(run)) {
            PowerState ks = module.state(keeper);
            if (keeper.equals(player) || ks == null || !ks.has(PowerType.REVIVE_OATH) || ks.oathUsed) {
                continue;
            }
            ks.oathUsed = true;
            survive(player, PowerType.OATH_HEALTH);
            player.sendActionBar(PowerDisplay.line("파티원의 부활의 맹세가 지켜 줬어요!", PowerType.Rarity.MYSTIC.color));
            keeper.sendActionBar(PowerDisplay.line("부활의 맹세로 파티원을 지켰어요.", PowerType.Rarity.MYSTIC.color));
            api.refreshIndicator(keeper);
            return true;
        }
        return false;
    }

    private void survive(Player player, double health) {
        player.setHealth(Math.clamp(health, 1, api.maxHealth(player)));
        player.setFireTicks(0);
        api.invulnerable(player, PowerType.SECOND_WIND_INVULNERABLE_TICKS);
        player.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, player.getLocation().add(0, 1, 0), 40, 0.4, 0.6, 0.4,
                0.3);
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 0.8f, 1f);
    }

    // ---- shield generator -----------------------------------------------------------------------

    void giveShield(Player player, PowerState ps) {
        removeShield(player, ps);
        int stacks = ps.count(PowerType.SHIELD);
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_ABSORPTION);
        if (stacks == 0 || attribute == null) {
            return;
        }
        double amount = Math.min(ABSORPTION_CAP, PowerType.SHIELD_ABSORPTION * stacks);
        attribute.addTransientModifier(new AttributeModifier(SHIELD_MODIFIER, amount, AttributeModifier.Operation.ADD_NUMBER));
        ps.shielded = true;
        player.setAbsorptionAmount(Math.min(attribute.getValue(), player.getAbsorptionAmount() + amount));
    }

    /** Takes the shield's room for absorption away again; absorption from other sources stays. */
    void removeShield(Player player, @Nullable PowerState ps) {
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_ABSORPTION);
        if (attribute == null) {
            return;
        }
        if (attribute.getModifier(SHIELD_MODIFIER) != null) {
            attribute.removeModifier(SHIELD_MODIFIER);
            player.setAbsorptionAmount(Math.min(player.getAbsorptionAmount(), Math.max(0, attribute.getValue())));
        }
        if (ps != null) {
            ps.shielded = false;
        }
    }

    // ---- dash -----------------------------------------------------------------------------------

    /** A sneak press; two within {@link #DOUBLE_SNEAK_TICKS} start the dash. */
    void sneak(Player player, DungeonRun run, PowerState ps) {
        int stacks = ps.count(PowerType.DASH);
        if (stacks == 0) {
            return;
        }
        int now = Bukkit.getCurrentTick();
        if (now - ps.lastSneak > DOUBLE_SNEAK_TICKS) {
            ps.lastSneak = now;
            return;
        }
        ps.lastSneak = -1000;
        if (now < ps.dashReady) {
            player.sendActionBar(PowerDisplay.line("질주 준비 중이에요. " + ((ps.dashReady - now + 19) / 20) + "초 남았어요.",
                    NamedTextColor.GRAY));
            return;
        }
        boolean gale = ps.combos.contains(PowerCombo.GALE);
        ps.dashReady = now + dashCooldownTicks(stacks, gale);
        double yaw = Math.toRadians(player.getLocation().getYaw());
        Vector direction = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        player.setVelocity(direction.multiply(DASH_SPEED).setY(DASH_HOP));
        player.setFallDistance(0);
        api.invulnerable(player, DASH_INVULNERABLE_TICKS);
        player.getWorld().spawnParticle(Particle.CLOUD, player.getLocation().add(0, 0.5, 0), 12, 0.3, 0.3, 0.3, 0.02);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_BREEZE_WIND_BURST, 0.6f, 1.4f);
        if (gale) {
            Set<UUID> struck = new HashSet<>();
            for (int delay = 1; delay <= DASH_INVULNERABLE_TICKS; delay += 2) {
                later(delay, player, run, () -> {
                    for (LivingEntity mob : mobsNear(run, player.getLocation(), GALE_REACH, MAX_TARGETS)) {
                        if (struck.size() < MAX_TARGETS && struck.add(mob.getUniqueId())) {
                            extraDamage(player, mob, api.weaponPower(player) * GALE_DAMAGE, 0);
                        }
                    }
                });
            }
        }
    }

    // ---- sword wave -----------------------------------------------------------------------------

    /** A main-hand swing; with a full attack gauge and a sword it sends the wave. */
    void swing(Player player, DungeonRun run, PowerState ps) {
        int now = Bukkit.getCurrentTick();
        // The gauge is judged by the time since the last swing: by the time this event comes, a swing that
        // hit something has already reset the real one.
        AttributeInstance speed = player.getAttribute(Attribute.ATTACK_SPEED);
        int full = (int) Math.ceil(20 / Math.max(0.1, speed == null ? 4 : speed.getValue()));
        boolean charged = now - ps.lastSwing >= full;
        ps.lastSwing = now;
        if (!charged || now < ps.waveReady || !ps.has(PowerType.SWORD_WAVE) || !"sword".equals(module.family(player))
                || !PowerDisplay.isWeapon(player.getInventory().getItemInMainHand())) {
            return;
        }
        ps.waveReady = now + WAVE_COOLDOWN_TICKS;
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection();
        World world = eye.getWorld();
        RayTraceResult wall = world.rayTraceBlocks(eye, direction, WAVE_LENGTH, FluidCollisionMode.NEVER, true);
        double length = wall == null ? WAVE_LENGTH : wall.getHitPosition().distance(eye.toVector());
        DisplayFx.slashWave(eye.clone().add(direction.clone().multiply(0.8)).add(0, -0.3, 0), direction,
                Math.max(1, length - 0.8), WAVE_WIDTH * 2, Material.WHITE_STAINED_GLASS, Color.fromRGB(0x9FE8FF));
        world.spawnParticle(Particle.SWEEP_ATTACK, eye.clone().add(direction.clone().multiply(1.2)), 1, 0, 0, 0, 0);
        world.playSound(eye, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.8f, 1.3f);
        double amount = api.weaponPower(player) * WAVE_DAMAGE;
        int hits = 0;
        for (LivingEntity mob : mobsNear(run, eye, WAVE_LENGTH + 2, Integer.MAX_VALUE)) {
            Vector to = mob.getLocation().add(0, mob.getHeight() / 2, 0).toVector().subtract(eye.toVector());
            double along = to.dot(direction);
            if (along < 0 || along > length) {
                continue;
            }
            double off = to.clone().subtract(direction.clone().multiply(along)).length();
            if (off <= WAVE_WIDTH + mob.getWidth() / 2) {
                extraDamage(player, mob, amount, 0);
                if (++hits >= MAX_TARGETS) {
                    break;
                }
            }
        }
    }

    // ---- bow, trident -----------------------------------------------------------------------------

    /** A shot of the player's bow: side arrows for a full draw. */
    void shoot(Player player, DungeonRun run, PowerState ps, AbstractArrow arrow) {
        String family = module.family(player);
        int split = ps.count(PowerType.SPLIT_ARROW);
        if (split == 0 || !"bow".equals(family) || !arrow.isCritical()) {
            return;
        }
        Location from = arrow.getLocation();
        Vector velocity = arrow.getVelocity();
        double damage = arrow.getDamage();
        // One tick later, so the side arrows can copy whatever the core has written on the real one by then.
        later(1, player, run, () -> {
            Room room = api.room(player);
            for (int i = 1; i <= split; i++) {
                for (int side = -1; side <= 1; side += 2) {
                    Vector turned = velocity.clone().rotateAroundY(Math.toRadians(SPLIT_ANGLE_DEGREES * i * side));
                    Arrow extra = from.getWorld().spawn(from, Arrow.class, spawned -> {
                        arrow.getPersistentDataContainer().copyTo(spawned.getPersistentDataContainer(), true);
                        spawned.getPersistentDataContainer().set(SPLIT, PersistentDataType.BOOLEAN, true);
                        spawned.setShooter(player);
                        spawned.setDamage(damage);
                        spawned.setCritical(true);
                        spawned.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                        spawned.setPersistent(false);
                        spawned.setVelocity(turned);
                    });
                    if (room != null) {
                        api.track(room, extra);
                    }
                    DisplayFx.trail(extra, Material.GLOWSTONE_DUST, 0.18f, 40);
                    Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
                        if (extra.isValid()) {
                            extra.remove();
                        }
                    }, SPLIT_ARROW_LIFE_TICKS);
                }
            }
        });
    }

    /** The player's thrown trident has hit a mob or a block: the splash around that spot. */
    void tridentHit(Player player, DungeonRun run, PowerState ps, Location at) {
        if (!ps.has(PowerType.TIDAL) || !"trident".equals(module.family(player))) {
            return;
        }
        // One tick later, so the splash does not get in the way of the trident's own hit.
        later(1, player, run, () -> {
            World world = at.getWorld();
            world.spawnParticle(Particle.SPLASH, at.clone().add(0, 0.5, 0), 60, TIDAL_RADIUS * 0.5, 0.4,
                    TIDAL_RADIUS * 0.5, 0.2);
            DisplayFx.shockwave(at, TIDAL_RADIUS, Material.LIGHT_BLUE_STAINED_GLASS, Color.AQUA);
            DisplayFx.column(at, Material.LIGHT_BLUE_STAINED_GLASS, 0.7, 2.6, 5);
            DisplayFx.burst(at.clone().add(0, 0.5, 0), Material.PRISMARINE_SHARD, 8, 1.2, 0.3f);
            world.playSound(at, Sound.ENTITY_GENERIC_SPLASH, 1f, 1f);
            double amount = api.weaponPower(player) * TIDAL_DAMAGE;
            for (LivingEntity mob : mobsNear(run, at, TIDAL_RADIUS, MAX_TARGETS)) {
                extraDamage(player, mob, amount, 0);
                if (alive(mob)) {
                    mob.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, TIDAL_SLOW_TICKS, 1));
                }
            }
        });
    }

    // ---- shared ---------------------------------------------------------------------------------

    /**
     * Plugin damage from this module. The mob's hit-invulnerability is set aside for it, so an effect is not
     * swallowed by the weapon hit that caused it and does not block the next weapon hit either.
     *
     * @param chain 0 for a direct effect, n for the nth step of a kill-effect chain (see {@link #onKill})
     */
    void extraDamage(Player source, LivingEntity target, double amount, int chain) {
        if (amount <= 0 || !alive(target)) {
            return;
        }
        PersistentDataContainer data = target.getPersistentDataContainer();
        data.set(CHAIN, PersistentDataType.INTEGER, chain);
        int invulnerable = target.getNoDamageTicks();
        target.setNoDamageTicks(0);
        api.damage(source, target, amount);
        if (alive(target)) {
            target.setNoDamageTicks(invulnerable);
            data.remove(CHAIN);
        }
    }

    /** This entry's living dungeon mobs within the radius, nearest first, at most {@code limit}. */
    List<LivingEntity> mobsNear(DungeonRun run, Location center, double radius, int limit) {
        List<LivingEntity> found = new ArrayList<>();
        for (LivingEntity entity : center.getWorld().getNearbyLivingEntities(center, radius)) {
            if (!alive(entity) || !api.isDungeonMob(entity)) {
                continue;
            }
            Integer owner = entity.getPersistentDataContainer().get(DungeonKeys.RUN, PersistentDataType.INTEGER);
            if (owner != null && owner != run.id) {
                continue;
            }
            if (entity.getLocation().distanceSquared(center) <= radius * radius) {
                found.add(entity);
            }
        }
        found.sort(Comparator.comparingDouble(entity -> entity.getLocation().distanceSquared(center)));
        return found.size() > limit ? new ArrayList<>(found.subList(0, limit)) : found;
    }

    private static boolean alive(Entity entity) {
        return entity.isValid() && !entity.isDead();
    }

    /** Runs the action after the delay if the player is then still on their feet in the same entry. */
    private void later(int ticks, Player player, DungeonRun run, Runnable action) {
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
            if (player.isOnline() && api.run(player) == run && !api.isDown(player) && module.state(player) != null) {
                action.run();
            }
        }, ticks);
    }

    /** Stops every poison cloud (the plugin is stopping). */
    void shutdown() {
        for (BukkitRunnable task : clouds) {
            task.cancel();
        }
        clouds.clear();
        marks.clear();
    }
}
