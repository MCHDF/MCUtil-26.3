package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.ArrayList;
import java.util.List;

/**
 * The card that opens over a candidate while the player looks at it: name, rarity and category, what it does,
 * how its number changes with this pick, the stacks held, and the combo it completes or is a part of.
 */
final class PowerStageCard {

    private static final int WHITE = 0xFFFFFF;
    private static final int GRAY = 0xA9B0B8;
    private static final int GOOD = 0x7FE08A;
    private static final int BAD = 0xFF7A7A;
    private static final int COMBO = 0xE0B3FF;
    private static final int COMBO_PART = 0xB79CFF;
    private static final int HINT = 0xFFE27A;
    /** Lines are broken by hand about here; the display's own wrapping is set too wide to ever happen. */
    private static final int WRAP = 14;
    /** What splits a trade's text into what it gives and what it costs. */
    private static final String TRADE_SPLIT = ". 대신 ";

    private PowerStageCard() {
    }

    static Component text(String text, int rgb) {
        return Component.text(text, TextColor.color(rgb));
    }

    /** The card of {@code type} for a player who holds {@code ps} and has not taken it yet. */
    static Component of(PowerState ps, PowerType type) {
        PowerStageLook look = PowerStageLook.of(type.rarity);
        int count = ps.count(type);
        List<Component> lines = new ArrayList<>();
        lines.add(text(type.label, look.rgb).decorate(TextDecoration.BOLD));
        String kind = type.family == null ? type.category.label
                : type.category.label + "(" + PowerType.familyLabel(type.family) + ")";
        lines.add(text(type.rarity == PowerType.Rarity.TRADE ? "거래 · 얻고 잃기" : look.label + " · " + kind, GRAY));

        int split = type.text.indexOf(TRADE_SPLIT);
        if (type.rarity == PowerType.Rarity.TRADE && split > 0) {
            wrap(lines, "▲ " + type.text.substring(0, split), GOOD);
            wrap(lines, "▼ " + type.text.substring(split + TRADE_SPLIT.length()), BAD);
        } else {
            wrap(lines, type.blurb(), WHITE);
        }

        String label = type.valueLabel();
        if (label != null) {
            lines.add(count == 0 ? text(label + " " + type.valueAmount(1), GOOD)
                    : text(label + " " + type.valueAmount(count) + " → ", GRAY)
                    .append(text(type.valueAmount(count + 1), GOOD)));
        }
        if (type.max > 1) {
            lines.add(text("보유 " + count + "/" + type.max, GRAY));
        }

        boolean completes = false;
        for (PowerCombo combo : PowerDisplay.completes(ps, type)) {
            completes = true;
            lines.add(text("조합 완성! " + combo.label, COMBO).decorate(TextDecoration.BOLD));
            wrap(lines, combo.text, COMBO);
        }
        if (!completes) {
            for (PowerCombo combo : PowerCombo.values()) {
                String missing = combo.missingAfter(ps::count, type);
                if (missing != null) {
                    lines.add(text("조합 재료: " + combo.label, COMBO_PART));
                    wrap(lines, "(" + missing + " 필요)", COMBO_PART);
                    break;
                }
            }
        }
        lines.add(text("[ 우클릭으로 고르기 ]", HINT));
        return Component.join(JoinConfiguration.newlines(), lines);
    }

    /** Adds the text as lines of about {@link #WRAP} characters, broken at spaces. */
    private static void wrap(List<Component> lines, String text, int rgb) {
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!line.isEmpty() && line.length() + 1 + word.length() > WRAP) {
                lines.add(text(line.toString(), rgb));
                line.setLength(0);
            }
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        if (!line.isEmpty()) {
            lines.add(text(line.toString(), rgb));
        }
    }
}
