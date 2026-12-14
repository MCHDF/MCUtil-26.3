package moe.mchdf.util.dungeon;

/**
 * Depth D: how many floors deep the party is in this entry, counted across runs (회차). Bosses, mobs, shop
 * weapons and power-up rarities all open by the zone the depth falls in, and every silver amount and price
 * grows by 15% a floor.
 */
final class Depth {

    /** The four depth zones of the design ("D 구간"). */
    enum Zone {
        SHALLOW("얕은 곳"), MIDDLE("중간"), DEEP("깊은 곳"), ABYSS("심연");

        final String label;

        Zone(String label) {
            this.label = label;
        }

        /** The zone one step deeper; the abyss stays the abyss. */
        Zone deeper() {
            return this == ABYSS ? ABYSS : values()[ordinal() + 1];
        }
    }

    private Depth() {
    }

    /** D1-2 shallow, D3-4 middle, D5-8 deep, D9 and below abyss. */
    static Zone zone(int depth) {
        if (depth <= 2) {
            return Zone.SHALLOW;
        }
        if (depth <= 4) {
            return Zone.MIDDLE;
        }
        return depth <= 8 ? Zone.DEEP : Zone.ABYSS;
    }

    /** 1-based position of the depth inside its zone (D5 is 1, D8 is 4; the abyss keeps counting). */
    static int floorInZone(int depth) {
        return switch (zone(depth)) {
            case SHALLOW -> depth;
            case MIDDLE -> depth - 2;
            case DEEP -> depth - 4;
            case ABYSS -> depth - 8;
        };
    }

    /** The silver and price factor of a depth: 1.15^(D-1). */
    static double scale(int depth) {
        return Math.pow(1.15, Math.max(depth, 1) - 1);
    }

    /** A silver reward: base × 1.15^(D-1), rounded, at least 1. */
    static int silver(double base, int depth) {
        return Math.max(1, (int) Math.round(base * scale(depth)));
    }

    /** A shop price: base × 1.15^(D-1), rounded to the nearest 5, at least 5. */
    static int price(double base, int depth) {
        return Math.max(5, (int) Math.round(base * scale(depth) / 5) * 5);
    }
}
