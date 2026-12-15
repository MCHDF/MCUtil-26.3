package moe.mchdf.util.dungeon;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Breeze;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.SlimeSplitEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The floor bosses. Picks a boss for every boss room from the depth's pool, runs its {@link BossFight}
 * through the room's {@link RoomHandler}, and owns the events a fight needs: a boss's damage is taken out
 * of the event into the fight's own health pool, and what a boss, its summons and its projectiles deal to
 * players is set from the zone's numbers.
 */
final class BossModule implements DungeonModule, Listener {

    /** On every body, summon and projectile of a fight: the factor of the boss's attack its hits deal. A double. */
    static final NamespacedKey DAMAGE = new NamespacedKey("mcutil", "boss_damage");
    /** On a fight's projectile: which attack it belongs to, a string the boss class reads when it lands. */
    static final NamespacedKey PROJECTILE = new NamespacedKey("mcutil", "boss_projectile");
    /** On the click box of a reward altar: "depth:strong". */
    static final NamespacedKey ALTAR = new NamespacedKey("mcutil", "boss_altar");
    /** On a player's projectile that has already hurt a boss it would have bounced off. */
    private static final NamespacedKey SPENT = new NamespacedKey("mcutil", "boss_spent");

    /** Chance of a "강한 기운" boss from the next zone, and the first depth it can happen at. */
    static final double STRONG_CHANCE = 0.10;
    static final int STRONG_FROM_DEPTH = 2;
    /** Power-up options at the reward altar: after an ordinary boss and after a strong one. */
    static final int OPTIONS = 3;
    static final int OPTIONS_STRONG = 4;
    /** Blocks between the room's middle and the reward altar. */
    static final double ALTAR_OFFSET = 3;
    /** Damage that kills any body: the killing blow is let through as this much. */
    private static final double LETHAL = 1.0e6;
    private static final String PICK = "boss:pick";

    /** Which bosses an entry has met, so a floor never repeats the last one and forms are used once each. */
    private static final class History {
        final Set<BossType> met = EnumSet.noneOf(BossType.class);
        final Set<BossType> awakened = EnumSet.noneOf(BossType.class);
        BossType last;
    }

    final DungeonApi api;
    /** Bodies of bosses by entity id: hits on these go to the fight's health pool. */
    final Map<UUID, BossFight> bodies = new HashMap<>();
    /** Bodies, summons and projectiles by entity id: what these deal to players is set by the fight. */
    final Map<UUID, BossFight> owned = new HashMap<>();
    private final Map<Room, BossFight> fights = new IdentityHashMap<>();
    private final Map<DungeonRun, History> histories = new IdentityHashMap<>();
    private final BukkitTask timer;
    /** Set while a pattern hurts a player directly: the exact damage, so the per-mob factor is not applied on top. */
    private double direct = -1;

    BossModule(DungeonApi api) {
        this.api = api;
        Services.handlers.put(RoomType.BOSS, new Handler());
        Services.bosses = body -> {
            BossFight fight = bodies.get(body.getUniqueId());
            return fight == null || fight.maxHealth <= 0 ? -1 : Math.clamp(fight.health / fight.maxHealth, 0, 1);
        };
        timer = Bukkit.getScheduler().runTaskTimer(api.plugin(), this::step, BossFight.STEP, BossFight.STEP);
    }

    // ---- choosing a boss ----------------------------------------------------------------

    /**
     * The boss of the next boss room of this entry. In order: a strong boss from the next zone (10% from
     * D2), a boss of the depth's zone not met yet, an awakened form of one met before, a boss of a
     * shallower zone not met yet; when all of that is used up the lists start over. Never the boss of the
     * floor before.
     */
    private BossType.Pick pick(DungeonRun run) {
        History history = histories.computeIfAbsent(run, key -> new History());
        Random random = api.random();
        Depth.Zone zone = Depth.zone(Math.max(1, run.depth));
        BossType.Pick pick = null;
        if (run.depth >= STRONG_FROM_DEPTH && zone != Depth.Zone.ABYSS && random.nextDouble() < STRONG_CHANCE) {
            BossType strong = any(random, unmet(history, BossType.pool(zone.deeper())));
            if (strong != null) {
                pick = new BossType.Pick(strong, false, true);
            }
        }
        if (pick == null) {
            pick = ordinary(random, history, zone);
        }
        if (pick == null) {
            // Every base and awakened form has been used: start over.
            history.met.clear();
            history.awakened.clear();
            pick = ordinary(random, history, zone);
        }
        if (pick == null) {
            pick = new BossType.Pick(BossType.values()[random.nextInt(BossType.values().length)], false, false);
        }
        history.last = pick.type();
        (pick.awakened() ? history.awakened : history.met).add(pick.type());
        return pick;
    }

    private @Nullable BossType.Pick ordinary(Random random, History history, Depth.Zone zone) {
        BossType fresh = any(random, unmet(history, BossType.pool(zone)));
        if (fresh != null) {
            return new BossType.Pick(fresh, false, false);
        }
        List<BossType> back = new ArrayList<>();
        for (BossType type : history.met) {
            if (!history.awakened.contains(type) && type != history.last) {
                back.add(type);
            }
        }
        BossType again = any(random, back);
        if (again != null) {
            return new BossType.Pick(again, true, false);
        }
        List<BossType> shallower = new ArrayList<>();
        for (BossType type : BossType.values()) {
            if (type.zone.ordinal() < zone.ordinal()) {
                shallower.add(type);
            }
        }
        BossType earlier = any(random, unmet(history, shallower));
        return earlier == null ? null : new BossType.Pick(earlier, false, false);
    }

    private static List<BossType> unmet(History history, List<BossType> pool) {
        List<BossType> open = new ArrayList<>();
        for (BossType type : pool) {
            if (!history.met.contains(type) && type != history.last) {
                open.add(type);
            }
        }
        return open;
    }

    private static @Nullable BossType any(Random random, List<BossType> from) {
        return from.isEmpty() ? null : from.get(random.nextInt(from.size()));
    }

    // ---- the boss room ------------------------------------------------------------------

    private final class Handler implements RoomHandler {

        @Override
        public void fightStart(DungeonRun run, Room room, List<Player> players) {
            BossFight old = fights.remove(room);
            if (old != null) {
                old.cleanup();
            }
            // Chosen here and not when the floor is planned: the depth must be the floor's own by now.
            BossType.Pick pick;
            if (room.data.get(PICK) instanceof BossType.Pick chosen) {
                pick = chosen;
            } else {
                pick = pick(run);
                room.data.put(PICK, pick);
            }
            BossFight fight = pick.type().factory.apply(new BossFight.Spec(BossModule.this, run, room, pick.type(),
                    pick.awakened(), pick.strong()));
            fights.put(room, fight);
            try {
                fight.start(players);
            } catch (RuntimeException e) {
                // A boss that can't be put into the world must not lock the party in: the room counts as cleared.
                api.plugin().getLogger().log(Level.SEVERE, "Boss fight could not start: " + pick.type().id, e);
                fights.remove(room);
                fight.cleanup();
            }
        }

        @Override
        public boolean fightTick(DungeonRun run, Room room, List<Player> players, int now) {
            BossFight fight = fights.get(room);
            return fight == null || fight.coreTick(players);
        }

        @Override
        public void removed(DungeonRun run, Room room) {
            BossFight fight = fights.remove(room);
            if (fight != null) {
                fight.cleanup();
            }
        }
    }

    /** The fights' own timer: every fight advances one step. */
    private void step() {
        if (fights.isEmpty()) {
            return;
        }
        for (BossFight fight : new ArrayList<>(fights.values())) {
            try {
                fight.step();
            } catch (RuntimeException e) {
                api.plugin().getLogger().log(Level.WARNING, "Boss fight step failed: " + fight.type.id, e);
            }
        }
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        for (BossFight fight : fights.values()) {
            if (fight.run == run) {
                fight.forget(player);
            }
        }
    }

    @Override
    public void onRunEnd(DungeonRun run) {
        histories.remove(run);
        missedPick.remove(run);
        fights.entrySet().removeIf(entry -> {
            if (entry.getValue().run != run) {
                return false;
            }
            entry.getValue().cleanup();
            return true;
        });
    }

    @Override
    public void shutdown() {
        timer.cancel();
        for (BossFight fight : new ArrayList<>(fights.values())) {
            fight.cleanup();
        }
        fights.clear();
        histories.clear();
        bodies.clear();
        owned.clear();
    }

    // ---- damage a fight deals -----------------------------------------------------------

    /** Hurts the player for exactly this much, with the mob as the attacker when it still stands. */
    void strike(Player victim, double amount, @Nullable LivingEntity source) {
        strike(victim, amount, source, false);
    }

    /** As above; {@code piercing} damage is a sonic boom, which armour does not lessen. */
    void strike(Player victim, double amount, @Nullable LivingEntity source, boolean piercing) {
        double before = direct;
        direct = amount;
        try {
            if (source != null && source.isValid() && piercing) {
                victim.damage(amount, DamageSource.builder(DamageType.SONIC_BOOM).withDirectEntity(source)
                        .withCausingEntity(source).build());
            } else if (source != null && source.isValid()) {
                victim.damage(amount, source);
            } else {
                victim.damage(amount);
            }
        } finally {
            direct = before;
        }
    }

    /** The fight behind a hit on a player: the damager's, or its shooter's. */
    private @Nullable BossFight fightOf(Entity damager) {
        BossFight fight = owned.get(damager.getUniqueId());
        if (fight == null && damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            fight = owned.get(shooter.getUniqueId());
        }
        return fight;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBossDeals(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Entity damager = event.getDamager();
        // What touched the player decides, not who stands behind it: evoker fangs of a fight are only for show.
        Entity touched = event.getDamageSource().getDirectEntity();
        if (touched != null && owned.containsKey(touched.getUniqueId())) {
            damager = touched;
        }
        BossFight fight = fightOf(damager);
        if (fight == null) {
            return;
        }
        if (direct >= 0) {
            event.setDamage(direct);
            return;
        }
        Double factor = damager.getPersistentDataContainer().get(DAMAGE, PersistentDataType.DOUBLE);
        if (factor == null && damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            factor = shooter.getPersistentDataContainer().get(DAMAGE, PersistentDataType.DOUBLE);
        }
        if (factor != null && factor <= 0) {
            event.setCancelled(true);
            return;
        }
        event.setDamage(fight.attack() * (factor == null ? 1 : factor));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBossDealt(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim && event.getFinalDamage() > 0) {
            BossFight fight = fightOf(event.getDamager());
            if (fight != null) {
                fight.dealt(victim);
            }
        }
    }

    // ---- damage a fight takes -----------------------------------------------------------

    /** The fighter behind damage to a mob of the fight: a member on their feet, or one for whom an ally fights. */
    private @Nullable Player attacker(EntityDamageEvent event, BossFight fight) {
        Entity cause = event.getDamageSource().getCausingEntity();
        if (cause instanceof Player player) {
            return api.run(player) == fight.run && !api.isDown(player) ? player : null;
        }
        if (cause != null && cause.getPersistentDataContainer().has(DungeonKeys.ALLY)) {
            return fight.nearest(cause.getLocation());
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBossDamaged(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity victim)) {
            return;
        }
        BossFight fight = bodies.get(victim.getUniqueId());
        if (fight == null) {
            BossFight owner = owned.get(victim.getUniqueId());
            if (owner != null) {
                Entity cause = event.getDamageSource().getCausingEntity();
                if (cause != null && fightOf(cause) == owner) {
                    // A boss and its helpers never hurt each other.
                    event.setCancelled(true);
                    return;
                }
                owner.onSummonDamaged(victim, attacker(event, owner), event);
                if (owner.isFixture(victim)) {
                    event.setCancelled(true);
                }
            }
            return;
        }
        Player attacker = attacker(event, fight);
        if (attacker == null) {
            // Only players hurt a boss: no falls, fire, suffocation or other mobs.
            event.setCancelled(true);
            return;
        }
        boolean melee = !api.pluginDamage() && event instanceof EntityDamageByEntityEvent by && by.getDamager() == attacker
                && (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK);
        boolean open = !fight.invulnerable();
        if (fight.damage(attacker, victim, event.getFinalDamage(), melee)) {
            // The killing blow goes through, so the body dies of the player's hit like any other mob.
            event.setDamage(LETHAL);
            return;
        }
        event.setCancelled(true);
        if (open) {
            fight.hurtFeedback(victim);
            if (!api.pluginDamage()) {
                // A cancelled hit leaves no grace period on the body, so every click of a spammed weapon
                // would count in full. Give the body the half second an ordinary mob gets.
                victim.setNoDamageTicks(victim.getMaximumNoDamageTicks());
                victim.setLastDamage(event.getDamage());
            }
        }
    }

    /** A hit on a boss that cannot be hurt right now (intro, phase change) is worth nothing to hit effects either. */
    @Override
    public void onHit(Hit hit) {
        BossFight fight = bodies.get(hit.victim.getUniqueId());
        if (fight != null && fight.invulnerable()) {
            hit.damage = 0;
        }
    }

    /** Who was down when a floor's boss died: they could not use its reward altar. */
    private final Map<DungeonRun, Set<UUID>> missedPick = new IdentityHashMap<>();

    @Override
    public void onBossDefeated(DungeonRun run, Room room, List<Player> players) {
        Set<UUID> missed = new java.util.HashSet<>();
        for (Player downed : api.downed(run)) {
            missed.add(downed.getUniqueId());
        }
        if (!missed.isEmpty()) {
            missedPick.put(run, missed);
        }
    }

    /** Players who were down for the last boss take its power-up now, on their feet again on the new floor. */
    @Override
    public void onFloorStart(DungeonRun run) {
        Set<UUID> missed = missedPick.remove(run);
        if (missed == null || Services.powerUps == null) {
            return;
        }
        int bossDepth = run.depth - 1;
        // The offer is rolled at the new depth; keep the boss's better table unless that would go two zones up.
        int shift = Depth.zone(bossDepth) == Depth.zone(run.depth) ? 1 : 0;
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
            for (Player player : api.alive(run)) {
                if (missed.contains(player.getUniqueId())) {
                    api.info(player, "쓰러져 있어서 못 받은 보스 파워업을 지금 골라요.");
                    Services.powerUps.openPick(player,
                            new Services.PickSpec("boss:" + bossDepth, 3, 1, shift, 0, false, true, true, null));
                }
            }
        }, 40L);
    }

    /**
     * A boss or a summon that turns projectiles away in vanilla (a breeze) is hit by them here instead, so a
     * bow or a trident works on every boss and its helpers. The projectile's damage goes through the usual
     * damage event.
     */
    @EventHandler(ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        BossFight owner = owned.get(projectile.getUniqueId());
        if (owner != null) {
            String kind = projectile.getPersistentDataContainer().get(PROJECTILE, PersistentDataType.STRING);
            owner.onProjectileHit(projectile, kind == null ? "" : kind, event);
            return;
        }
        if (!(event.getHitEntity() instanceof LivingEntity hit) || !(projectile.getShooter() instanceof Player shooter)) {
            return;
        }
        BossFight fight = owned.get(hit.getUniqueId());
        boolean body = bodies.containsKey(hit.getUniqueId());
        if (fight == null || !(hit instanceof Breeze || body && fight.deflectsProjectiles())) {
            return;
        }
        event.setCancelled(true);
        if (projectile.getPersistentDataContainer().has(SPENT)) {
            return;
        }
        projectile.getPersistentDataContainer().set(SPENT, PersistentDataType.BOOLEAN, true);
        boolean trident = projectile instanceof Trident;
        double damage = trident ? 8 : projectile instanceof AbstractArrow arrow
                ? Math.ceil(arrow.getDamage() * projectile.getVelocity().length()) : 1;
        hit.damage(damage, DamageSource.builder(trident ? DamageType.TRIDENT : DamageType.ARROW)
                .withDirectEntity(projectile).withCausingEntity(shooter).build());
        Projectiles.spend(projectile);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSplit(SlimeSplitEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(DAMAGE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrops(EntityDeathEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(DAMAGE)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        LivingEntity mob = event.getEntity();
        BossFight fight = bodies.get(mob.getUniqueId());
        if (fight != null) {
            fight.bodyDied(mob);
            return;
        }
        BossFight owner = owned.remove(mob.getUniqueId());
        if (owner != null) {
            owner.summons.remove(mob);
        }
    }

    // ---- the reward altar ---------------------------------------------------------------

    // Not ignoreCancelled: the core may refuse entity clicks in the dungeon as a rule, and the altar is ours.
    @EventHandler
    public void onAltar(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Interaction altar)) {
            return;
        }
        String reward = altar.getPersistentDataContainer().get(ALTAR, PersistentDataType.STRING);
        if (reward == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || api.run(player) == null || api.isDown(player)) {
            return;
        }
        if (Services.powerUps != null && Services.powerUps.choosing(player)) {
            return;
        }
        if (Services.powerUps == null) {
            api.error(player, "지금은 보상을 고를 수 없어요.");
            return;
        }
        String[] parts = reward.split(":");
        boolean strong = parts.length > 1 && parts[1].equals("1");
        Services.powerUps.openPick(player, new Services.PickSpec("boss:" + parts[0], strong ? OPTIONS_STRONG : OPTIONS,
                1, 1, 0, false, true, true, null), altar.getLocation());
    }
}
