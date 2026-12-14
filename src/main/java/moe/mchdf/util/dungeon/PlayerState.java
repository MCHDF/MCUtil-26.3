package moe.mchdf.util.dungeon;

import org.bukkit.Material;

import java.util.EnumMap;
import java.util.Map;

/** One player's progress inside a dungeon entry. None of it outlives the entry except the confirmed rewards. */
final class PlayerState {

    /** Every numeric change the modules have put on this player. See {@link Stats}. */
    final Stats stats = new Stats();
    /** Down in a party: spectating until revived or until the floor's boss dies. */
    boolean down;

    final Map<PowerUp, Integer> powerUps = new EnumMap<>(PowerUp.class);
    Material weapon;
    /** In-run currency from kills, spent in shop rooms. Shown as the experience level. */
    int coins;
    /** Free power-up picks still owed (a dungeon blessing, or a pick menu closed without choosing). */
    int pendingPicks;
    /** Rewards of the runs already cleared; kept even if the player dies or gives up later. */
    int seals;
    int upperSeals;
    int feathers;
    /** Chose "next run" after a run clear; the run starts when everyone left has. */
    boolean wantsContinue;
    /** Consecutive checks with an empty weapon slot (a thrown trident that never came back is re-issued). */
    int weaponMissing;

    int count(PowerUp powerUp) {
        return powerUps.getOrDefault(powerUp, 0);
    }

    int totalPowerUps() {
        return powerUps.values().stream().mapToInt(Integer::intValue).sum();
    }
}
