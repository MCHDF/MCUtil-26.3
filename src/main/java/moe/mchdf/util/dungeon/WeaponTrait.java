package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

/**
 * The eight weapon traits ("특성"). A trait has two strengths: I on a tier 3 weapon, II on a tier 4 one. The
 * arrays below are indexed by strength - 1. The effects themselves run in {@link WeaponArsenal}.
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

    static final double[] CHAIN_CHANCE = {0.20, 0.25};
    static final int[] CHAIN_TARGETS = {2, 3};
    static final double[] CHAIN_DAMAGE = {4, 6};
    static final double CHAIN_RADIUS = 5;

    static final int BLEED_TICKS = 60;
    static final double[] BLEED_PER_SECOND = {1, 1.5};
    static final int[] BLEED_STACKS = {3, 5};

    static final int[] FIRE_TICKS = {60, 100};
    /** Extra damage of strength II against a target that is already burning. */
    static final double FIRE_BONUS = 0.15;

    static final int[] PIERCE_EXTRA = {1, 2};

    /** Knockback strength per level, as the Knockback enchantment adds it. */
    static final double KNOCKBACK_PER_LEVEL = 0.5;

    static final int[] FROST_TICKS = {40, 60};
    /** Slowness amplifier (0 is Slowness I). */
    static final int[] FROST_AMPLIFIER = {0, 1};

    static final double[] VAMPIRE_HEAL = {1, 2};

    static final double EXECUTE_BELOW = 0.25;
    static final double[] EXECUTE_BONUS = {0.30, 0.50};

    final String id;
    final String label;
    /** Only for families that hit from afar (bow, thrown trident, resonance cannon). */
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

    /** The lore line of the trait at this strength (1 or 2). */
    String describe(int strength) {
        boolean two = strength >= 2;
        String text = switch (this) {
            case CHAIN -> two ? "적중 시 25% 확률로 5칸 안 적 최대 3명에게 번개 피해 6"
                    : "적중 시 20% 확률로 5칸 안 적 최대 2명에게 번개 피해 4";
            case BLEED -> two ? "적중 시 3초 동안 초당 피해 1.5 (최대 5중첩)" : "적중 시 3초 동안 초당 피해 1 (최대 3중첩)";
            case FIRE -> two ? "적중 시 5초 불붙음, 불타는 적에게 피해 +15%" : "적중 시 3초 불붙음";
            case PIERCE -> two ? "투사체가 적 2명을 더 뚫어요" : "투사체가 적 1명을 더 뚫어요";
            case KNOCKBACK -> two ? "밀치기 2단계만큼 밀어내요" : "밀치기 1단계만큼 밀어내요";
            case FROST -> two ? "적중 시 구속 II 3초" : "적중 시 구속 I 2초";
            case VAMPIRE -> two ? "적을 처치하면 체력 2 회복" : "적을 처치하면 체력 1 회복";
            case EXECUTE -> two ? "체력 25% 이하인 적에게 피해 +50%" : "체력 25% 이하인 적에게 피해 +30%";
        };
        return label + (two ? " II: " : " I: ") + text;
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
