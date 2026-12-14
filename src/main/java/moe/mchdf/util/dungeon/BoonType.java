package moe.mchdf.util.dungeon;

import org.bukkit.Material;

/**
 * The five boons (가호) of the choice altar: a short, strong buff that lasts for three cleared combat or boss
 * rooms. A player has one at a time; its numbers sit in {@link Stats} under the source {@link #SOURCE}.
 */
enum BoonType {
    HUNTER("사냥꾼의 가호", Material.BOW, "몹이 떨어뜨리는 은화 ×1.5."),
    STEEL("강철의 가호", Material.IRON_CHESTPLATE, "최대 체력 +6 (끝나면 원래대로)."),
    HASTE("서두름의 가호", Material.FEATHER, "공격 속도 +20%, 이동 속도 +10%."),
    LUCK("행운의 가호", Material.RABBIT_FOOT, "몹의 소모품 드랍 확률 ×2."),
    BLOOD("피의 가호", Material.REDSTONE, "몹을 처치할 때마다 체력 1 회복.");

    static final String SOURCE = "boon";
    /** Cleared combat or boss rooms a boon lasts. */
    static final int ROOMS = 3;
    static final double HUNTER_MOB_SILVER = 1.5;
    static final double STEEL_MAX_HEALTH = 6;
    static final double HASTE_ATTACK_SPEED = 0.2;
    static final double HASTE_SPEED = 0.1;
    static final double LUCK_DROP_MULT = 2;
    static final double BLOOD_HEAL = 1;

    final String label;
    final Material icon;
    final String description;

    BoonType(String label, Material icon, String description) {
        this.label = label;
        this.icon = icon;
        this.description = description;
    }

    /** Replaces whatever boon the stats held with this one. */
    void apply(Stats stats) {
        stats.clear(SOURCE);
        switch (this) {
            case HUNTER -> stats.set(SOURCE, Stats.Stat.MOB_SILVER, HUNTER_MOB_SILVER);
            case STEEL -> stats.set(SOURCE, Stats.Stat.MAX_HEALTH, STEEL_MAX_HEALTH);
            case HASTE -> {
                stats.set(SOURCE, Stats.Stat.ATTACK_SPEED, HASTE_ATTACK_SPEED);
                stats.set(SOURCE, Stats.Stat.SPEED, HASTE_SPEED);
            }
            case LUCK -> stats.set(SOURCE, Stats.Stat.DROP_MULT, LUCK_DROP_MULT);
            case BLOOD -> {
                // Heals on kill, in TreasureModule.onKill.
            }
        }
    }
}
