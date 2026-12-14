package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;

import java.text.DecimalFormat;

/**
 * The fate cards drawn in the 운명의 카드 secret room. A card lasts until its player leaves the dungeon.
 * {@link #a} and {@link #b} are the card's numbers at shallow depth; a card drawn deeper has them multiplied
 * by {@link #scale(Depth.Zone)}.
 */
enum FateCard {
    /** a: movement speed. */
    WIND_FOOT("wind_foot", "바람의 발", Category.GOOD, Material.FEATHER, 0.10, 0),
    /** a: damage. */
    SHARP_WILL("sharp_will", "날 선 의지", Category.GOOD, Material.IRON_SWORD, 0.15, 0),
    /** a: damage taken, reduced. */
    THICK_HIDE("thick_hide", "두꺼운 가죽", Category.GOOD, Material.LEATHER, 0.10, 0),
    /** a: silver gained. */
    SILVER_HAND("silver_hand", "은빛 손", Category.GOOD, Material.IRON_NUGGET, 0.20, 0),
    /** a: health restored per kill. */
    BLOOD_THIRST("blood_thirst", "피의 갈증", Category.GOOD, Material.REDSTONE, 1, 0),
    /** a: health left after the one lethal hit it takes. */
    SECOND_BREATH("second_breath", "두 번째 숨", Category.GOOD, Material.TOTEM_OF_UNDYING, 4, 0),
    /** a: added chance of a consumable drop. */
    LUCKY_EYE("lucky_eye", "행운의 눈", Category.GOOD, Material.ENDER_EYE, 0.05, 0),
    /** a: attack speed; b: arrow and bolt damage. */
    QUICK_HANDS("quick_hands", "빠른 손", Category.GOOD, Material.SUGAR, 0.10, 0.10),
    /** a: health restored per cleared room. */
    ROOM_SWEEPER("room_sweeper", "방 정리꾼", Category.GOOD, Material.GLISTERING_MELON_SLICE, 2, 0),
    /** a: damage; b: damage taken, added. */
    GLASS_BLADE("glass_blade", "유리 칼날", Category.EDGED, Material.GLASS_PANE, 0.30, 0.20),
    /** a: silver gained; b: max health lost. */
    GREEDY_HAND("greedy_hand", "탐욕의 손", Category.EDGED, Material.GOLD_INGOT, 0.40, 2),
    /** a: damage at half health or less; b: healing lost. */
    BERSERKER("berserker", "광전사", Category.EDGED, Material.BLAZE_POWDER, 0.40, 0.30),
    /** a: movement speed lost. */
    HEAVY_FOOT("heavy_foot", "무거운 발", Category.BAD, Material.IRON_BOOTS, 0.10, 0),
    /** a: damage lost. */
    RUSTY_BLADE("rusty_blade", "녹슨 칼날", Category.BAD, Material.STONE_SWORD, 0.10, 0);

    /** The three groups a draw first rolls between: percent chances up to the middle zone, and from the deep zone on. */
    enum Category {
        GOOD("좋음", NamedTextColor.GREEN, 70, 65),
        EDGED("양날", NamedTextColor.YELLOW, 20, 20),
        BAD("나쁨", NamedTextColor.RED, 10, 15);

        final String label;
        final NamedTextColor color;
        private final int chance;
        private final int deepChance;

        Category(String label, NamedTextColor color, int chance, int deepChance) {
            this.label = label;
            this.color = color;
            this.chance = chance;
            this.deepChance = deepChance;
        }

        int chance(Depth.Zone zone) {
            return zone.ordinal() >= Depth.Zone.DEEP.ordinal() ? deepChance : chance;
        }
    }

    /** Silver (× depth scale) handed over with a bad card. */
    static final double CONSOLATION = 20;

    private static final DecimalFormat NUMBER = new DecimalFormat("0.##");

    final String id;
    final String label;
    final Category category;
    /** What the card's face shows once it is turned over. */
    final Material icon;
    final double a;
    final double b;

    FateCard(String id, String label, Category category, Material icon, double a, double b) {
        this.id = id;
        this.label = label;
        this.category = category;
        this.icon = icon;
        this.a = a;
        this.b = b;
    }

    /** The {@link Stats} source of this card's numbers. */
    String source() {
        return "card:" + id;
    }

    /** How much stronger every number of a card drawn in this zone is. */
    static double scale(Depth.Zone zone) {
        return switch (zone) {
            case SHALLOW -> 1;
            case MIDDLE -> 1.25;
            case DEEP, ABYSS -> 1.5;
        };
    }

    /** The effect in words, with the numbers of a card drawn at this scale. */
    String describe(double scale) {
        String x = percent(a * scale);
        String y = percent(b * scale);
        return switch (this) {
            case WIND_FOOT -> "이동 속도 +" + x;
            case SHARP_WILL -> "공격력 +" + x;
            case THICK_HIDE -> "받는 피해 −" + x;
            case SILVER_HAND -> "은화 획득 +" + x;
            case BLOOD_THIRST -> "몹을 처치하면 체력 " + number(a * scale) + " 회복";
            case SECOND_BREATH -> "죽을 피해를 한 번 버텨요 (체력 " + number(a * scale) + " 남음)";
            case LUCKY_EYE -> "몹의 소모품 드랍 확률 +" + number(a * scale * 100) + "%p";
            case QUICK_HANDS -> "근접 공격 속도 +" + x + ", 활·쇠뇌 화살 피해 +" + y;
            case ROOM_SWEEPER -> "방을 클리어할 때마다 체력 " + number(a * scale) + " 회복";
            case GLASS_BLADE -> "공격력 +" + x + ", 받는 피해 +" + y;
            case GREEDY_HAND -> "은화 획득 +" + x + ", 최대 체력 −" + number(b * scale);
            case BERSERKER -> "체력이 절반 이하일 때 공격력 +" + x + ", 회복량 −" + y;
            case HEAVY_FOOT -> "이동 속도 −" + x;
            case RUSTY_BLADE -> "공격력 −" + x;
        };
    }

    private static String percent(double fraction) {
        return number(fraction * 100) + "%";
    }

    private static String number(double value) {
        return NUMBER.format(value);
    }
}
