package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

/**
 * The kinds of secret room with their chance per depth zone (shallow, middle, deep, abyss; the design's
 * table, summing to 100 over all nine). A kind that is not {@link #ready} is never picked, which leaves the
 * others sharing its weight in proportion.
 */
enum SecretKind {
    BLOOD_ALTAR("blood_altar", "피의 제단", true, 10, 12, 14, 14),
    FATE_CARDS("fate_cards", "운명의 카드", true, 14, 14, 12, 12),
    BONE_DICE("bone_dice", "뼈 주사위", false, 12, 12, 10, 10),
    QUIET_POND("quiet_pond", "고요한 연못", true, 14, 12, 10, 8),
    CAGED_ALLY("caged_ally", "갇힌 동료", false, 10, 12, 12, 12),
    DARK_PACT("dark_pact", "검은 계약", false, 0, 8, 14, 18),
    GAMBLE_CHESTS("gamble_chests", "도박 상자", true, 14, 12, 12, 12),
    RIDDLE("riddle", "수수께끼 방", false, 12, 10, 8, 6),
    CAMPFIRE("campfire", "모닥불 쉼터", true, 14, 8, 8, 8);

    /** Weight multiplier of a kind that stood on the floor before this one. */
    static final double REPEAT_FACTOR = 0.5;

    /** Stored in {@link Room#kind}. */
    final String id;
    final String label;
    /** Whether the kind is built; the others only keep their row of the table. */
    final boolean ready;
    private final int[] weights;

    SecretKind(String id, String label, boolean ready, int... weights) {
        this.id = id;
        this.label = label;
        this.ready = ready;
        this.weights = weights;
    }

    int weight(Depth.Zone zone) {
        return weights[zone.ordinal()];
    }

    static @Nullable SecretKind byId(@Nullable String id) {
        for (SecretKind kind : values()) {
            if (kind.id.equals(id)) {
                return kind;
            }
        }
        return null;
    }

    /** The room's logic, or null for a kind that is not built. */
    @Nullable SecretRoom create(SecretModule module, DungeonRun run, Room room) {
        return switch (this) {
            case BLOOD_ALTAR -> new SecretAltarRoom(module, run, room);
            case FATE_CARDS -> new SecretCardRoom(module, run, room);
            case QUIET_POND -> new SecretPondRoom(module, run, room);
            case GAMBLE_CHESTS -> new SecretChestRoom(module, run, room);
            case CAMPFIRE -> new SecretCampRoom(module, run, room);
            default -> null;
        };
    }
}
