package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One player's power-ups in a dungeon entry, with the timers and once-a-floor flags their effects need. */
final class PowerState {

    /** One "pick n of these" offer in progress: rolled once, the same every time it is opened again. */
    static final class Pick {
        /** The options by position; a taken one becomes null so the others keep their place. */
        final List<@Nullable PowerType> options = new ArrayList<>();
        /** The rarity table the options were rolled by (already shifted for a boss reward). */
        final Depth.Zone zone;
        /** The spec of the latest {@code openPick}: the one whose {@code onDone} runs. */
        Services.PickSpec spec;
        int picksLeft;
        boolean rerolled;
        /** The player has watched these options being revealed: opened again, they show at once. */
        boolean revealed;

        Pick(Services.PickSpec spec, Depth.Zone zone) {
            this.spec = spec;
            this.zone = zone;
            this.picksLeft = Math.max(1, spec.picks());
        }

        boolean hasOptions() {
            for (PowerType option : options) {
                if (option != null) {
                    return true;
                }
            }
            return false;
        }
    }

    final Map<PowerType, Integer> counts = new EnumMap<>(PowerType.class);
    EnumSet<PowerCombo> combos = EnumSet.noneOf(PowerCombo.class);
    /** Offers rolled and not finished yet, by {@link Services.PickSpec#key()}. */
    final Map<String, Pick> offers = new HashMap<>();
    /** Keys whose picks have been taken. */
    final Set<String> picked = new HashSet<>();
    /** Offers in a row that showed no 신비. */
    int pity;

    boolean secondWindUsed;
    boolean oathUsed;

    /** 0 off, 1 광전사 on, 2 doubled by 벼랑 끝. */
    int berserkLevel;
    /** Server tick until which 벼랑 끝 doubles 광전사. */
    int edgeUntil;
    /** What the last tick saw, to rebuild the indicator when it changes. */
    boolean partyActive;
    String family = "";
    double warCry;

    /** The one-second window of the lifesteal and soul-harvest healing cap. */
    int healWindowStart;
    double healWindowUsed;

    int lastSneak = -1000;
    int dashReady;
    int waveReady;
    int slamReady;
    int lastSwing = -1000;
    /** Poison clouds of this player still in the air. */
    int clouds;
    /** Which whirl of daggers (칼바람) is the last one. */
    int whirl;
    /** Whether the shield generator's absorption modifier is on the player. */
    boolean shielded;

    int count(PowerType type) {
        return counts.getOrDefault(type, 0);
    }

    boolean has(PowerType type) {
        return count(type) > 0;
    }

    /** Power-ups held, stacks included. */
    int total() {
        int total = 0;
        for (int count : counts.values()) {
            total += count;
        }
        return total;
    }
}
