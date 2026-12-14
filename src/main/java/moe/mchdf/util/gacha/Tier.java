package moe.mchdf.util.gacha;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/** Prize grades, lowest first. Legendary and mythic prizes are announced to the whole server. */
public enum Tier {
    COMMON("일반", NamedTextColor.WHITE, 0),
    RARE("희귀", NamedTextColor.AQUA, 1),
    EPIC("영웅", NamedTextColor.LIGHT_PURPLE, 4),
    LEGENDARY("전설", NamedTextColor.GOLD, 16),
    MYTHIC("신화", NamedTextColor.RED, 64);

    public final String label;
    public final TextColor color;
    /** Shards for taking apart one item of this grade in /조각 (0: can't be taken apart). */
    public final int shards;

    Tier(String label, TextColor color, int shards) {
        this.label = label;
        this.color = color;
        this.shards = shards;
    }

    public boolean announced() {
        return this == LEGENDARY || this == MYTHIC;
    }
}
