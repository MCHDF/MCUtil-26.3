package moe.mchdf.util.dungeon;

import org.bukkit.Material;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The five weapon families and their numbers per tier (index 0 is tier 1 낡은, 3 is tier 4 전승의). Damage is in
 * half hearts. Melee families get their damage and attack speed as attribute modifiers on the item; bows and
 * crossbows multiply what their arrow deals, a thrown trident multiplies the vanilla 8.
 */
enum WeaponFamily {
    SWORD("sword", "검",
            new Material[]{Material.STONE_SWORD, Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.NETHERITE_SWORD},
            new double[]{5, 6.5, 8, 10}, 1.6, null),
    AXE("axe", "도끼",
            new Material[]{Material.STONE_AXE, Material.IRON_AXE, Material.DIAMOND_AXE, Material.NETHERITE_AXE},
            new double[]{9, 11, 13.5, 16.5}, 0.9, null),
    TRIDENT("trident", "삼지창",
            new Material[]{Material.TRIDENT, Material.TRIDENT, Material.TRIDENT, Material.TRIDENT},
            new double[]{8, 10, 12, 15}, 1.1, new double[]{1.0, 1.25, 1.5, 1.85}),
    BOW("bow", "활",
            new Material[]{Material.BOW, Material.BOW, Material.BOW, Material.BOW},
            new double[]{6, 8, 10, 12}, 0, new double[]{1.0, 1.3, 1.6, 2.0}),
    CROSSBOW("crossbow", "쇠뇌",
            new Material[]{Material.CROSSBOW, Material.CROSSBOW, Material.CROSSBOW, Material.CROSSBOW},
            new double[]{9, 11, 13.5, 16.5}, 0, new double[]{1.0, 1.25, 1.5, 1.85});

    static final int TIERS = 4;
    /** Loyalty on every trident. */
    static final int LOYALTY = 3;

    /** The id other modules see ({@link Services.WeaponOffer#family()}). */
    final String id;
    final String label;
    private final Material[] materials;
    /** Damage of one hit: the melee attribute, or about what a full shot deals. */
    private final double[] power;
    /** Attacks per second of a melee family; 0 for bows and crossbows, which keep the vanilla value. */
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

    /** Bows, crossbows and tridents send a projectile. */
    boolean ranged() {
        return rangedFactor != null;
    }

    /** Bows and crossbows need the one arrow in the locked slot. */
    boolean usesArrows() {
        return this == BOW || this == CROSSBOW;
    }

    /** Quick Charge level of a crossbow of this tier (0 to 3); 0 for the other families. */
    int quickCharge(int tier) {
        return this == CROSSBOW ? tier - 1 : 0;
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
        return List.of(SWORD.id, AXE.id, BOW.id, CROSSBOW.id, TRIDENT.id);
    }
}
