package moe.mchdf.util.dungeon;

import org.bukkit.Material;

/**
 * Upgrades picked inside a dungeon entry. They stack, carry over to the next run of the same entry and are
 * gone when the player leaves. Speed and health are attribute modifiers; the rest act in the damage and
 * death events ({@link DungeonManager}).
 */
enum PowerUp {
    ATTACK("날카로운 일격", "주는 피해 +20%", Material.IRON_SWORD),
    SPEED("바람의 발", "이동 속도 +10%", Material.SUGAR),
    HEALTH("단단한 심장", "최대 체력 +2칸", Material.APPLE),
    LIFESTEAL("흡혈", "몹을 처치하면 체력 1칸 회복", Material.REDSTONE),
    BLAST("연쇄 폭발", "몹을 처치하면 주변 3블록에 피해 4", Material.GUNPOWDER),
    GUARD("강철 피부", "받는 피해 -10% (최대 -60%)", Material.IRON_CHESTPLATE);

    final String label;
    final String description;
    final Material icon;

    PowerUp(String label, String description, Material icon) {
        this.label = label;
        this.description = description;
        this.icon = icon;
    }
}
