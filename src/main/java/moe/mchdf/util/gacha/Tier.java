package moe.mchdf.util.gacha;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/** Prize grades, lowest first. Legendary and mythic prizes are announced to the whole server. */
public enum Tier {
    COMMON("일반", NamedTextColor.WHITE),
    RARE("희귀", NamedTextColor.AQUA),
    EPIC("영웅", NamedTextColor.LIGHT_PURPLE),
    LEGENDARY("전설", NamedTextColor.GOLD),
    MYTHIC("신화", NamedTextColor.RED);

    public final String label;
    public final TextColor color;

    Tier(String label, TextColor color) {
        this.label = label;
        this.color = color;
    }

    public boolean announced() {
        return this == LEGENDARY || this == MYTHIC;
    }
}
