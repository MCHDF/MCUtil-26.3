package moe.mchdf.util.dungeon;

import org.bukkit.Material;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Places a hand-built template can mark with a wool block. Each room type has marks of its own, so a colour
 * only means something in the types listed for it (and may mean something else in another type); wool of any
 * other colour is decoration. Marks are read and removed when the room is built for a run
 * ({@link RoomBuilder#build}) and stay in a preview or the workshop so the template can be saved again. A
 * room without a mark uses the built-in place, so every mark is optional.
 *
 * <p>Marks standing on top of each other all mean the place of the lowest one: that is how two things that
 * never appear together (two kinds of treasure room) or may share a place (the boss and the exit) are marked
 * on one block. Colours must differ within a room type.
 */
enum RoomSpot {
    /** Mob spawn points, any number; they end up in {@link Room#markers}. */
    MOBS(Material.MAGENTA_WOOL, "자홍색", Integer.MAX_VALUE, "몹 스폰 위치", "몹이 나오는 자리. 없으면 기본 자리 8곳을 써요.",
            RoomType.COMBAT, RoomType.BOSS),
    /** Start room: where the party arrives on a floor. Boss room: where stragglers are brought and the downed get up. */
    PLAYER(Material.LIME_WOOL, "연두색", 1, "플레이어 위치",
            "시작 방: 층에 들어온 파티가 서는 자리 · 보스 방: 늦은 파티원을 데려오고 쓰러진 사람이 일어나는 입구",
            RoomType.START, RoomType.BOSS),
    /** Where the boss rises. */
    BOSS(Material.RED_WOOL, "빨간색", 1, "보스 등장 위치", "보스가 나타나는 자리", RoomType.BOSS),
    /** The lodestone that appears when the boss is down. */
    EXIT(Material.YELLOW_WOOL, "노란색", 1, "출구 자석석 위치", "보스를 잡으면 자석석이 생기는 자리", RoomType.BOSS),
    /** The reward altar where the power-up is picked. */
    ALTAR(Material.LIGHT_BLUE_WOOL, "하늘색", 1, "보상 제단 위치", "파워업을 고르는 보상 제단 자리", RoomType.BOSS),
    /** The merchant; with it, the built-in stall is left out. */
    MERCHANT(Material.ORANGE_WOOL, "주황색", 1, "상인 위치", "상인이 서는 자리(있으면 기본 매대는 안 지어요)", RoomType.SHOP),

    // The pedestals of each kind of treasure room: one mark per pedestal, all of them or none.
    TREASURE_BASIC(Material.YELLOW_WOOL, "노란색", TreasureKind.BASIC),
    TREASURE_ALTAR(Material.LIME_WOOL, "연두색", TreasureKind.ALTAR),
    TREASURE_STORAGE(Material.ORANGE_WOOL, "주황색", TreasureKind.STORAGE),
    TREASURE_VAULT(Material.LIGHT_BLUE_WOOL, "하늘색", TreasureKind.VAULT),
    TREASURE_WEAPONS(Material.RED_WOOL, "빨간색", TreasureKind.WEAPONS),
    TREASURE_RELICS(Material.PURPLE_WOOL, "보라색", TreasureKind.RELICS),
    TREASURE_CURSED(Material.PINK_WOOL, "분홍색", TreasureKind.CURSED),
    TREASURE_KEY_CHEST(Material.CYAN_WOOL, "청록색", TreasureKind.KEY_CHEST),
    /** The silver that drops when the first player walks in. */
    TREASURE_SILVER(Material.BLUE_WOOL, "파란색", 1, "은화 더미 위치", "처음 들어올 때 은화가 떨어지는 자리(모든 보물 방)",
            RoomType.TREASURE),

    // The middle of what stands in each kind of secret room; the rest is laid out around it.
    SECRET_BLOOD_ALTAR(Material.RED_WOOL, "빨간색", SecretKind.BLOOD_ALTAR, "제단이 서는 자리(좌우 2칸에 촛불)"),
    SECRET_FATE_CARDS(Material.PURPLE_WOOL, "보라색", SecretKind.FATE_CARDS, "가운데 카드 자리(좌우 3칸에 나머지 카드)"),
    SECRET_QUIET_POND(Material.LIGHT_BLUE_WOOL, "하늘색", SecretKind.QUIET_POND, "5×5 연못의 가운데"),
    SECRET_GAMBLE_CHESTS(Material.YELLOW_WOOL, "노란색", SecretKind.GAMBLE_CHESTS, "가운데 상자 자리(좌우 3칸에 나머지 상자)"),
    SECRET_CAMPFIRE(Material.ORANGE_WOOL, "주황색", SecretKind.CAMPFIRE, "모닥불 자리(둘레 2칸에 앉을 자리)");

    final Material marker;
    /** What the wool's colour is called in messages. */
    final String color;
    /** How many of these a room uses; more are only removed. */
    final int count;
    final String label;
    final String help;
    private final Set<RoomType> types;
    private final @Nullable TreasureKind treasure;
    private final @Nullable SecretKind secret;

    RoomSpot(Material marker, String color, int count, String label, String help, RoomType... types) {
        this(marker, color, count, label, help, null, null, types);
    }

    RoomSpot(Material marker, String color, TreasureKind kind) {
        this(marker, color, kind.pedestals, kind.label + " 받침 위치", kind.hint, kind, null, RoomType.TREASURE);
    }

    RoomSpot(Material marker, String color, SecretKind kind, String help) {
        this(marker, color, 1, kind.label + " 위치", help, null, kind, RoomType.SECRET);
    }

    RoomSpot(Material marker, String color, int count, String label, String help, @Nullable TreasureKind treasure,
             @Nullable SecretKind secret, RoomType... types) {
        this.marker = marker;
        this.color = color;
        this.count = count;
        this.label = label;
        this.help = help;
        this.treasure = treasure;
        this.secret = secret;
        this.types = EnumSet.copyOf(List.of(types));
    }

    /** The marks of one room type. */
    static List<RoomSpot> of(RoomType type) {
        List<RoomSpot> spots = new ArrayList<>();
        for (RoomSpot spot : values()) {
            if (spot.types.contains(type)) {
                spots.add(spot);
            }
        }
        return spots;
    }

    /** What a block means in a room of that type, or null when it is an ordinary block there. */
    static @Nullable RoomSpot of(RoomType type, Material block) {
        for (RoomSpot spot : values()) {
            if (spot.marker == block && spot.types.contains(type)) {
                return spot;
            }
        }
        return null;
    }

    static @Nullable RoomSpot of(TreasureKind kind) {
        for (RoomSpot spot : values()) {
            if (spot.treasure == kind) {
                return spot;
            }
        }
        return null;
    }

    /** Null for a kind that has no mark (the ones not built yet). */
    static @Nullable RoomSpot of(SecretKind kind) {
        for (RoomSpot spot : values()) {
            if (spot.secret == kind) {
                return spot;
            }
        }
        return null;
    }

    /** "여러 개", "1개", "3개": how many to put down. */
    String amount() {
        return this == MOBS ? "여러 개" : count + "개";
    }

    /** Whether the kind needs all of its marks to use them (a row of pedestals). */
    boolean allOrNone() {
        return treasure != null && count > 1;
    }
}
