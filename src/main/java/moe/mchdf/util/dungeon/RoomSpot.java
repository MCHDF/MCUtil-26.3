package moe.mchdf.util.dungeon;

import org.bukkit.Material;
import org.jetbrains.annotations.Nullable;

/**
 * Places a hand-built template can mark with a wool block, besides the mob spawn points (magenta wool,
 * {@link RoomBuilder#MARKER}). Like those, the wool is read and removed when the room is built for a run
 * ({@link Room#spots}) and stays in a preview or the workshop so the template can be saved again. A room
 * without the mark uses the built-in place, so every mark is optional; one in a room type it doesn't apply
 * to is removed and ignored.
 */
enum RoomSpot {
    /** Start room: where the party arrives on a floor. Boss room: where stragglers are brought and the downed get up. */
    PLAYER(Material.LIME_WOOL, "플레이어 위치", "시작 방: 층에 들어온 파티가 서는 자리 · 보스 방: 늦은 파티원을 데려오고 쓰러진 사람이 일어나는 입구"),
    /** Boss room: where the boss rises. */
    BOSS(Material.RED_WOOL, "보스 등장 위치", "보스 방: 보스가 나타나는 자리"),
    /** Boss room: the lodestone that appears when the boss is down. */
    EXIT(Material.YELLOW_WOOL, "출구 자석석 위치", "보스 방: 보스를 잡으면 자석석이 생기는 자리"),
    /** Boss room: the reward altar where the power-up is picked. */
    ALTAR(Material.LIGHT_BLUE_WOOL, "보상 제단 위치", "보스 방: 파워업을 고르는 보상 제단 자리"),
    /** Shop room: the merchant; with it, the built-in stall is left out. */
    MERCHANT(Material.ORANGE_WOOL, "상인 위치", "상점 방: 상인이 서는 자리(있으면 기본 매대는 안 지어요)");

    final Material marker;
    final String label;
    final String help;

    RoomSpot(Material marker, String label, String help) {
        this.marker = marker;
        this.label = label;
        this.help = help;
    }

    static @Nullable RoomSpot of(Material type) {
        for (RoomSpot spot : values()) {
            if (spot.marker == type) {
                return spot;
            }
        }
        return null;
    }
}
