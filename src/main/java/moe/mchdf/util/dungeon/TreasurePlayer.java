package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.Wire;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the treasure module remembers about one player for as long as they are in an entry: cooldowns, timed
 * buffs, the boon, the discount tokens and the curse. Times are server ticks ({@code Bukkit.getCurrentTick()}).
 */
final class TreasurePlayer {

    /** The tick from which a consumable can be used again (the shared cooldown). */
    int nextUse;
    /** The last tick the player clicked a pedestal: a click on one never also uses the item in hand. */
    int lastPedestalClick = -1000;

    int stoneskinUntil;
    int berserkUntil;
    /** New harmful potion effects are refused until this tick (정화 우유). */
    int purifyUntil;
    /** Half of the damage taken is blocked and thrown back until this tick (가시 껍데기). */
    int thornsUntil;
    /** Weapon hits heal until this tick (핏빛 눈물). */
    int tearUntil;
    /** Heals still owed by a 큰 회복 물약 and the tick of the next one. */
    int regenPulses;
    int nextRegen;

    @Nullable BoonType boon;
    /** Cleared combat or boss rooms until the boon ends. */
    int boonRooms;

    int tokens;

    @Nullable TreasureCurse curse;
    /** Combat rooms the "+1 wave" curse still applies to. */
    int curseRooms;

    /** Per relic, the tick from which it is ready again. A swapped-out relic keeps its cooldown. */
    final Map<RelicType, Integer> relicReady = new EnumMap<>(RelicType.class);
    /** Rooms of this floor the 탐욕의 우상 has been used in. */
    final Set<Room> idolRooms = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Whether the idol currently shows as on cooldown. */
    boolean idolLocked;

    /** The boon in the equipment window. A curse is written under it, or stands in its place when there is none. */
    Wire.GearPiece gear() {
        List<Wire.GearNote> notes = new ArrayList<>();
        String ends = curse == TreasureCurse.RESTLESS ? "남은 전투 방 " + curseRooms + "개" : "이 층 보스를 잡으면 풀려요";
        if (boon == null) {
            notes.add(GearSheet.note(curse.description));
            return new Wire.GearPiece("BOON", "curse", curse.label, "RED", 0, 0, ends, notes);
        }
        notes.add(GearSheet.note(boon.description));
        notes.add(GearSheet.note("전투 방이나 보스 방을 " + boonRooms + "개 더 깨면 끝나요"));
        if (curse != null) {
            notes.add(GearSheet.note("RED", curse.label, curse.description + ". " + ends));
        }
        return new Wire.GearPiece("BOON", boon.name().toLowerCase(Locale.ROOT), boon.label, "GREEN", 0, 0,
                "남은 방 " + boonRooms + "개", notes);
    }
}
