package moe.mchdf.util.dungeon;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 공명포, the resonance cannon: held right click charges it, letting go once it is charged sends a straight
 * sound wave that goes through every mob on its line and stops at walls. Half a second later an echo runs the
 * same line again at half the damage.
 *
 * <p>The item is an echo shard made usable like a bow ({@link #makeChargeable}): the client then holds it up
 * and reports when it is let go. The wave hits through an unseen arrow that lives only while the damage is
 * dealt, so the core counts it as a ranged weapon hit and every hook (traits, power-ups, cards) runs for it.
 * The arrow is tagged with {@link DungeonKeys#RESONANCE}.
 *
 * <p>Players with the mod are told what happens and see the mod's effects. For everyone else all of it is display
 * entities: shards circling in front of the player while it charges, rings that spring out along the wave, a
 * glowing beam and bursts of shards where it hits.
 */
final class WeaponResonance {

    /** The wave's length before power-ups, and the most 멀리 울림 can stretch it to. */
    static final double BASE_RANGE = 9;
    static final double MAX_RANGE = 21;
    /** At most this many rings and sonic booms are drawn along a wave, however long it is. */
    private static final int MAX_RINGS = 10;
    private static final int MAX_BOOMS = 12;
    static final int ECHO_DELAY_TICKS = 10;
    static final double ECHO_FRACTION = 0.5;
    /** Ticks of holding past a full charge until 과충전 reaches its whole bonus. */
    static final int OVERCHARGE_TICKS = 10;
    private static final Color OVERCHARGE_GLOW = Color.fromRGB(0xF4F7FF);
    /** The shortest charge, however fast the player: 0.75 seconds. */
    static final int MIN_CHARGE_TICKS = 15;
    /** How far outside a mob's box the wave still catches it. */
    private static final double WAVE_RADIUS = 0.35;
    private static final int MAX_TARGETS = 16;

    private static final int ORBS = 5;
    /** Size of the circling shards: when the charge starts, just before it is full, once full, and fully overcharged. */
    private static final float ORB_START = 0.15f;
    private static final float ORB_CHARGED = 0.26f;
    private static final float ORB_READY = 0.32f;
    private static final float ORB_OVERCHARGED = 0.47f;
    private static final double ORBIT_AHEAD = 1.1;
    private static final double ORBIT_DROP = 0.2;
    private static final Color WAVE_GLOW = Color.fromRGB(0x29DFEB);
    private static final Color ECHO_GLOW = Color.fromRGB(0xB57BFF);
    private static final Key SILENT = Key.key("minecraft", "intentionally_empty");
    /** Long enough that holding the item never finishes "using" it. */
    private static final float NEVER_SECONDS = 3600;

    /** One player's charge: the shards circling in front of them. */
    private static final class Charge {
        final List<ItemDisplay> orbs = new ArrayList<>();
        double spin;
        boolean ready;
        /** 과충전 reached its whole bonus; the cue has played. */
        boolean full;
    }

    private final DungeonApi api;
    private final Map<UUID, Charge> charges = new HashMap<>();
    private final BukkitTask task;

    WeaponResonance(DungeonApi api) {
        this.api = api;
        this.task = Bukkit.getScheduler().runTaskTimer(api.plugin(), this::tick, 1, 1);
    }

    /** Lets the item be held up like a bow, silently and without ever being eaten. */
    static void makeChargeable(ItemStack item) {
        item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable()
                .consumeSeconds(NEVER_SECONDS)
                .animation(ItemUseAnimation.BOW)
                .sound(SILENT)
                .hasConsumeParticles(false)
                .build());
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
    }

    /** The wave's length with {@code bonus} blocks added: {@link #BASE_RANGE}, at most {@link #MAX_RANGE}. */
    static double range(double bonus) {
        return Math.clamp(BASE_RANGE + bonus, BASE_RANGE, MAX_RANGE);
    }

    private int chargeTicks(Player player, WeaponSpec spec) {
        PlayerState state = api.state(player);
        return chargeTicks(state == null ? new Stats() : state.stats, spec);
    }

    /**
     * Ticks a player with these stats must charge this cannon: the tier's time, shortened by the attack speed
     * (광전사, 빠른 손 card, 서두름의 가호; not 날랜 손, which is melee only), never below {@link #MIN_CHARGE_TICKS}.
     */
    static int chargeTicks(Stats stats, WeaponSpec spec) {
        double speed = Math.max(-0.5, stats.raw(Stats.Stat.ATTACK_SPEED));
        int ticks = (int) Math.round(spec.family.chargeTicks(spec.tier) / (1 + speed));
        return Math.max(MIN_CHARGE_TICKS, ticks);
    }

    /** The most this player's shot gains from 과충전 (0 without the power-up). */
    private double overchargeBonus(Player player) {
        PlayerState state = api.state(player);
        return state == null ? 0 : Math.max(0, state.stats.raw(Stats.Stat.OVERCHARGE));
    }

    /** How far into 과충전 a hold of {@code held} ticks is, 0 to 1. */
    private static double overchargeShare(int held, int need) {
        return Math.clamp((double) (held - need) / OVERCHARGE_TICKS, 0, 1);
    }

    private static @Nullable WeaponSpec cannon(@Nullable ItemStack item) {
        WeaponSpec spec = WeaponSpec.of(item);
        return spec != null && spec.family == WeaponFamily.RESONANCE ? spec : null;
    }

    // ---- charging -----------------------------------------------------------------------

    private @Nullable WeaponSpec charging(Player player) {
        if (!player.isOnline() || api.run(player) == null || api.isDown(player) || !player.hasActiveItem()) {
            return null;
        }
        if (Services.powerUps != null && Services.powerUps.choosing(player)) {
            return null;
        }
        return cannon(player.getActiveItem());
    }

    private void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            WeaponSpec spec = charging(player);
            Charge charge = charges.get(player.getUniqueId());
            if (spec != null) {
                if (charge == null) {
                    charge = start(player, spec);
                }
                update(player, spec, charge);
            } else if (charge != null) {
                // Let go too early, switched away, went down: the shards scatter.
                cancel(player);
            }
        }
        charges.keySet().removeIf(id -> {
            if (Bukkit.getPlayer(id) != null) {
                return false;
            }
            charges.get(id).orbs.forEach(DisplayFx::remove);
            return true;
        });
    }

    private Charge start(Player player, WeaponSpec spec) {
        Charge charge = new Charge();
        Location center = orbitCenter(player);
        DisplayFx.plainly(player.getWorld(), () -> {
            for (int i = 0; i < ORBS; i++) {
                charge.orbs.add(DisplayFx.orb(center, Material.ECHO_SHARD, ORB_START, null, 2));
            }
        });
        charges.put(player.getUniqueId(), charge);
        WeaponFx.tell(player, spec, "charge", List.of(), chargeTicks(player, spec) / 20.0,
                overchargeBonus(player) > 0 ? OVERCHARGE_TICKS / 20.0 : 0);
        float pitch = (float) Math.clamp(1.0 * WeaponFamily.RESONANCE.chargeTicks(1) / chargeTicks(player, spec), 1, 2);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.6f, pitch);
        return charge;
    }

    private void update(Player player, WeaponSpec spec, Charge charge) {
        int need = chargeTicks(player, spec);
        int used = player.getActiveItemUsedTime();
        double progress = Math.clamp((double) used / need, 0, 1);
        Location center = orbitCenter(player);
        Vector[] basis = DisplayFx.across(player.getEyeLocation().getDirection());
        charge.spin += 0.18 + 0.42 * progress;
        double radius = 0.75 - 0.45 * progress;
        for (int i = 0; i < charge.orbs.size(); i++) {
            ItemDisplay orb = charge.orbs.get(i);
            double angle = charge.spin + Math.PI * 2 * i / charge.orbs.size();
            Vector offset = basis[0].clone().multiply(Math.cos(angle) * radius)
                    .add(basis[1].clone().multiply(Math.sin(angle) * radius));
            if (orb.isValid()) {
                orb.teleport(center.clone().add(offset));
            }
        }
        World world = player.getWorld();
        if (!charge.ready && used >= need) {
            charge.ready = true;
            for (ItemDisplay orb : charge.orbs) {
                DisplayFx.reshape(orb, ORB_READY, WAVE_GLOW, 3);
            }
            world.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 1.6f);
            world.playSound(center, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 0.7f, 1.8f);
            Onlookers.particles(Particle.SCULK_CHARGE_POP, center, 10, 0.2, 0.2, 0.2, 0.05);
        } else if (!charge.ready) {
            if (used % 3 == 0) {
                for (ItemDisplay orb : charge.orbs) {
                    DisplayFx.reshape(orb, (float) (ORB_START + (ORB_CHARGED - ORB_START) * progress), null, 3);
                }
            }
            if (used % 5 == 0) {
                world.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, (float) (0.7 + progress));
            }
        } else {
            double bonus = overchargeBonus(player);
            if (bonus > 0 && !charge.full) {
                double share = overchargeShare(used, need);
                charge.spin += 0.3 * share;
                if (used % 2 == 0) {
                    for (ItemDisplay orb : charge.orbs) {
                        DisplayFx.reshape(orb, (float) (ORB_READY + (ORB_OVERCHARGED - ORB_READY) * share), share >= 1 ? OVERCHARGE_GLOW : WAVE_GLOW, 2);
                    }
                    world.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, (float) (1.2 + 0.8 * share));
                }
                if (share >= 1) {
                    charge.full = true;
                    world.playSound(center, Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 1.8f);
                    world.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 2f);
                    Onlookers.particles(Particle.END_ROD, center, 12, 0.2, 0.2, 0.2, 0.05);
                }
            } else if (used % 4 == 0) {
                Onlookers.particles(bonus > 0 ? Particle.END_ROD : Particle.SCULK_CHARGE_POP, center,
                        2, 0.15, 0.15, 0.15, 0.01);
            }
            if (bonus > 0) {
                player.sendActionBar(overchargeGauge(bonus * overchargeShare(used, need)));
                return;
            }
        }
        if (!ModLink.has(player)) {
            // The mod shows the charge as a ring around the crosshair.
            player.sendActionBar(gauge(progress));
        }
    }

    private static Component overchargeGauge(double gained) {
        return Component.text("과충전 +" + PowerType.percent(gained), NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(" · 떼면 발사", NamedTextColor.AQUA));
    }

    private static Component gauge(double progress) {
        int filled = (int) Math.round(progress * 10);
        if (filled >= 10) {
            return Component.text("공명 완료 · 떼면 발사", NamedTextColor.AQUA);
        }
        return Component.text("공명 ", NamedTextColor.GRAY)
                .append(Component.text("■".repeat(filled), NamedTextColor.AQUA))
                .append(Component.text("■".repeat(10 - filled), NamedTextColor.DARK_GRAY));
    }

    private static Location orbitCenter(Player player) {
        Location eye = player.getEyeLocation();
        return eye.clone().add(eye.getDirection().multiply(ORBIT_AHEAD)).add(0, -ORBIT_DROP, 0);
    }

    /** Ends a charge without a shot: the shards shrink away. */
    void cancel(Player player) {
        Charge charge = charges.remove(player.getUniqueId());
        if (charge == null) {
            return;
        }
        for (ItemDisplay orb : charge.orbs) {
            DisplayFx.fade(orb, 4);
        }
        if (player.isOnline()) {
            player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_BREAK, 0.4f, 0.6f);
            player.sendActionBar(Component.empty());
        }
    }

    // ---- firing -------------------------------------------------------------------------

    /** The player let go: a full charge fires, anything less fizzles. */
    void release(PlayerStopUsingItemEvent event) {
        Player player = event.getPlayer();
        WeaponSpec spec = cannon(event.getItem());
        if (spec == null) {
            return;
        }
        DungeonRun run = api.run(player);
        boolean able = run != null && !api.isDown(player)
                && (Services.powerUps == null || !Services.powerUps.choosing(player));
        int need = chargeTicks(player, spec);
        if (!able || event.getTicksHeldFor() < need) {
            cancel(player);
            return;
        }
        Charge charge = charges.remove(player.getUniqueId());
        List<ItemDisplay> orbs = charge == null ? List.of() : charge.orbs;
        player.sendActionBar(Component.empty());
        double share = overchargeShare(event.getTicksHeldFor(), need);
        fire(player, run, spec, orbs, 1 + overchargeBonus(player) * share, share);
    }

    /** A straight line from the eyes, cut short by the first wall. */
    private record Line(World world, Vector start, Vector direction, double length, @Nullable Block wall) {

        Location at(double distance) {
            return start.clone().add(direction.clone().multiply(distance)).toLocation(world);
        }

        Location end() {
            return at(length);
        }
    }

    /**
     * Sends the wave and, after {@link #ECHO_DELAY_TICKS}, its echo. {@code boost} multiplies both (과충전);
     * {@code overcharged} is how far into 과충전 the hold went, for the look.
     */
    private void fire(Player player, DungeonRun run, WeaponSpec spec, List<ItemDisplay> orbs, double boost,
                      double overcharged) {
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection().normalize();
        PlayerState state = api.state(player);
        double range = range(state == null ? 0 : state.stats.raw(Stats.Stat.RESONANCE_RANGE));
        RayTraceResult blocked = eye.getWorld().rayTraceBlocks(eye, direction, range, FluidCollisionMode.NEVER, true);
        double length = blocked == null ? range : blocked.getHitPosition().distance(eye.toVector());
        Line line = new Line(eye.getWorld(), eye.toVector(), direction, Math.max(0.5, length),
                blocked == null ? null : blocked.getHitBlock());
        if (line.wall() != null) {
            // A cracked secret wall gives way to sound as it does to an arrow.
            api.crackWall(line.wall().getLocation().add(0.5, 0.5, 0.5), 0.5);
        }
        int index = 0;
        for (ItemDisplay orb : orbs) {
            DisplayFx.fling(orb, line.at(Math.min(line.length(), 2 + index * 1.5)), 3 + index);
            index++;
        }
        waveFx(player, spec, line, false, boost > 1 ? overcharged : 0);
        if (boost > 1) {
            overchargeFx(player, line, overcharged);
        }
        hitAlong(player, run, spec, line, false, boost);
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
            if (player.isOnline() && api.run(player) == run && !api.isDown(player)) {
                waveFx(player, spec, line, true, 0);
                hitAlong(player, run, spec, line, true, boost);
            }
        }, ECHO_DELAY_TICKS);
    }

    private void hitAlong(Player player, DungeonRun run, WeaponSpec spec, Line line, boolean echo, double boost) {
        List<LivingEntity> targets = targets(run, line);
        if (targets.isEmpty()) {
            return;
        }
        Location from = line.at(0.3);
        Arrow carrier = line.world().spawn(from, Arrow.class, arrow -> {
            arrow.setPersistent(false);
            arrow.setSilent(true);
            arrow.setGravity(false);
            arrow.setVisibleByDefault(false);
            arrow.setShooter(player);
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            arrow.setVelocity(line.direction().clone());
            arrow.getPersistentDataContainer().set(WeaponSpec.KEY, PersistentDataType.STRING, spec.encode());
            arrow.getPersistentDataContainer().set(DungeonKeys.RESONANCE, PersistentDataType.STRING, echo ? "echo" : "wave");
        });
        double amount = spec.power() * (echo ? ECHO_FRACTION : 1) * boost;
        // A plain player attack through the arrow: not a projectile to the vanilla rules (endermen would dodge
        // it), and not sonic_boom, which witches shrug off. The melee checks also want the player as damager.
        DamageSource source = DamageSource.builder(DamageType.PLAYER_ATTACK).withDirectEntity(carrier)
                .withCausingEntity(player).build();
        try {
            for (LivingEntity target : targets) {
                if (!target.isValid() || target.isDead()) {
                    continue;
                }
                Location chest = target.getLocation().add(0, target.getHeight() * 0.6, 0);
                WeaponFx.tell(player, spec, echo ? "echo_hit" : "hit", List.of(target), line.direction().getX(),
                        line.direction().getY(), line.direction().getZ());
                DisplayFx.plainly(line.world(), () -> DisplayFx.burst(chest,
                        echo ? Material.AMETHYST_SHARD : Material.ECHO_SHARD, echo ? 3 : 5, 0.7, 0.3f));
                Onlookers.particles(Particle.SCULK_CHARGE_POP, chest, echo ? 3 : 6, 0.25, 0.3, 0.25, 0.02);
                // A wave hits everything on its line at once, however recently something else hit them.
                target.setNoDamageTicks(0);
                target.damage(amount, source);
            }
        } finally {
            carrier.remove();
        }
    }

    /** How long before this arrow of the core the player let go: the echo's comes later. 0 for any other projectile. */
    static int echoDelay(Projectile arrow) {
        return "echo".equals(arrow.getPersistentDataContainer().get(DungeonKeys.RESONANCE, PersistentDataType.STRING))
                ? ECHO_DELAY_TICKS : 0;
    }

    /** This entry's mobs the line passes through, and what only the mod shows as something to hit, nearest first. */
    private List<LivingEntity> targets(DungeonRun run, Line line) {
        Vector end = line.start().clone().add(line.direction().clone().multiply(line.length()));
        BoundingBox area = BoundingBox.of(line.start(), end).expand(2);
        List<LivingEntity> found = new ArrayList<>();
        for (Entity entity : line.world().getNearbyEntities(area)) {
            if (!(entity instanceof LivingEntity living) || entity instanceof Player || !living.isValid() || living.isDead()
                    || !api.isDungeonMob(living) && !living.getPersistentDataContainer().has(DungeonKeys.GHOST)) {
                continue;
            }
            Integer owner = living.getPersistentDataContainer().get(DungeonKeys.RUN, PersistentDataType.INTEGER);
            if (owner != null && owner != run.id) {
                continue;
            }
            if (living.getBoundingBox().expand(WAVE_RADIUS).rayTrace(line.start(), line.direction(), line.length()) != null) {
                found.add(living);
            }
        }
        found.sort(Comparator.comparingDouble(living -> living.getLocation().toVector().distanceSquared(line.start())));
        return found.size() > MAX_TARGETS ? new ArrayList<>(found.subList(0, MAX_TARGETS)) : found;
    }

    /** A wave's look and sound. {@code overcharged} is how far into 과충전 it was held, 0 without. */
    private static void waveFx(Player player, WeaponSpec spec, Line line, boolean echo, double overcharged) {
        Vector start = line.start();
        Vector direction = line.direction();
        WeaponFx.tell(player, spec, echo ? "echo" : "wave", List.of(), start.getX(), start.getY(), start.getZ(),
                direction.getX(), direction.getY(), direction.getZ(), line.length(), overcharged);
        DisplayFx.plainly(line.world(), () -> drawWave(line, echo));
        World world = line.world();
        if (echo) {
            Location middle = line.at(line.length() / 2);
            world.playSound(middle, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.45f, 1.9f);
            world.playSound(middle, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 1.4f);
        } else {
            Location at = player.getLocation();
            world.playSound(at, Sound.ENTITY_WARDEN_SONIC_BOOM, 1f, 1.3f);
            world.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 0.8f);
        }
    }

    /**
     * The look of a wave without the mod: a glowing beam down the line with a bright core, rings of shards springing
     * out one after another as the sound travels, the warden's sonic boom along the way and shards bursting off the
     * wall it stops at. The echo is the same in violet and smaller.
     */
    private static void drawWave(Line line, boolean echo) {
        Location from = line.at(0.6);
        Location end = line.end();
        Color glow = echo ? ECHO_GLOW : WAVE_GLOW;
        Material shard = echo ? Material.AMETHYST_SHARD : Material.ECHO_SHARD;
        if (line.length() > 0.8) {
            DisplayFx.beam(from, end, echo ? Material.PURPLE_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS, glow,
                    echo ? 0.32f : 0.5f, echo ? 1 : 2);
            DisplayFx.beam(from, end, echo ? Material.AMETHYST_BLOCK : Material.SEA_LANTERN, null,
                    echo ? 0.08f : 0.14f, echo ? 1 : 3);
        }
        double step = Math.max(1.5, line.length() / MAX_RINGS);
        for (double distance = 1.2; distance <= line.length(); distance += step) {
            double radius = (echo ? 0.45 : 0.6) + Math.min(distance, 15) * 0.03;
            DisplayFx.ring(line.at(distance), line.direction(), radius, shard, echo ? 5 : 6, echo ? 0.26f : 0.34f,
                    (int) Math.min(12, distance / 3.5));
        }
        double boomStep = Math.max(echo ? 3 : 2, line.length() / (echo ? MAX_BOOMS / 2 : MAX_BOOMS));
        for (double distance = 1.5; distance <= line.length(); distance += boomStep) {
            Onlookers.particles(Particle.SONIC_BOOM, line.at(distance), 1, 0, 0, 0, 0);
        }
        if (line.wall() != null) {
            DisplayFx.burst(end, shard, echo ? 4 : 7, 0.9, 0.3f);
            Onlookers.particles(Particle.BLOCK, end, 14, 0.2, 0.2, 0.2, 1, line.wall().getBlockData());
        }
    }

    /** An overcharged shot: white rings burst out at the muzzle, more and wider the longer it was held. */
    private static void overchargeFx(Player player, Line line, double share) {
        int rings = share >= 1 ? 3 : share >= 0.5 ? 2 : 1;
        DisplayFx.plainly(line.world(), () -> {
            for (int i = 0; i < rings; i++) {
                double distance = Math.min(line.length(), 1 + i * 0.8);
                DisplayFx.ring(line.at(distance), line.direction(), 0.9 + 0.5 * i + 0.4 * share, Material.END_ROD,
                        8, 0.3f, i);
            }
        });
        World world = line.world();
        Location at = player.getLocation();
        world.playSound(at, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.8f, (float) (0.9 - 0.2 * share));
        if (share >= 1) {
            world.playSound(at, Sound.ITEM_TRIDENT_THUNDER, 0.5f, 1.6f);
        }
    }

    void shutdown() {
        task.cancel();
        for (Charge charge : charges.values()) {
            charge.orbs.forEach(DisplayFx::remove);
        }
        charges.clear();
    }
}
