package moe.mchdf.util.dungeon;

import java.util.Collection;
import java.util.Random;

/**
 * The eight kinds of treasure room, with how many pedestals each has, whether it holds a power-up and its
 * chance per depth zone in percent (shallow, middle, deep, abyss; every column sums to 100).
 */
enum TreasureKind {
    BASIC("basic", "기본 보물 방", "파워업 3개 중 1개를 골라요.", 1, true, 45, 35, 30, 25),
    ALTAR("altar", "선택 제단", "서로 다른 보상 3개 중 1개만 골라요.", 3, true, 15, 15, 15, 15),
    STORAGE("storage", "소모품 창고", "소모품 5개 중 2개를 골라요.", 5, false, 15, 12, 10, 8),
    VAULT("vault", "은화 금고", "금고 3개 중 1개만 열어요.", 3, false, 10, 8, 7, 6),
    WEAPONS("weapons", "무기 보관대", "걸려 있는 무기와 바꿀 수 있어요.", 2, false, 10, 10, 8, 6),
    RELICS("relics", "유물 받침대", "유물 2개 중 1개를 골라요.", 2, false, 5, 8, 10, 12),
    CURSED("cursed", "저주받은 보물", "보상과 함께 저주를 받아요. 안 받고 나가도 돼요.", 1, true, 0, 7, 12, 16),
    KEY_CHEST("keychest", "열쇠 상자", "녹슨 열쇠나 은화로 열 수 있어요.", 1, true, 0, 5, 8, 12);

    final String id;
    final String label;
    final String hint;
    final int pedestals;
    /** Whether a power-up can be picked here; rooms without one count towards the power-up guarantee. */
    final boolean power;
    private final int[] weights;

    TreasureKind(String id, String label, String hint, int pedestals, boolean power, int... weights) {
        this.id = id;
        this.label = label;
        this.hint = hint;
        this.pedestals = pedestals;
        this.power = power;
        this.weights = weights;
    }

    static TreasureKind byId(String id) {
        for (TreasureKind kind : values()) {
            if (kind.id.equals(id)) {
                return kind;
            }
        }
        return BASIC;
    }

    /** Rolls a kind by the zone's column, leaving out {@code taken}. */
    static TreasureKind roll(Random random, Depth.Zone zone, Collection<TreasureKind> taken) {
        int total = 0;
        for (TreasureKind kind : values()) {
            if (!taken.contains(kind)) {
                total += kind.weights[zone.ordinal()];
            }
        }
        if (total <= 0) {
            return BASIC;
        }
        int pick = random.nextInt(total);
        for (TreasureKind kind : values()) {
            if (!taken.contains(kind)) {
                pick -= kind.weights[zone.ordinal()];
                if (pick < 0) {
                    return kind;
                }
            }
        }
        return BASIC;
    }
}
