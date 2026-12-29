package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.Wire;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What the equipment window of the MCUtil mod shows one player, while the modules fill it in
 * ({@link DungeonModule#gear}): each writes about what it owns, in its own words. {@link ModGear} sends it.
 */
final class GearSheet {

    /** A hyphen that stands for a minus; the window writes the real sign everywhere. */
    private static final Pattern MINUS = Pattern.compile("-(?=\\d)");

    /** The weapon behind {@link #weapon}, for the numbers that depend on it. */
    @Nullable WeaponSpec spec;
    Wire.GearPiece weapon = empty("WEAPON", "무기 없음", "상점에서 살 수 있어요");
    Wire.GearPiece armor = empty("ARMOR", "갑옷 없음", "상점에서 살 수 있어요");
    Wire.GearPiece relic = empty("RELIC", "유물 없음", "하나만 지닐 수 있어요",
            note("SOFT", "빈 칸", "유물을 얻으면 F로 쓸 수 있어요"));
    Wire.GearPiece boon = empty("BOON", "가호 없음", "방 " + BoonType.ROOMS + "개 동안 이어져요",
            note("SOFT", "빈 칸", "보물 방에서 하나를 고를 수 있어요"));
    /** The list of power-ups and whatever else changes the player until the end of the entry. */
    final List<Wire.GearRow> powers = new ArrayList<>();
    /** The power-ups in it by how many the player has of each. */
    final Map<PowerType, Integer> stacks = new EnumMap<>(PowerType.class);

    private static Wire.GearPiece empty(String kind, String name, String line, Wire.GearNote... notes) {
        return new Wire.GearPiece(kind, null, name, "DIM", 0, 0, line, List.of(notes));
    }

    /** Power-ups held, stacks included. */
    int held() {
        return stacks.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** A line that names the ones below it. */
    static Wire.GearRow heading(String name) {
        return new Wire.GearRow(name, null, null, null);
    }

    /** A plain paragraph. */
    static Wire.GearNote note(String text) {
        return note(null, null, text);
    }

    /** A paragraph that begins with {@code head} in a colour of the window ({@link Wire.GearNote}). */
    static Wire.GearNote note(String tone, String head, String text) {
        return new Wire.GearNote(tone, head, MINUS.matcher(text).replaceAll("−"), null);
    }

    /** A line with a number at its end. */
    static Wire.GearNote part(String name, String value) {
        return new Wire.GearNote(null, null, name, value);
    }
}
