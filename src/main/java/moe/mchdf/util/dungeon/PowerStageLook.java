package moe.mchdf.util.dungeon;

import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Sound;

/**
 * How a rarity is staged: its colour, the block inside its seal, how long its reveal takes and the sound of
 * taking it. The order of the constants is the order of the reveal (the commonest seal breaks first).
 */
enum PowerStageLook {

    COMMON("보통", 0xFFFFFF, Material.WHITE_CONCRETE, 10, 4, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f),
    RARE("귀함", 0x85B7EB, Material.LIGHT_BLUE_CONCRETE, 18, 10, Sound.ENTITY_PLAYER_LEVELUP, 1.0f),
    TRADE("거래", 0xFF7A7A, Material.RED_CONCRETE, 28, 20, Sound.ENTITY_WITHER_AMBIENT, 0.6f),
    MYSTIC("신비", 0xFAC775, Material.GOLD_BLOCK, 56, 42, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f);

    final String label;
    final int rgb;
    /** The block seen through the cracks of the seal. */
    final Material core;
    /** Ticks from the first twitch of the seal to the next seal's turn. */
    final int length;
    /** The tick of {@link #length} at which the seal breaks. */
    final int breakAt;
    final Sound takeSound;
    final float takePitch;

    PowerStageLook(String label, int rgb, Material core, int length, int breakAt, Sound takeSound, float takePitch) {
        this.label = label;
        this.rgb = rgb;
        this.core = core;
        this.length = length;
        this.breakAt = breakAt;
        this.takeSound = takeSound;
        this.takePitch = takePitch;
    }

    Color color() {
        return Color.fromRGB(rgb);
    }

    static PowerStageLook of(PowerType.Rarity rarity) {
        return switch (rarity) {
            case COMMON -> COMMON;
            case RARE -> RARE;
            case TRADE -> TRADE;
            case MYSTIC -> MYSTIC;
        };
    }
}
