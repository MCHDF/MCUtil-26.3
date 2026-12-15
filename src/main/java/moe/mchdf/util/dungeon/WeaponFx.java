package moe.mchdf.util.dungeon;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

/**
 * How the players' weapons look when they hit: drawn with {@link DisplayFx}, for show only. The look grows with
 * the tier: tiers 1-2 leave a few chips, 3-4 add the weapon's own trail, 5-6 make it glow in the tier's colour
 * and tier 6 adds a ring. The traits each get a touch of their own. The resonance cannon draws itself
 * ({@link WeaponResonance}).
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

    // ---- hits ---------------------------------------------------------------------------

    /** A full melee hit of a sword, an axe or a trident in the hand. */
    static void melee(Player attacker, LivingEntity victim, WeaponSpec spec) {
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

    /** An arrow or a thrown trident of the player landed on a mob. */
    static void ranged(LivingEntity victim, WeaponSpec spec) {
        int tier = spec.tier;
        int grade = grade(tier);
        Location chest = chest(victim);
        Material chip = spec.family == WeaponFamily.TRIDENT ? Material.PRISMARINE_SHARD : MOTE[tier - 1];
        DisplayFx.burst(chest, chip, 2 + grade * 2, 0.6, 0.22f);
        if (tier >= 6) {
            DisplayFx.pulse(victim.getLocation(), 1.6, BLADE[tier - 1], GLOW[tier - 1]);
        }
    }

    /** A bow's full-draw arrow or a thrown trident leaves a trail of its tier while it flies. */
    static void launched(Entity projectile, WeaponSpec spec) {
        boolean trident = spec.family == WeaponFamily.TRIDENT;
        float size = 0.16f + 0.04f * grade(spec.tier);
        DisplayFx.trail(projectile, trident ? Material.PRISMARINE_CRYSTALS : MOTE[spec.tier - 1], size, 40);
    }

    /** A thrown trident came down on the floor or a wall: a little ring of water where it struck. */
    static void tridentLanded(Location at, WeaponSpec spec) {
        int grade = grade(spec.tier);
        if (grade >= 1) {
            DisplayFx.pulse(at, 1 + grade * 0.5, Material.LIGHT_BLUE_STAINED_GLASS,
                    GLOW[spec.tier - 1] == null ? Color.AQUA : GLOW[spec.tier - 1]);
        }
        DisplayFx.burst(at.clone().add(0, 0.3, 0), Material.PRISMARINE_SHARD, 3 + grade * 2, 0.7, 0.22f);
    }

    // ---- traits -------------------------------------------------------------------------

    static void fire(LivingEntity victim, int strength) {
        DisplayFx.burst(chest(victim), Material.BLAZE_POWDER, 2 + strength * 2, 0.7, 0.26f);
    }

    static void frost(LivingEntity victim, int strength) {
        DisplayFx.burst(chest(victim), Material.ICE, 2 + strength, 0.6, 0.28f);
    }

    static void bleed(LivingEntity victim, int strength) {
        DisplayFx.burst(chest(victim), Material.REDSTONE, 2 + strength, 0.5, 0.22f);
    }

    /** 연쇄 번개: a crackling line from the struck mob to each one the lightning jumps to. */
    static void chain(LivingEntity from, LivingEntity to) {
        DisplayFx.beam(chest(from), chest(to), Material.LIGHT_BLUE_CONCRETE, Color.fromRGB(0x9FE8FF), 0.07f, 3);
        from.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, chest(to), 8, 0.2, 0.3, 0.2, 0.05);
    }

    /** 처형: the low-health bonus landed. */
    static void execute(LivingEntity victim) {
        DisplayFx.pulse(victim.getLocation(), 1.3, Material.REDSTONE_BLOCK, Color.fromRGB(0xFF2020));
        DisplayFx.burst(chest(victim), Material.REDSTONE, 4, 0.6, 0.24f);
    }
}
