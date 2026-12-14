package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * What the eight relics do and how one is carried: a single relic in the off hand, used with the swap-hands
 * key, its cooldown shown by the vanilla item cooldown of the relic's own group.
 */
final class RelicUse {

    /** Launch speed of the dash; with a small hop this carries about six blocks. */
    static final double DASH_SPEED = 1.5;
    static final double DASH_LIFT = 0.25;
    /** Ticks after the launch during which mobs in the way are hit. */
    static final int DASH_TICKS = 8;
    static final double DASH_REACH = 1.6;
    static final double DASH_POWER = 1;
    static final double GUST_RADIUS = 5;
    static final double GUST_PUSH = 1.6;
    static final double GUST_LIFT = 0.45;
    /** Bosses are only nudged. */
    static final double GUST_BOSS_FACTOR = 0.3;
    static final double ECHO_RADIUS = 8;
    static final double ECHO_POWER = 0.8;
    static final int ECHO_GLOW_TICKS = 200;
    static final int THORN_TICKS = 60;
    static final double THORN_BLOCK = 0.5;
    static final int TEAR_TICKS = 100;
    static final double TEAR_LIFESTEAL = 0.3;
    static final String IDOL_SOURCE = "treasure:idol";
    static final double IDOL_SILVER = 0.2;
    static final double IDOL_COST = 30;
    /** What the idol shows as its cooldown while it is spent for the room. */
    static final int IDOL_LOCK_TICKS = 20 * 60 * 30;
    static final double CLOCK_RADIUS = 8;
    static final int CLOCK_TICKS = 60;
    static final int CLOCK_BOSS_TICKS = 20;
    static final double ROD_RANGE = 24;
    static final int ROD_STRIKES = 3;
    static final int ROD_STRIKE_GAP = 8;
    static final double ROD_RADIUS = 2;
    static final double ROD_POWER = 2;

    private final DungeonApi api;
    private final TreasureModule module;
    /** Mobs stopped by the clock and the tick their AI comes back. */
    private final Map<LivingEntity, Integer> frozen = new IdentityHashMap<>();

    RelicUse(DungeonApi api, TreasureModule module) {
        this.api = api;
        this.module = module;
    }

    /** The relic in the player's off hand, or null. */
    static @Nullable RelicType held(Player player) {
        return RelicType.of(player.getInventory().getItemInOffHand());
    }

    /**
     * Puts the relic into the off hand (null empties it) and returns the one that was there. The idol's
     * silver bonus follows the hand; a relic's remaining cooldown stays with the relic.
     */
    @Nullable RelicType equip(Player player, @Nullable RelicType type) {
        RelicType previous = held(player);
        ItemStack item = type == null ? null : type.item();
        player.getInventory().setItemInOffHand(item);
        PlayerState state = api.state(player);
        if (state != null) {
            state.stats.set(IDOL_SOURCE, Stats.Stat.SILVER, type == RelicType.GREED_IDOL ? IDOL_SILVER : 0);
        }
        if (type != null && type.cooldown > 0) {
            int left = module.profile(player).relicReady.getOrDefault(type, 0) - Bukkit.getCurrentTick();
            player.setCooldown(type.group, Math.max(0, left));
        }
        if (type == RelicType.GREED_IDOL) {
            module.profile(player).idolLocked = false;
            player.setCooldown(type.group, 0);
        }
        return previous;
    }

    /** The swap-hands key was pressed with a relic in the off hand. */
    void activate(Player player, DungeonRun run, PlayerState state, TreasurePlayer profile, RelicType type, int now) {
        if (type == RelicType.GREED_IDOL) {
            idol(player, run, profile);
            return;
        }
        int ready = profile.relicReady.getOrDefault(type, 0);
        if (now < ready) {
            player.sendActionBar(Component.text(type.label + ": " + ((ready - now + 19) / 20) + "초 남았어요.",
                    NamedTextColor.GRAY));
            return;
        }
        boolean used = switch (type) {
            case CHARGE_HORN -> dash(player, run);
            case GUST_ROD -> gust(player);
            case ECHO_SHARD -> echo(player);
            case THORN_SHELL -> {
                profile.thornsUntil = now + THORN_TICKS;
                player.getWorld().playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_TURTLE, 1f, 0.8f);
                player.sendActionBar(Component.text("3초 동안 피해를 막고 되돌려줘요.", NamedTextColor.AQUA));
                yield true;
            }
            case BLOOD_TEAR -> {
                profile.tearUntil = now + TEAR_TICKS;
                player.getWorld().playSound(player.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.8f, 1.4f);
                player.sendActionBar(Component.text("5초 동안 주는 피해로 체력을 회복해요.", NamedTextColor.RED));
                yield true;
            }
            case STOPPED_CLOCK -> clock(player, now);
            case LIGHTNING_ROD -> rod(player, run);
            default -> false;
        };
        if (used) {
            int ticks = type.cooldown * 20;
            profile.relicReady.put(type, now + ticks);
            player.setCooldown(type.group, ticks);
        }
    }

    private boolean dash(Player player, DungeonRun run) {
        Vector direction = player.getLocation().getDirection().setY(0);
        if (direction.lengthSquared() < 1.0E-4) {
            return false;
        }
        direction.normalize();
        player.setVelocity(direction.clone().multiply(DASH_SPEED).setY(DASH_LIFT));
        player.setFallDistance(0);
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 0.7f, 1.5f);
        double damage = api.weaponPower(player) * DASH_POWER;
        new BukkitRunnable() {
            private final Set<LivingEntity> struck = new HashSet<>();
            private int age;

            @Override
            public void run() {
                if (age++ >= DASH_TICKS || !player.isOnline() || api.run(player) != run || api.isDown(player)) {
                    cancel();
                    return;
                }
                player.getWorld().spawnParticle(Particle.CLOUD, player.getLocation().add(0, 0.6, 0), 4, 0.2, 0.2, 0.2, 0.01);
                for (LivingEntity mob : module.mobsNear(player.getLocation(), DASH_REACH)) {
                    if (struck.add(mob)) {
                        api.damage(player, mob, damage);
                        if (mob.isValid() && !api.isBoss(mob)) {
                            mob.setVelocity(direction.clone().multiply(0.9).setY(0.35));
                        }
                    }
                }
            }
        }.runTaskTimer(api.plugin(), 0, 1);
        return true;
    }

    private boolean gust(Player player) {
        Location at = player.getLocation();
        at.getWorld().spawnParticle(Particle.GUST, at.clone().add(0, 1, 0), 6, 1.5, 0.5, 1.5, 0);
        at.getWorld().playSound(at, Sound.ENTITY_BREEZE_WIND_BURST, 1f, 1f);
        for (LivingEntity mob : module.mobsNear(at, GUST_RADIUS)) {
            Vector away = mob.getLocation().toVector().subtract(at.toVector()).setY(0);
            if (away.lengthSquared() < 1.0E-4) {
                away = at.getDirection().setY(0);
            }
            if (away.lengthSquared() < 1.0E-4) {
                away = new Vector(1, 0, 0);
            }
            double factor = api.isBoss(mob) ? GUST_BOSS_FACTOR : 1;
            mob.setVelocity(away.normalize().multiply(GUST_PUSH * factor).setY(GUST_LIFT * factor));
        }
        return true;
    }

    private boolean echo(Player player) {
        Location at = player.getLocation();
        at.getWorld().spawnParticle(Particle.SONIC_BOOM, at.clone().add(0, 1, 0), 1);
        at.getWorld().playSound(at, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.7f, 1.3f);
        Room room = api.room(player);
        if (room != null) {
            for (LivingEntity mob : module.mobsNear(room.center(), Room.SIZE)) {
                if (room.boxContains(mob.getLocation())) {
                    mob.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, ECHO_GLOW_TICKS, 0, false, false));
                }
            }
        }
        double damage = api.weaponPower(player) * ECHO_POWER;
        for (LivingEntity mob : module.mobsNear(at, ECHO_RADIUS)) {
            if (room == null) {
                mob.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, ECHO_GLOW_TICKS, 0, false, false));
            }
            api.damage(player, mob, damage);
        }
        return true;
    }

    private void idol(Player player, DungeonRun run, TreasurePlayer profile) {
        Room room = api.room(player);
        if (room == null) {
            api.error(player, "탐욕의 우상은 방 안에서만 쓸 수 있어요.");
            return;
        }
        if (profile.idolRooms.contains(room)) {
            player.sendActionBar(Component.text("탐욕의 우상은 방마다 한 번만 쓸 수 있어요.", NamedTextColor.GRAY));
            return;
        }
        if (player.getHealth() >= api.maxHealth(player)) {
            player.sendActionBar(Component.text("체력이 이미 가득해요.", NamedTextColor.GRAY));
            return;
        }
        int cost = Depth.silver(IDOL_COST, run.depth);
        if (!api.spendSilver(player, cost)) {
            api.error(player, "은화가 모자라요. " + cost + "은화가 필요해요.");
            return;
        }
        profile.idolRooms.add(room);
        api.heal(player, api.maxHealth(player));
        player.getWorld().spawnParticle(Particle.HEART, player.getLocation().add(0, 1.2, 0), 8, 0.4, 0.4, 0.4, 0);
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.8f);
        api.info(player, "탐욕의 우상에 " + cost + "은화를 바치고 체력을 모두 회복했어요.");
    }

    private boolean clock(Player player, int now) {
        Location at = player.getLocation();
        at.getWorld().playSound(at, Sound.BLOCK_BELL_RESONATE, 1f, 1.6f);
        at.getWorld().spawnParticle(Particle.END_ROD, at.clone().add(0, 1, 0), 60, CLOCK_RADIUS / 2, 0.8, CLOCK_RADIUS / 2, 0.01);
        for (LivingEntity mob : module.mobsNear(at, CLOCK_RADIUS)) {
            int until = now + (api.isBoss(mob) ? CLOCK_BOSS_TICKS : CLOCK_TICKS);
            Integer already = frozen.get(mob);
            if (already != null) {
                frozen.put(mob, Math.max(already, until));
            } else if (mob.hasAI()) {
                mob.setAI(false);
                frozen.put(mob, until);
            }
        }
        return true;
    }

    private boolean rod(Player player, DungeonRun run) {
        Location eye = player.getEyeLocation();
        RayTraceResult hit = player.getWorld().rayTrace(eye, eye.getDirection(), ROD_RANGE, FluidCollisionMode.NEVER, true,
                0.3, api::isDungeonMob);
        if (hit == null) {
            api.error(player, "바라보는 곳이 너무 멀어요.");
            return false;
        }
        World world = player.getWorld();
        Location at = hit.getHitEntity() != null ? hit.getHitEntity().getLocation() : hit.getHitPosition().toLocation(world);
        new BukkitRunnable() {
            private int strikes;

            @Override
            public void run() {
                if (strikes++ >= ROD_STRIKES || !player.isOnline() || api.run(player) != run) {
                    cancel();
                    return;
                }
                world.strikeLightningEffect(at);
                double damage = api.weaponPower(player) * ROD_POWER;
                for (LivingEntity mob : module.mobsNear(at, ROD_RADIUS)) {
                    api.damage(player, mob, damage);
                }
            }
        }.runTaskTimer(api.plugin(), 0, ROD_STRIKE_GAP);
        return true;
    }

    /** Half of the damage is blocked while the shell is up; the blocked part goes back to the attacker. */
    void onHurt(DungeonModule.Hurt hurt, TreasurePlayer profile, int now) {
        if (now >= profile.thornsUntil || hurt.damage <= 0) {
            return;
        }
        double blocked = hurt.damage * THORN_BLOCK;
        hurt.damage -= blocked;
        LivingEntity attacker = hurt.attacker;
        if (attacker != null && attacker.isValid() && !attacker.isDead() && api.isDungeonMob(attacker)) {
            api.damage(hurt.victim, attacker, blocked);
        }
    }

    /** Weapon hits heal while the tear is active. */
    void afterHit(DungeonModule.Hit hit, TreasurePlayer profile, int now) {
        if (now >= profile.tearUntil || hit.damage <= 0) {
            return;
        }
        // A boss keeps its health in its own pool, so only an ordinary mob's health caps the heal.
        double dealt = api.isBoss(hit.victim) ? hit.damage : Math.min(hit.damage, hit.victim.getHealth());
        api.heal(hit.attacker, dealt * TEAR_LIFESTEAL);
    }

    /** Keeps the idol's bonus and its once-a-room display in step with the off hand and the room. */
    void tickPlayer(Player player, PlayerState state, TreasurePlayer profile) {
        boolean idol = held(player) == RelicType.GREED_IDOL;
        if (state.stats.has(IDOL_SOURCE) != idol) {
            state.stats.set(IDOL_SOURCE, Stats.Stat.SILVER, idol ? IDOL_SILVER : 0);
        }
        if (idol) {
            Room room = api.room(player);
            boolean locked = room != null && profile.idolRooms.contains(room);
            if (locked != profile.idolLocked) {
                profile.idolLocked = locked;
                player.setCooldown(RelicType.GREED_IDOL.group, locked ? IDOL_LOCK_TICKS : 0);
            }
        }
    }

    /** Gives stopped mobs their AI back when their time is up. */
    void tick(int now) {
        for (Iterator<Map.Entry<LivingEntity, Integer>> it = frozen.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<LivingEntity, Integer> entry = it.next();
            if (!entry.getKey().isValid()) {
                it.remove();
            } else if (now >= entry.getValue()) {
                entry.getKey().setAI(true);
                it.remove();
            }
        }
    }

    void shutdown() {
        for (LivingEntity mob : frozen.keySet()) {
            if (mob.isValid()) {
                mob.setAI(true);
            }
        }
        frozen.clear();
    }
}
