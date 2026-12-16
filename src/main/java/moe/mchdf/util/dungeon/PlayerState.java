package moe.mchdf.util.dungeon;

import org.bukkit.scoreboard.Scoreboard;

import java.util.UUID;

/** One player's progress inside a dungeon entry. None of it outlives the entry except the confirmed rewards. */
final class PlayerState {

    /** Every numeric change the modules have put on this player. See {@link Stats}. */
    final Stats stats = new Stats();
    /** Down in a party: spectating until revived or until the floor's boss dies. */
    boolean down;
    /** The dungeon inventory is in place: false while the first floor is still being built. */
    boolean admitted;

    /** The silver wallet: earned from mobs and rooms, spent in shops, gone when the player leaves. */
    int silver;
    /** Rewards of the runs already cleared; kept even if the player dies or gives up later. */
    int seals;
    int upperSeals;
    int feathers;
    /** Chose "next run" after a run clear; the run starts when everyone left has. */
    boolean wantsContinue;
    /** Consecutive checks with an empty weapon slot (a thrown trident that never came back is re-issued). */
    int weaponMissing;

    /** Position in the order players went down; the first down is the first revived. */
    int downOrder;
    /** The party member a downed player is watching. */
    UUID watching;
    /** Server tick of the last left click that moved a downed player's view on. */
    int lastCycleTick;
    /** Server tick of the player's last melee hit that counted, for the spam gate of {@link DungeonManager}. */
    int lastMeleeTick = -1000;
    /** Server tick until which the player takes no damage ({@link DungeonApi#invulnerable}). */
    int invulnerableUntil;
    /** The scoreboard the player had before the dungeon's sidebar replaced it. */
    Scoreboard previousBoard;

    /** Why a player left an entry, for the record site. */
    enum Exit { RETURN, DEAD, GAVE_UP, QUIT }

    /** Why the player is leaving: set just before the core takes them out (onLeave reads it). Null counts as QUIT. */
    Exit exit;
}
