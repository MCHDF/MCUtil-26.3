package moe.mchdf.util.dungeon;

/**
 * The four curses of the cursed treasure. A curse lasts until the floor's boss dies; only the player who
 * took the treasure carries it. Its numbers sit in {@link Stats} under {@code "curse:<id>"}.
 */
enum TreasureCurse {
    WEAK_FLESH("weak_flesh", "여린 살의 저주", "최대 체력 −4"),
    DULL_HEALING("dull_healing", "무딘 회복의 저주", "회복량 −50%"),
    RESTLESS("restless", "들끓는 무리의 저주", "다음 전투 방 2개는 웨이브 +1"),
    LEAKY_PURSE("leaky_purse", "새는 주머니의 저주", "은화 획득 −30%");

    static final String PREFIX = "curse:";
    static final double WEAK_FLESH_MAX_HEALTH = -4;
    static final double DULL_HEALING_FACTOR = 0.5;
    static final double RESTLESS_WAVES = 1;
    static final int RESTLESS_ROOMS = 2;
    static final double LEAKY_PURSE_SILVER = -0.3;

    final String id;
    final String label;
    final String description;

    TreasureCurse(String id, String label, String description) {
        this.id = id;
        this.label = label;
        this.description = description;
    }

    void apply(Stats stats) {
        String source = PREFIX + id;
        switch (this) {
            case WEAK_FLESH -> stats.set(source, Stats.Stat.MAX_HEALTH, WEAK_FLESH_MAX_HEALTH);
            case DULL_HEALING -> stats.set(source, Stats.Stat.HEAL, DULL_HEALING_FACTOR);
            case RESTLESS -> stats.set(source, Stats.Stat.EXTRA_WAVES, RESTLESS_WAVES);
            case LEAKY_PURSE -> stats.set(source, Stats.Stat.SILVER, LEAKY_PURSE_SILVER);
        }
    }
}
