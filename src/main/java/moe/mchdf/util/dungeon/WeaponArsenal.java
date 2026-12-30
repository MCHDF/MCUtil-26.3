package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The weapon pool and every player's current weapon: hands weapons out, rolls the shop pool, and runs the
 * traits of the weapon behind each hit. The Bukkit events it needs reach it through {@link ShopModule}.
 */
final class WeaponArsenal implements Services.Weapons {

    private static final int WEAPON_SLOT = 0;
    /** A locked upper inventory slot holding the one arrow a bow needs to fire. */
    private static final int ARROW_SLOT = 9;
    private static final String ARROW_KIND = "arrow";
    /** On an arrow: how many mobs it has hit. */
    private static final NamespacedKey PIERCED = new NamespacedKey("mcutil", "dungeon_pierced");

    /** Share of the paid price a weapon gives back when it is replaced, rounded down to {@link #PRICE_STEP}. */
    static final double TRADE_IN = 0.25;
    static final int PRICE_STEP = 5;

    /** A melee hit weaker than this share of the weapon's damage (a spammed swing, a sweep) triggers no trait. */
    private static final double MIN_SWING = 0.4;
    /** What a thrown trident deals in vanilla; a pierced target takes it through the same damage pipeline. */
    private static final double TRIDENT_THROW_DAMAGE = 8;
    /** Slowness and knockback from traits are this much weaker on a boss. */
    private static final double BOSS_FACTOR = 0.5;
    private static final int BLEED_PERIOD = 10;
    private static final int BLEED_INTERVAL = 20;

    /**
     * 근접 태세: a melee weapon has to be fought up close, so its wielder takes less damage, hits harder in melee
     * and heals a little from every melee hit. The stats source and the numbers.
     */
    static final String MELEE_SOURCE = "shop:melee_stance";
    static final double MELEE_TAKEN = 0.80;
    static final double MELEE_DAMAGE = 0.15;
    static final double MELEE_HEAL = 0.03;
    /** Health the stance's healing gives back per second at most. */
    static final double MELEE_HEAL_PER_SECOND = 1;
    /** A melee hit effect is drawn when at least this share of a full attack gauge has passed since the last one. */
    private static final double FX_GAUGE = 0.8;

    private static final WeaponSpec FALLBACK = new WeaponSpec(WeaponFamily.SWORD, 1, List.of());

    /** One player's weapon and, for a trident, the one in the air. */
    private static final class Owned {
        WeaponSpec spec = FALLBACK;
        /** What the weapon cost in a shop; 0 for one that was not bought. */
        int paid;
        @Nullable Trident thrown;
        /** Mobs the thrown trident has already gone through. */
        final Set<UUID> pierced = new HashSet<>();
        int pierceLeft;
        /** The second the stance's healing was last counted in, and how much it has given in it. */
        int healSecond = -1;
        double healedThisSecond;
        /** Server tick the last melee hit effect was drawn. */
        int lastFxTick = -1000;
    }

    /** Bleeding on one mob: each stack runs out on its own, the damage ticks once a second for all of them. */
    private static final class Bleed {
        final LivingEntity target;
        UUID source;
        double perSecond;
        /** The {@link #bleedClock} value at which each stack ends, oldest first. */
        final List<Integer> ends = new ArrayList<>();
        int nextDamage;

        Bleed(LivingEntity target, UUID source) {
            this.target = target;
            this.source = source;
        }
    }

    private final DungeonApi api;
    private final Map<UUID, Owned> owned = new HashMap<>();
    private final Map<UUID, Bleed> bleeds = new HashMap<>();
    private @Nullable BukkitTask bleedTask;
    private int bleedClock;

    /** The hit {@link #onHit} last looked at and the weapon it found for it, for {@link #afterHit}. */
    private DungeonModule.@Nullable Hit lastHit;
    private @Nullable WeaponSpec lastSpec;
    /** Whether {@link #onHit} gave the last hit 처형's bonus. */
    private boolean lastExecuted;

    WeaponArsenal(DungeonApi api) {
        this.api = api;
    }

    // ---- Services.Weapons ---------------------------------------------------------------

    @Override
    public void giveStarting(Player player) {
        WeaponFamily[] families = WeaponFamily.values();
        equip(player, new WeaponSpec(families[api.random().nextInt(families.length)], 1, List.of()), 0);
    }

    @Override
    public void reissue(Player player) {
        Owned record = owned.get(player.getUniqueId());
        if (record == null) {
            return;
        }
        if (holdsWeapon(player)) {
            placeArrow(player, record.spec);
            return;
        }
        recall(record);
        place(player, record.spec);
    }

    @Override
    public double power(Player player) {
        return spec(player).power();
    }

    @Override
    public String family(Player player) {
        return spec(player).family.id;
    }

    @Override
    public WeaponSpec current(Player player) {
        return spec(player);
    }

    @Override
    public Services.WeaponOffer roll(Player player, Random random, int depth, @Nullable String family) {
        WeaponFamily chosen = WeaponFamily.byId(family);
        if (chosen == null) {
            WeaponFamily[] families = WeaponFamily.values();
            chosen = families[random.nextInt(families.length)];
        }
        return rollSpec(player, random, depth, chosen);
    }

    WeaponSpec rollSpec(Player player, Random random, int depth, WeaponFamily family) {
        Owned record = owned.get(player.getUniqueId());
        DungeonRun run = api.run(player);
        return WeaponSpec.roll(random, depth, run == null ? 1 : run.run, family, record == null ? null : record.spec);
    }

    @Override
    public List<String> families() {
        return WeaponFamily.ids();
    }

    @Override
    public int maxTier() {
        return WeaponSpec.MAX_TIER;
    }

    @Override
    public int traitCount(int tier) {
        return tier >= WeaponSpec.TWO_TRAIT_TIER ? 2 : tier >= WeaponSpec.TRAIT_TIER ? 1 : 0;
    }

    @Override
    public List<String> traits(String family) {
        WeaponFamily chosen = WeaponFamily.byId(family);
        List<String> ids = new ArrayList<>();
        for (WeaponTrait trait : WeaponTrait.values()) {
            if (chosen != null && trait.fits(chosen)) {
                ids.add(trait.id);
            }
        }
        return ids;
    }

    @Override
    public String traitName(String id) {
        WeaponTrait trait = WeaponTrait.byId(id);
        return trait == null ? id : trait.label;
    }

    @Override
    public Services.WeaponOffer make(String family, int tier, @Nullable List<String> traits) {
        WeaponFamily chosen = WeaponFamily.byId(family);
        if (chosen == null) {
            chosen = WeaponFamily.SWORD;
        }
        int level = Math.clamp(tier, 1, WeaponSpec.MAX_TIER);
        int count = traitCount(level);
        List<WeaponTrait> picked = new ArrayList<>();
        if (traits != null) {
            for (String id : traits) {
                WeaponTrait trait = WeaponTrait.byId(id);
                if (trait != null && trait.fits(chosen) && !picked.contains(trait) && picked.size() < count) {
                    picked.add(trait);
                }
            }
        } else {
            List<WeaponTrait> pool = new ArrayList<>();
            for (WeaponTrait trait : WeaponTrait.values()) {
                if (trait.fits(chosen)) {
                    pool.add(trait);
                }
            }
            while (picked.size() < count && !pool.isEmpty()) {
                picked.add(pool.remove(api.random().nextInt(pool.size())));
            }
        }
        return new WeaponSpec(chosen, level, picked);
    }

    @Override
    public void equip(Player player, Services.WeaponOffer offer, int paid) {
        WeaponSpec spec = offer instanceof WeaponSpec own ? own : WeaponSpec.of(offer.item());
        if (spec == null) {
            return;
        }
        Owned record = owned.computeIfAbsent(player.getUniqueId(), id -> new Owned());
        recall(record);
        record.spec = spec;
        record.paid = Math.max(0, paid);
        place(player, spec);
        stance(player, spec);
        if (Services.records != null) {
            Services.records.weaponEquipped(player, spec.family.id, spec.tier());
        }
    }

    /** Puts 근접 태세's damage-taken factor on the player when the weapon is a melee one, and takes it off otherwise. */
    private void stance(Player player, WeaponSpec spec) {
        PlayerState state = api.state(player);
        if (state == null) {
            return;
        }
        state.stats.set(MELEE_SOURCE, Stats.Stat.TAKEN_MULT, spec.family.melee() ? MELEE_TAKEN : 1);
        api.refreshStats(player);
    }

    // ---- the current weapon -------------------------------------------------------------

    WeaponSpec spec(Player player) {
        Owned record = owned.get(player.getUniqueId());
        return record == null ? FALLBACK : record.spec;
    }

    /** What replacing the current weapon gives back: 25% of what it cost, rounded down to 5. */
    int tradeIn(Player player) {
        Owned record = owned.get(player.getUniqueId());
        return record == null ? 0 : (int) (record.paid * TRADE_IN) / PRICE_STEP * PRICE_STEP;
    }

    /** Whether the weapon is in its slot (a thrown trident is not). */
    boolean holdsWeapon(Player player) {
        return WeaponSpec.of(player.getInventory().getItem(WEAPON_SLOT)) != null;
    }

    private void place(Player player, WeaponSpec spec) {
        player.getInventory().setItem(WEAPON_SLOT, spec.item());
        placeArrow(player, spec);
    }

    /** Puts the one arrow back if the current weapon needs it and a shot has taken it. */
    void refillArrow(Player player) {
        placeArrow(player, spec(player));
    }

    private void placeArrow(Player player, WeaponSpec spec) {
        PlayerInventory inventory = player.getInventory();
        ItemStack inSlot = inventory.getItem(ARROW_SLOT);
        boolean arrow = inSlot != null && !inSlot.isEmpty()
                && ARROW_KIND.equals(inSlot.getPersistentDataContainer().get(DungeonItems.TAG, PersistentDataType.STRING));
        if (spec.family.usesArrows() && !arrow) {
            ItemStack item = new ItemStack(Material.ARROW);
            item.editMeta(meta -> {
                meta.displayName(WeaponSpec.line("끝없는 화살", NamedTextColor.GRAY));
                meta.lore(List.of(WeaponSpec.line("쏴도 줄지 않아요.", NamedTextColor.GRAY)));
                meta.getPersistentDataContainer().set(DungeonItems.TAG, PersistentDataType.STRING, ARROW_KIND);
            });
            inventory.setItem(ARROW_SLOT, item);
        } else if (!spec.family.usesArrows() && arrow) {
            inventory.setItem(ARROW_SLOT, null);
        }
    }

    /** Takes the player's trident out of the air, so a replaced or re-issued weapon never comes back twice. */
    private void recall(Owned record) {
        if (record.thrown != null && record.thrown.isValid()) {
            record.thrown.remove();
        }
        record.thrown = null;
        record.pierced.clear();
        record.pierceLeft = 0;
    }

    void forget(Player player) {
        Owned record = owned.remove(player.getUniqueId());
        if (record != null) {
            recall(record);
        }
    }

    void shutdown() {
        if (bleedTask != null) {
            bleedTask.cancel();
            bleedTask = null;
        }
        bleeds.clear();
        owned.values().forEach(this::recall);
        owned.clear();
        lastHit = null;
        lastSpec = null;
    }

    // ---- projectiles --------------------------------------------------------------------

    /** An arrow or bolt leaves a dungeon player's bow: it can't be collected and carries the weapon with it. */
    void shot(Player player, @Nullable ItemStack bow, Entity projectile) {
        if (!(projectile instanceof AbstractArrow arrow)) {
            return;
        }
        arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        WeaponSpec spec = WeaponSpec.of(bow);
        if (spec == null) {
            return;
        }
        arrow.getPersistentDataContainer().set(WeaponSpec.KEY, PersistentDataType.STRING, spec.encode());
        if (spec.has(WeaponTrait.PIERCE)) {
            arrow.setPierceLevel(Math.max(arrow.getPierceLevel(), WeaponTrait.PIERCE_EXTRA[spec.strength() - 1]));
        }
        WeaponFx.shot(player, arrow, spec);
    }

    /** A dungeon player throws their trident. */
    void thrown(Player player, Trident trident) {
        Owned record = owned.get(player.getUniqueId());
        WeaponSpec spec = WeaponSpec.of(trident.getItemStack());
        if (spec == null && record != null && record.spec.family == WeaponFamily.TRIDENT) {
            spec = record.spec;
        }
        if (spec == null) {
            return;
        }
        trident.getPersistentDataContainer().set(WeaponSpec.KEY, PersistentDataType.STRING, spec.encode());
        WeaponFx.thrown(player, trident, spec);
        if (record != null) {
            record.thrown = trident;
            record.pierced.clear();
            record.pierceLeft = spec.has(WeaponTrait.PIERCE) ? WeaponTrait.PIERCE_EXTRA[spec.strength() - 1] : 0;
        }
    }

    /**
     * 관통 on a thrown trident, which vanilla stops at the first target: while it has targets left to go
     * through, the hit is cancelled (the trident flies on) and the mob takes the throw's damage as a trident
     * hit of the player, so the usual damage pipeline and the traits run for it.
     */
    void tridentHit(ProjectileHitEvent event, Trident trident) {
        if (event.getHitBlock() != null && trident.getShooter() instanceof Player thrower
                && owned.containsKey(thrower.getUniqueId()) && trident.equals(owned.get(thrower.getUniqueId()).thrown)) {
            WeaponSpec spec = WeaponSpec.of(trident);
            if (spec != null) {
                WeaponFx.tridentLanded(trident.getLocation(), spec);
            }
            return;
        }
        if (!(event.getHitEntity() instanceof LivingEntity target) || !(trident.getShooter() instanceof Player player)) {
            return;
        }
        Owned record = owned.get(player.getUniqueId());
        if (record == null || !trident.equals(record.thrown)) {
            return;
        }
        if (target instanceof org.bukkit.entity.Enderman) {
            // An enderman shrugs off trident damage; the mob module turns the throw into a hit of its own,
            // which it can only do when this event is left alone.
            return;
        }
        if (record.pierced.contains(target.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (record.pierceLeft <= 0 || trident.hasDealtDamage() || !api.isDungeonMob(target) || target.isDead()) {
            return;
        }
        record.pierceLeft--;
        record.pierced.add(target.getUniqueId());
        event.setCancelled(true);
        target.damage(TRIDENT_THROW_DAMAGE, DamageSource.builder(DamageType.TRIDENT).withCausingEntity(player)
                .withDirectEntity(trident).build());
        target.getWorld().playSound(target.getLocation(), Sound.ITEM_TRIDENT_HIT, 1f, 1f);
    }

    // ---- hits ---------------------------------------------------------------------------

    /**
     * The weapon behind a hit: the one the projectile carries, or the one in the attacker's hand for a full
     * enough melee swing. Null when no dungeon weapon is behind it (a punch with a bow, a potion in hand).
     */
    private @Nullable WeaponSpec weaponOf(DungeonModule.Hit hit) {
        if (hit.projectile != null) {
            return WeaponSpec.of(hit.projectile);
        }
        WeaponSpec spec = WeaponSpec.of(hit.attacker.getInventory().getItemInMainHand());
        if (spec == null || !spec.family.melee()) {
            return null;
        }
        return hit.damage < MIN_SWING * spec.power() * hit.state.stats.damageFactor() ? null : spec;
    }

    /** Before the hit lands: the ranged multiplier of the tier, 처형 and the burning bonus of 화염 II. */
    void onHit(DungeonModule.Hit hit) {
        WeaponSpec spec = weaponOf(hit);
        lastHit = hit;
        lastSpec = spec;
        if (spec == null) {
            return;
        }
        if (hit.projectile != null) {
            hit.damage *= spec.rangedFactor();
        } else if (spec.family.melee()) {
            hit.damage *= 1 + MELEE_DAMAGE;
        }
        int level = spec.strength() - 1;
        lastExecuted = false;
        if (spec.has(WeaponTrait.EXECUTE)) {
            if (Services.healthFraction(hit.victim) <= WeaponTrait.EXECUTE_BELOW) {
                hit.damage *= 1 + WeaponTrait.EXECUTE_BONUS[level];
                lastExecuted = true;
            }
        }
        if (spec.has(WeaponTrait.FIRE) && hit.victim.getFireTicks() > 0) {
            hit.damage *= 1 + WeaponTrait.FIRE_BONUS[level];
        }
    }

    /** Once the damage is final: the traits that react to a hit. */
    void afterHit(DungeonModule.Hit hit) {
        WeaponSpec spec = hit == lastHit ? lastSpec : null;
        lastHit = null;
        lastSpec = null;
        boolean executed = lastExecuted;
        lastExecuted = false;
        if (spec != null && hit.projectile == null && spec.family.melee() && hit.damage > 0) {
            stanceHeal(hit.attacker, hit.damage * MELEE_HEAL);
        }
        if (hit.damage > 0) {
            hitFx(hit, spec);
        }
        if (spec == null || spec.traits.isEmpty()) {
            return;
        }
        int level = spec.strength() - 1;
        LivingEntity victim = hit.victim;
        boolean boss = api.isBoss(victim);
        if (executed) {
            WeaponFx.execute(hit.attacker, victim, spec);
        }
        if (spec.has(WeaponTrait.FIRE)) {
            victim.setFireTicks(Math.max(victim.getFireTicks(), WeaponTrait.FIRE_TICKS[level]));
            WeaponFx.fire(hit.attacker, victim, spec, WeaponTrait.FIRE_TICKS[level]);
        }
        if (spec.has(WeaponTrait.FROST)) {
            int ticks = WeaponTrait.FROST_TICKS[level];
            int amplifier = WeaponTrait.FROST_AMPLIFIER[level];
            if (boss) {
                ticks = (int) (ticks * BOSS_FACTOR);
                amplifier = 0;
            }
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, amplifier));
            WeaponFx.frost(hit.attacker, victim, spec, ticks);
        }
        if (spec.has(WeaponTrait.KNOCKBACK)) {
            knockBack(hit, spec, (level + 1) * WeaponTrait.KNOCKBACK_PER_LEVEL * (boss ? BOSS_FACTOR : 1));
        }
        if (spec.has(WeaponTrait.BLEED)) {
            bleed(hit.attacker, victim, spec);
            WeaponFx.bleed(hit.attacker, victim, spec, WeaponTrait.BLEED_TICKS);
        }
        if (spec.has(WeaponTrait.CHAIN) && api.random().nextDouble() < WeaponTrait.CHAIN_CHANCE[level]) {
            chain(hit.attacker, victim, spec);
        }
    }

    /**
     * The look of a weapon hit. A melee one is drawn only for a swing at about full gauge (judged by the time
     * since the last one drawn), so a spammed weapon does not pile effects up; the resonance cannon draws its
     * own waves. {@code spec} is null for a hit too weak to count as the weapon's, as a sweep's are.
     */
    private void hitFx(DungeonModule.Hit hit, @Nullable WeaponSpec spec) {
        if (hit.projectile != null) {
            if (spec != null && !hit.projectile.getPersistentDataContainer().has(DungeonKeys.RESONANCE)) {
                WeaponFx.ranged(hit.attacker, hit.victim, hit.projectile, fliesOn(hit), spec);
            }
            return;
        }
        Owned record = owned.get(hit.attacker.getUniqueId());
        if (record == null) {
            return;
        }
        int now = Bukkit.getCurrentTick();
        WeaponSpec held = WeaponSpec.of(hit.attacker.getInventory().getItemInMainHand());
        if (now == record.lastFxTick && held != null && held.family == WeaponFamily.SWORD) {
            WeaponFx.swept(hit.attacker, hit.victim, held);
            return;
        }
        if (spec == null || !spec.family.melee()) {
            return;
        }
        org.bukkit.attribute.AttributeInstance speed = hit.attacker.getAttribute(org.bukkit.attribute.Attribute.ATTACK_SPEED);
        int full = (int) Math.ceil(20 / Math.max(0.1, speed == null ? 4 : speed.getValue()));
        if (now - record.lastFxTick < full * FX_GAUGE) {
            return;
        }
        record.lastFxTick = now;
        WeaponFx.melee(hit.attacker, hit.victim, spec);
    }

    /** Whether the arrow or trident goes through this mob and on. Called once for every mob it hits. */
    private boolean fliesOn(DungeonModule.Hit hit) {
        if (hit.projectile instanceof Trident) {
            Owned record = owned.get(hit.attacker.getUniqueId());
            return record != null && record.pierced.contains(hit.victim.getUniqueId());
        }
        int hits = hit.projectile.getPersistentDataContainer().getOrDefault(PIERCED, PersistentDataType.INTEGER, 0) + 1;
        hit.projectile.getPersistentDataContainer().set(PIERCED, PersistentDataType.INTEGER, hits);
        return hit.projectile instanceof AbstractArrow arrow && hits <= arrow.getPierceLevel();
    }

    /** 근접 태세's healing, at most {@link #MELEE_HEAL_PER_SECOND} a second. */
    private void stanceHeal(Player player, double amount) {
        Owned record = owned.get(player.getUniqueId());
        if (record == null || amount <= 0) {
            return;
        }
        int second = Bukkit.getCurrentTick() / 20;
        if (record.healSecond != second) {
            record.healSecond = second;
            record.healedThisSecond = 0;
        }
        double room = MELEE_HEAL_PER_SECOND - record.healedThisSecond;
        if (room <= 0) {
            return;
        }
        record.healedThisSecond += api.heal(player, Math.min(room, amount));
    }

    /** 흡혈 of the killer's current weapon. Summons and copies give nothing. */
    void onKill(DungeonModule.Kill kill) {
        bleeds.remove(kill.mob().getUniqueId());
        Player killer = kill.killer();
        Owned record = owned.get(killer.getUniqueId());
        if (record == null || !record.spec.has(WeaponTrait.VAMPIRE) || api.isDown(killer)
                || kill.mob().getPersistentDataContainer().has(DungeonKeys.NO_REWARD)) {
            return;
        }
        double healed = api.heal(killer, WeaponTrait.VAMPIRE_HEAL[record.spec.strength() - 1]);
        if (healed > 0) {
            WeaponFx.drain(killer, kill.mob(), record.spec, healed);
        }
    }

    /** Pushes the victim away from where the hit came from, one tick later so it adds to the hit's own push. */
    private void knockBack(DungeonModule.Hit hit, WeaponSpec spec, double strength) {
        LivingEntity victim = hit.victim;
        Vector from;
        if (hit.projectile != null) {
            from = hit.projectile.getVelocity().multiply(-1);
        } else {
            from = hit.attacker.getLocation().toVector().subtract(victim.getLocation().toVector());
        }
        double x = from.getX();
        double z = from.getZ();
        if (x * x + z * z < 1.0E-6) {
            return;
        }
        WeaponFx.push(hit.attacker, victim, spec, -x, -z);
        Bukkit.getScheduler().runTask(api.plugin(), () -> {
            if (victim.isValid() && !victim.isDead()) {
                victim.knockback(strength, x, z);
            }
        });
    }

    private void chain(Player attacker, LivingEntity victim, WeaponSpec spec) {
        int level = spec.strength() - 1;
        double radius = WeaponTrait.CHAIN_RADIUS;
        Location center = victim.getLocation();
        List<LivingEntity> targets = new ArrayList<>();
        for (Entity entity : victim.getNearbyEntities(radius, radius, radius)) {
            if (entity instanceof LivingEntity living && !living.isDead() && api.isDungeonMob(living)
                    && living.getLocation().distanceSquared(center) <= radius * radius) {
                targets.add(living);
            }
        }
        targets.sort(Comparator.comparingDouble(target -> target.getLocation().distanceSquared(center)));
        if (targets.isEmpty()) {
            return;
        }
        List<LivingEntity> struck = targets.subList(0, Math.min(targets.size(), WeaponTrait.CHAIN_TARGETS[level]));
        WeaponFx.chain(attacker, victim, struck, spec);
        for (LivingEntity target : struck) {
            extraDamage(attacker, target, WeaponTrait.CHAIN_DAMAGE[level]);
        }
    }

    /**
     * Trait damage, through {@link DungeonApi#damage} so no trait triggers from it. The target's hit immunity
     * is set aside for it and put back, so it is neither swallowed by a weapon hit nor blocks the next one.
     */
    private void extraDamage(Player source, LivingEntity target, double amount) {
        if (!target.isValid() || target.isDead()) {
            return;
        }
        int immunity = target.getNoDamageTicks();
        double last = target.getLastDamage();
        target.setNoDamageTicks(0);
        api.damage(source, target, amount);
        if (target.isValid() && !target.isDead()) {
            target.setNoDamageTicks(immunity);
            target.setLastDamage(last);
        }
    }

    // ---- bleeding -----------------------------------------------------------------------

    private void bleed(Player attacker, LivingEntity victim, WeaponSpec spec) {
        int level = spec.strength() - 1;
        Bleed bleed = bleeds.get(victim.getUniqueId());
        if (bleed == null) {
            bleed = new Bleed(victim, attacker.getUniqueId());
            bleed.nextDamage = bleedClock + BLEED_INTERVAL;
            bleeds.put(victim.getUniqueId(), bleed);
        }
        bleed.source = attacker.getUniqueId();
        bleed.perSecond = Math.max(bleed.perSecond, WeaponTrait.BLEED_PER_SECOND[level]);
        while (bleed.ends.size() >= WeaponTrait.BLEED_STACKS[level]) {
            bleed.ends.removeFirst();
        }
        bleed.ends.add(bleedClock + WeaponTrait.BLEED_TICKS);
        if (bleedTask == null) {
            bleedTask = Bukkit.getScheduler().runTaskTimer(api.plugin(), this::bleedTick, BLEED_PERIOD, BLEED_PERIOD);
        }
    }

    /** One scheduler for every bleeding mob; it stops itself when nothing bleeds. */
    private void bleedTick() {
        bleedClock += BLEED_PERIOD;
        int now = bleedClock;
        for (Bleed bleed : new ArrayList<>(bleeds.values())) {
            LivingEntity target = bleed.target;
            UUID id = target.getUniqueId();
            Player source = Bukkit.getPlayer(bleed.source);
            if (!target.isValid() || target.isDead() || source == null || api.run(source) == null) {
                bleeds.remove(id);
                continue;
            }
            if (now < bleed.nextDamage) {
                continue;
            }
            bleed.nextDamage = now + BLEED_INTERVAL;
            int stacks = 0;
            for (int end : bleed.ends) {
                if (end >= now) {
                    stacks++;
                }
            }
            bleed.ends.removeIf(end -> end <= now);
            if (bleed.ends.isEmpty()) {
                bleeds.remove(id);
            }
            if (stacks > 0) {
                WeaponFx.bled(source, target, spec(source), stacks);
                extraDamage(source, target, bleed.perSecond * stacks);
            }
        }
        if (bleeds.isEmpty() && bleedTask != null) {
            bleedTask.cancel();
            bleedTask = null;
        }
    }
}
