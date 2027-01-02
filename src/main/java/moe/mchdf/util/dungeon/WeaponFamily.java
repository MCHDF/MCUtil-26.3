package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.Wire;
import org.bukkit.Material;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The five weapon families and their numbers per tier (index 0 is tier 1 낡은, 5 is tier 6 태초의). Damage is in
 * half hearts. Melee families get their damage and attack speed as attribute modifiers on the item; a thrown
 * trident multiplies the vanilla 8, the resonance cannon's sound wave deals the table's number to everything on
 * its line ({@link WeaponResonance}), and each of the six daggers deals a share of it ({@link WeaponDaggers}).
 */
enum WeaponFamily {
    SWORD("sword", "검",
            new Material[]{Material.STONE_SWORD, Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.NETHERITE_SWORD,
                    Material.NETHERITE_SWORD, Material.NETHERITE_SWORD},
            new double[]{5.5, 7, 9, 11, 13.5, 16}, 1.6, null),
    AXE("axe", "도끼",
            new Material[]{Material.STONE_AXE, Material.IRON_AXE, Material.DIAMOND_AXE, Material.NETHERITE_AXE,
                    Material.NETHERITE_AXE, Material.NETHERITE_AXE},
            new double[]{10, 12, 15, 18, 22, 26.5}, 0.9, null),
    TRIDENT("trident", "삼지창",
            new Material[]{Material.TRIDENT, Material.TRIDENT, Material.TRIDENT, Material.TRIDENT, Material.TRIDENT,
                    Material.TRIDENT},
            new double[]{9, 11, 13, 16.5, 20, 24}, 1.1, new double[]{1.1, 1.4, 1.65, 2.05, 2.4, 3.0}),
    DAGGER(Wire.DAGGER, "비도",
            new Material[]{Material.FLINT, Material.FLINT, Material.FLINT, Material.FLINT, Material.FLINT,
                    Material.FLINT},
            new double[]{6.5, 9, 11, 13, 16, 19}, 0, new double[]{1.0, 1.0, 1.0, 1.0, 1.0, 1.0}),
    RESONANCE("resonance", "공명포",
            new Material[]{Material.ECHO_SHARD, Material.ECHO_SHARD, Material.ECHO_SHARD, Material.ECHO_SHARD,
                    Material.ECHO_SHARD, Material.ECHO_SHARD},
            new double[]{10, 12, 15, 18, 22, 26.5}, 0, new double[]{1.0, 1.0, 1.0, 1.0, 1.0, 1.0});

    static final int TIERS = 6;
    /** Loyalty on every trident. */
    static final int LOYALTY = 3;
    /** Ticks a resonance cannon must be held charging before it fires, per tier: 1.25 s down to 1 s at tier 6. */
    private static final int[] CHARGE_TICKS = {25, 24, 23, 22, 21, 20};

    /** The id other modules see ({@link Services.WeaponOffer#family()}). */
    final String id;
    final String label;
    private final Material[] materials;
    /** Damage of one hit: the melee attribute, or what the shares of a ranged weapon's hits are counted from. */
    private final double[] power;
    /** Attacks per second of a melee family; 0 for the ranged ones, which keep the vanilla value. */
    final double attackSpeed;
    /** Factor on a projectile's damage, or null for a family that only hits in melee. */
    private final double @Nullable [] rangedFactor;

    WeaponFamily(String id, String label, Material[] materials, double[] power, double attackSpeed,
                 double @Nullable [] rangedFactor) {
        this.id = id;
        this.label = label;
        this.materials = materials;
        this.power = power;
        this.attackSpeed = attackSpeed;
        this.rangedFactor = rangedFactor;
    }

    Material material(int tier) {
        return materials[tier - 1];
    }

    double power(int tier) {
        return power[tier - 1];
    }

    /** What a projectile of this family's weapon multiplies its damage by; 1 for swords and axes. */
    double rangedFactor(int tier) {
        return rangedFactor == null ? 1 : rangedFactor[tier - 1];
    }

    /** Swords, axes and tridents: the damage is fixed by attributes and hits in the hand trigger traits. */
    boolean melee() {
        return attackSpeed > 0;
    }

    /** Daggers, tridents and the resonance cannon hit from afar. */
    boolean ranged() {
        return rangedFactor != null;
    }

    /** The resonance cannon goes through everything on its line, so a piercing trait means nothing to it. */
    boolean piercesAll() {
        return this == RESONANCE;
    }

    /** Ticks of charging before a resonance cannon of this tier fires; 0 for the other families. */
    int chargeTicks(int tier) {
        return this == RESONANCE ? CHARGE_TICKS[tier - 1] : 0;
    }

    static @Nullable WeaponFamily byId(@Nullable String id) {
        for (WeaponFamily family : values()) {
            if (family.id.equals(id)) {
                return family;
            }
        }
        return null;
    }

    static List<String> ids() {
        return List.of(SWORD.id, AXE.id, DAGGER.id, RESONANCE.id, TRIDENT.id);
    }
}
