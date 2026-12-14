package moe.mchdf.util.dungeon;

import java.util.EnumSet;
import java.util.function.ToIntFunction;

/**
 * Synergies that switch on by themselves once their parts are owned. They are not picked and do not count
 * as power-ups.
 */
enum PowerCombo {

    BLOOD_STORM("피바람", "광전사일 때 흡혈 2배"),
    CHAIN_REACTION("연쇄 반응", "번개로 죽은 적도 폭발"),
    POISON_BOMB("독 폭탄", "폭발 자리의 독 구름이 1.5배 넓어져요"),
    CLIFF_EDGE("벼랑 끝", "두 번째 숨 뒤 10초 동안 광전사 2배"),
    GALE("질풍", "질주 쿨다운 -2초, 돌진 경로의 적에게 피해"),
    THORN_ARMOR("가시 갑옷", "반사 피해 +40%p, 반사할 때 밀쳐내요");

    /** 가벼운 발 stacks the 질풍 combo needs. */
    static final int GALE_LIGHT_FOOT = 3;
    /** 철갑 stacks the 가시 갑옷 combo needs. */
    static final int THORN_ARMOR_IRON = 2;

    final String label;
    final String text;

    PowerCombo(String label, String text) {
        this.label = label;
        this.text = text;
    }

    /** Whether the stacks given by {@code count} complete this combo. */
    boolean met(ToIntFunction<PowerType> count) {
        return switch (this) {
            case BLOOD_STORM -> has(count, PowerType.LIFESTEAL) && has(count, PowerType.BERSERK);
            case CHAIN_REACTION -> has(count, PowerType.KILL_EXPLOSION) && has(count, PowerType.CHAIN_LIGHTNING);
            case POISON_BOMB -> has(count, PowerType.KILL_EXPLOSION) && has(count, PowerType.POISON_CLOUD);
            case CLIFF_EDGE -> has(count, PowerType.BERSERK) && has(count, PowerType.SECOND_WIND);
            case GALE -> count.applyAsInt(PowerType.LIGHT_FOOT) >= GALE_LIGHT_FOOT && has(count, PowerType.DASH);
            case THORN_ARMOR -> has(count, PowerType.THORNS)
                    && count.applyAsInt(PowerType.IRON_CLAD) >= THORN_ARMOR_IRON;
        };
    }

    /** Every combo the stacks complete. */
    static EnumSet<PowerCombo> of(ToIntFunction<PowerType> count) {
        EnumSet<PowerCombo> combos = EnumSet.noneOf(PowerCombo.class);
        for (PowerCombo combo : values()) {
            if (combo.met(count)) {
                combos.add(combo);
            }
        }
        return combos;
    }

    private static boolean has(ToIntFunction<PowerType> count, PowerType type) {
        return count.applyAsInt(type) > 0;
    }
}
