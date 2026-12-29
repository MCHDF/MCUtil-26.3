package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.Wire;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * How the players' weapons look when they hit, for show only. Players with the mod are told what happened
 * ({@link Wire.WeaponFx}) and see the mod's effects. For everyone else it is drawn with {@link DisplayFx}, and the
 * look grows with the tier: tiers 1-2 leave a few chips, 3-4 add the weapon's own trail, 5-6 make it glow in the
 * tier's colour and tier 6 adds a ring. The traits each get a touch of their own. The resonance cannon draws
 * itself ({@link WeaponResonance}).
 */
final class WeaponFx {

    /** Block of a sword's or axe's swing trail, and its glow, by tier. */
    private static final Material[] BLADE = {Material.LIGHT_GRAY_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS,
            Material.YELLOW_STAINED_GLASS, Material.ORANGE_STAINED_GLASS, Material.RED_STAINED_GLASS,
            Material.MAGENTA_STAINED_GLASS};
    private static final @Nullable Color[] GLOW = {null, null, null, null, Color.fromRGB(0xFF4040),
            Color.fromRGB(0xFF66E0)};
    /** Item of a projectile's trail and of the chips where a hit lands, by tier. */
    private static final Material[] MOTE = {Material.FLINT, Material.LAPIS_LAZULI, Material.GOLD_NUGGET,
            Material.BLAZE_POWDER, Material.REDSTONE, Material.AMETHYST_SHARD};

    private WeaponFx() {
    }

    /** 0 for tiers 1-2, 1 for 3-4, 2 for 5-6. */
    private static int grade(int tier) {
        return tier <= 2 ? 0 : tier <= 4 ? 1 : 2;
    }

    private static Location chest(LivingEntity entity) {
        return entity.getLocation().add(0, entity.getHeight() * 0.6, 0);
    }

    // ---- for the mod --------------------------------------------------------------------

    /** Tells everyone near who has the mod. What the numbers of each act mean is in the mod's docs/weapons.md. */
    static void tell(Player player, WeaponSpec spec, String act, List<? extends Entity> mobs, double... n) {
        List<Double> numbers = new ArrayList<>(n.length);
        for (double number : n) {
            numbers.add(Math.round(number * 1000) / 1000.0);
        }
        Onlookers.tell(player, new Wire.WeaponFx(player.getEntityId(), spec.family.id, spec.tier, act,
                mobs.stream().map(Entity::getEntityId).toList(), numbers));
    }

    // ---- hits ---------------------------------------------------------------------------

    /** A full melee hit of a sword, an axe or a trident in the hand. */
    static void melee(Player attacker, LivingEntity victim, WeaponSpec spec) {
        Vector direction = attacker.getEyeLocation().getDirection();
        tell(attacker, spec, "hit", List.of(victim), direction.getX(), direction.getY(), direction.getZ());
        DisplayFx.plainly(victim.getWorld(), () -> drawMelee(attacker, victim, spec));
    }

    /** A mob the same swing has caught besides the one it struck. Vanilla's own sweep shows it to everyone without the mod. */
    static void swept(Player attacker, LivingEntity victim, WeaponSpec spec) {
        Vector direction = attacker.getEyeLocation().getDirection();
        tell(attacker, spec, "hit", List.of(victim), direction.getX(), direction.getY(), direction.getZ());
    }

    private static void drawMelee(Player attacker, LivingEntity victim, WeaponSpec spec) {
        int tier = spec.tier;
        int grade = grade(tier);
        Material blade = BLADE[tier - 1];
        Color glow = GLOW[tier - 1];
        Location chest = chest(victim);
        Vector look = attacker.getEyeLocation().getDirection().setY(0);
        if (look.lengthSquared() < 1.0E-4) {
            look = victim.getLocation().toVector().subtract(attacker.getLocation().toVector()).setY(0);
        }
        switch (spec.family) {
            case SWORD -> {
                if (grade >= 1) {
                    DisplayFx.sweep(attacker.getLocation(), look, 2.4, Math.toRadians(55), blade, glow);
                }
                DisplayFx.burst(chest, MOTE[tier - 1], 2 + grade * 2, 0.5, 0.22f);
            }
            case AXE -> {
                DisplayFx.debris(victim.getLocation(), 0.8 + grade * 0.4, Material.COBBLESTONE, 2 + grade * 2);
                if (grade >= 1) {
                    DisplayFx.shockwave(victim.getLocation(), 1.4 + grade * 0.4, blade, glow);
                }
            }
            case TRIDENT -> {
                if (grade >= 1) {
                    Location from = attacker.getEyeLocation().add(0, -0.4, 0);
                    Location to = chest.clone().add(look.clone().normalize().multiply(0.8));
                    DisplayFx.beam(from, to, Material.PRISMARINE, glow == null ? Color.AQUA : glow, 0.12f, 1);
                }
                DisplayFx.burst(chest, Material.PRISMARINE_SHARD, 2 + grade * 2, 0.5, 0.22f);
            }
            default -> {
            }
        }
        if (tier >= 6) {
            DisplayFx.pulse(victim.getLocation(), 1.6, blade, glow);
        }
    }

    /** An arrow or a thrown trident of the player landed on a mob; {@code through} if it flies on behind it. */
    static void ranged(Player attacker, LivingEntity victim, Entity projectile, boolean through, WeaponSpec spec) {
        Location at = projectile.getLocation();
        Vector direction = projectile.getVelocity();
        if (direction.lengthSquared() > 1.0E-6) {
            direction.normalize();
        }
        tell(attacker, spec, "hit", List.of(victim, projectile), direction.getX(), direction.getY(), direction.getZ(),
                at.getX(), at.getY(), at.getZ(), through ? 1 : 0);
        DisplayFx.plainly(victim.getWorld(), () -> {
            int tier = spec.tier;
            int grade = grade(tier);
            Material chip = spec.family == WeaponFamily.TRIDENT ? Material.PRISMARINE_SHARD : MOTE[tier - 1];
            DisplayFx.burst(chest(victim), chip, 2 + grade * 2, 0.6, 0.22f);
            if (tier >= 6) {
                DisplayFx.pulse(victim.getLocation(), 1.6, BLADE[tier - 1], GLOW[tier - 1]);
            }
        });
    }

    /** An arrow has left the bow. One from a bow drawn all the way leaves a trail. */
    static void shot(Player player, AbstractArrow arrow, WeaponSpec spec) {
        tell(player, spec, "shot", List.of(arrow), arrow.isCritical() ? 1 : 0);
        if (arrow.isCritical()) {
            trail(arrow, MOTE[spec.tier - 1], spec);
        }
    }

    /** A thrown trident leaves a trail while it flies. */
    static void thrown(Player player, Trident trident, WeaponSpec spec) {
        tell(player, spec, "thrown", List.of(trident));
        trail(trident, Material.PRISMARINE_CRYSTALS, spec);
    }

    private static void trail(Entity projectile, Material mote, WeaponSpec spec) {
        DisplayFx.plainly(projectile.getWorld(), () -> DisplayFx.trail(projectile, mote, 0.16f + 0.04f * grade(spec.tier), 40));
    }

    /** A thrown trident came down on the floor or a wall: a little ring of water where it struck. The mod sees that itself. */
    static void tridentLanded(Location at, WeaponSpec spec) {
        DisplayFx.plainly(at.getWorld(), () -> {
            int grade = grade(spec.tier);
            if (grade >= 1) {
                DisplayFx.pulse(at, 1 + grade * 0.5, Material.LIGHT_BLUE_STAINED_GLASS,
                        GLOW[spec.tier - 1] == null ? Color.AQUA : GLOW[spec.tier - 1]);
            }
            DisplayFx.burst(at.clone().add(0, 0.3, 0), Material.PRISMARINE_SHARD, 3 + grade * 2, 0.7, 0.22f);
        });
    }

    // ---- traits -------------------------------------------------------------------------

    /** 화염: the victim burns for so many ticks. */
    static void fire(Player attacker, LivingEntity victim, WeaponSpec spec, int ticks) {
        tell(attacker, spec, "fire", List.of(victim), ticks / 20.0);
        DisplayFx.plainly(victim.getWorld(), () -> DisplayFx.burst(chest(victim), Material.BLAZE_POWDER, 2 + spec.strength() * 2, 0.7, 0.26f));
    }

    /** 냉기: the victim is slowed for so many ticks. */
    static void frost(Player attacker, LivingEntity victim, WeaponSpec spec, int ticks) {
        tell(attacker, spec, "frost", List.of(victim), ticks / 20.0);
        Onlookers.particles(Particle.SNOWFLAKE, victim.getLocation().add(0, victim.getHeight() / 2, 0), 6, 0.3, 0.4, 0.3, 0.01);
        DisplayFx.plainly(victim.getWorld(), () -> DisplayFx.burst(chest(victim), Material.ICE, 2 + spec.strength(), 0.6, 0.28f));
    }

    /** 출혈: the victim bleeds for so many ticks from now. */
    static void bleed(Player attacker, LivingEntity victim, WeaponSpec spec, int ticks) {
        tell(attacker, spec, "bleed", List.of(victim), ticks / 20.0);
        DisplayFx.plainly(victim.getWorld(), () -> DisplayFx.burst(chest(victim), Material.REDSTONE, 2 + spec.strength(), 0.5, 0.22f));
    }

    /** 출혈: the wounds hurt once more. */
    static void bled(Player attacker, LivingEntity victim, WeaponSpec spec, int stacks) {
        tell(attacker, spec, "bled", List.of(victim), stacks);
        Onlookers.particles(Particle.DAMAGE_INDICATOR, victim.getLocation().add(0, victim.getHeight() / 2, 0), stacks, 0.2, 0.3, 0.2, 0.05);
    }

    /** 넉백: the victim is thrown along x and z. */
    static void push(Player attacker, LivingEntity victim, WeaponSpec spec, double x, double z) {
        double length = Math.hypot(x, z);
        tell(attacker, spec, "push", List.of(victim), x / length, 0, z / length);
    }

    /**
     * 연쇄 번개: a crackling line from the struck mob to each one the lightning jumps to, and a bolt from above. The mod
     * draws the lines alone, so its players get only the thunder of the bolts.
     */
    static void chain(Player attacker, LivingEntity from, List<LivingEntity> to, WeaponSpec spec) {
        List<Entity> all = new ArrayList<>(to);
        all.addFirst(from);
        tell(attacker, spec, "chain", all);
        List<Player> modded = Onlookers.withMod(from.getWorld());
        for (LivingEntity target : to) {
            Entity bolt = target.getWorld().strikeLightningEffect(target.getLocation());
            modded.forEach(viewer -> viewer.hideEntity(DisplayFx.plugin(), bolt));
            DisplayFx.plainly(from.getWorld(), () -> DisplayFx.beam(chest(from), chest(target), Material.LIGHT_BLUE_CONCRETE,
                    Color.fromRGB(0x9FE8FF), 0.07f, 3));
            Onlookers.particles(Particle.ELECTRIC_SPARK, chest(target), 8, 0.2, 0.3, 0.2, 0.05);
        }
        for (Player viewer : modded) {
            viewer.playSound(from.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.5f, 0.8f);
            viewer.playSound(from.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 1.1f);
        }
    }

    /** 처형: the low-health bonus landed. */
    static void execute(Player attacker, LivingEntity victim, WeaponSpec spec) {
        tell(attacker, spec, "execute", List.of(victim));
        DisplayFx.plainly(victim.getWorld(), () -> {
            DisplayFx.pulse(victim.getLocation(), 1.3, Material.REDSTONE_BLOCK, Color.fromRGB(0xFF2020));
            DisplayFx.burst(chest(victim), Material.REDSTONE, 4, 0.6, 0.24f);
        });
    }

    /** 흡혈: a kill gave its killer health back. */
    static void drain(Player killer, LivingEntity mob, WeaponSpec spec, double healed) {
        tell(killer, spec, "drain", List.of(mob), healed);
        Onlookers.particles(Particle.HEART, killer.getLocation().add(0, 2, 0), 1, 0, 0, 0, 1);
    }
}
