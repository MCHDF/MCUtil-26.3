package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Synergies that switch on by themselves once their parts are owned. They are not picked and do not count
 * as power-ups.
 */
enum PowerCombo {

    BLOOD_STORM("피바람", "광전사일 때 흡혈 2배",
            new Part(PowerType.LIFESTEAL, 1), new Part(PowerType.BERSERK, 1)),
    CHAIN_REACTION("연쇄 반응", "번개로 죽은 적도 폭발",
            new Part(PowerType.KILL_EXPLOSION, 1), new Part(PowerType.CHAIN_LIGHTNING, 1)),
    POISON_BOMB("독 폭탄", "폭발 자리의 독 구름이 1.5배 넓어져요",
            new Part(PowerType.KILL_EXPLOSION, 1), new Part(PowerType.POISON_CLOUD, 1)),
    CLIFF_EDGE("벼랑 끝", "두 번째 숨 뒤 10초 동안 광전사 2배",
            new Part(PowerType.BERSERK, 1), new Part(PowerType.SECOND_WIND, 1)),
    GALE("질풍", "질주 쿨다운 -2초, 돌진 경로의 적에게 피해",
            new Part(PowerType.LIGHT_FOOT, PowerCombo.GALE_LIGHT_FOOT), new Part(PowerType.DASH, 1)),
    THORN_ARMOR("가시 갑옷", "반사 피해 +40%p, 반사할 때 밀쳐내요",
            new Part(PowerType.THORNS, 1), new Part(PowerType.IRON_CLAD, PowerCombo.THORN_ARMOR_IRON));

    /** A power-up a combo needs, and how many stacks of it. */
    record Part(PowerType type, int stacks) {
    }

    /** 가벼운 발 stacks the 질풍 combo needs. */
    static final int GALE_LIGHT_FOOT = 3;
    /** 철갑 stacks the 가시 갑옷 combo needs. */
    static final int THORN_ARMOR_IRON = 2;

    final String label;
    final String text;
    final List<Part> parts;

    PowerCombo(String label, String text, Part... parts) {
        this.label = label;
        this.text = text;
        this.parts = List.of(parts);
    }

    /** Whether the stacks given by {@code count} complete this combo. */
    boolean met(ToIntFunction<PowerType> count) {
        for (Part part : parts) {
            if (count.applyAsInt(part.type()) < part.stacks()) {
                return false;
            }
        }
        return true;
    }

    /**
     * What this combo still lacks once the player takes one more {@code type}, as "연쇄 번개, 철갑 2개". Null
     * when that stack is no step towards the combo, or completes it.
     */
    @Nullable String missingAfter(ToIntFunction<PowerType> count, PowerType type) {
        boolean step = false;
        List<String> missing = new ArrayList<>();
        for (Part part : parts) {
            int held = count.applyAsInt(part.type());
            if (part.type() == type) {
                step = held < part.stacks();
                held++;
            }
            if (held < part.stacks()) {
                missing.add(part.stacks() > 1 ? part.type().label + " " + part.stacks() + "개" : part.type().label);
            }
        }
        return step && !missing.isEmpty() ? String.join(", ", missing) : null;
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
}
