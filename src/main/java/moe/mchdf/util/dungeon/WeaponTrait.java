package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

/**
 * The eight weapon traits ("특성"). A trait has three strengths: I on a tier 3 weapon, II on tiers 4 and 5, III
 * on tier 6 ({@link WeaponSpec#strength()}). The arrays below are indexed by strength - 1. The effects
 * themselves run in {@link WeaponArsenal}; the lore line is built from the same numbers.
 */
enum WeaponTrait {
    CHAIN("chain", "연쇄 번개", false),
    BLEED("bleed", "출혈", false),
    FIRE("fire", "화염", false),
    PIERCE("pierce", "관통", true),
    KNOCKBACK("knockback", "넉백", false),
    FROST("frost", "냉기", false),
    VAMPIRE("vampire", "흡혈", false),
    EXECUTE("execute", "처형", false);

    static final double[] CHAIN_CHANCE = {0.20, 0.25, 0.30};
    static final int[] CHAIN_TARGETS = {2, 3, 4};
    static final double[] CHAIN_DAMAGE = {4, 6, 9};
    static final double CHAIN_RADIUS = 5;

    static final int BLEED_TICKS = 60;
    static final double[] BLEED_PER_SECOND = {1, 1.5, 2.25};
    static final int[] BLEED_STACKS = {3, 5, 6};

    static final int[] FIRE_TICKS = {60, 100, 140};
    /** Extra damage against a target that is already burning: none at strength I. */
    static final double[] FIRE_BONUS = {0, 0.15, 0.25};

    static final int[] PIERCE_EXTRA = {1, 2, 3};

    /** Knockback strength per level, as the Knockback enchantment adds it. */
    static final double KNOCKBACK_PER_LEVEL = 0.5;

    static final int[] FROST_TICKS = {40, 60, 80};
    /** Slowness amplifier (0 is Slowness I). */
    static final int[] FROST_AMPLIFIER = {0, 1, 2};

    static final double[] VAMPIRE_HEAL = {1, 2, 3};

    static final double EXECUTE_BELOW = 0.25;
    static final double[] EXECUTE_BONUS = {0.30, 0.50, 0.75};

    final String id;
    final String label;
    /** Only for families that hit from afar (daggers, thrown trident, resonance cannon). */
    final boolean rangedOnly;

    WeaponTrait(String id, String label, boolean rangedOnly) {
        this.id = id;
        this.label = label;
        this.rangedOnly = rangedOnly;
    }

    boolean fits(WeaponFamily family) {
        if (this == PIERCE && family.piercesAll()) {
            return false;
        }
        return !rangedOnly || family.ranged();
    }

    /** The lore line of the trait at this strength (1 to 3). */
    String describe(int strength) {
        return label + " " + roman(Math.clamp(strength, 1, 3)) + ": " + effect(strength);
    }

    /** What the trait does at this strength. */
    String effect(int strength) {
        int l = Math.clamp(strength, 1, 3) - 1;
        return switch (this) {
            case CHAIN -> "적중 시 " + percent(CHAIN_CHANCE[l]) + " 확률로 5칸 안 적 최대 " + CHAIN_TARGETS[l]
                    + "명에게 번개 피해 " + WeaponSpec.number(CHAIN_DAMAGE[l]);
            case BLEED -> "적중 시 3초 동안 초당 피해 " + WeaponSpec.number(BLEED_PER_SECOND[l])
                    + " (최대 " + BLEED_STACKS[l] + "중첩)";
            case FIRE -> "적중 시 " + FIRE_TICKS[l] / 20 + "초 불붙음"
                    + (FIRE_BONUS[l] > 0 ? ", 불타는 적에게 피해 +" + percent(FIRE_BONUS[l]) : "");
            case PIERCE -> "투사체가 적 " + PIERCE_EXTRA[l] + "명을 더 뚫어요";
            case KNOCKBACK -> "밀치기 " + (l + 1) + "단계만큼 밀어내요";
            case FROST -> "적중 시 구속 " + roman(FROST_AMPLIFIER[l] + 1) + " " + FROST_TICKS[l] / 20 + "초";
            case VAMPIRE -> "적을 처치하면 체력 " + WeaponSpec.number(VAMPIRE_HEAL[l]) + " 회복";
            case EXECUTE -> "체력 25% 이하인 적에게 피해 +" + percent(EXECUTE_BONUS[l]);
        };
    }

    static String roman(int number) {
        return switch (number) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            default -> String.valueOf(number);
        };
    }

    private static String percent(double fraction) {
        return Math.round(fraction * 100) + "%";
    }

    static @Nullable WeaponTrait byId(String id) {
        for (WeaponTrait trait : values()) {
            if (trait.id.equals(id)) {
                return trait;
            }
        }
        return null;
    }
}
