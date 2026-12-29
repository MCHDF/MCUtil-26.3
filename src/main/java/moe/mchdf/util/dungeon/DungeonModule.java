package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * One part of the dungeon (bosses, mobs, power-ups, treasure, shop, secret rooms). The core
 * ({@link DungeonManager}) calls these hooks on every registered module, in registration order; every hook
 * has an empty default, so a module implements only what it needs. A module that also needs Bukkit events
 * implements {@code Listener} as well: the core registers it.
 *
 * Event priorities the modules agree on, so the pieces see each other's results:
 * <ul>
 * <li>LOW: mob and boss modules set the damage their own mobs deal to players.</li>
 * <li>NORMAL: the core computes a player's outgoing damage ({@link #onHit}, then {@link #afterHit}).</li>
 * <li>HIGH: the core applies a player's incoming reductions ({@link #onHurt}).</li>
 * <li>HIGHEST: the core handles a lethal hit ({@link #onLethal}); the boss module takes a boss's damage out
 * of the event into its own health pool.</li>
 * </ul>
 */
interface DungeonModule {

    /** A player's hit on a dungeon mob, before it lands. Hooks change {@link #damage}. */
    final class Hit {
        final Player attacker;
        final PlayerState state;
        final DungeonRun run;
        final LivingEntity victim;
        /** The arrow, bolt or trident that hit, or null for a melee hit. */
        final @Nullable Projectile projectile;
        /** Damage so far. The core has already applied {@link Stats#damageFactor()}. */
        double damage;
        /** Set by whoever rolled a critical hit, so nobody rolls twice. */
        boolean critical;

        Hit(Player attacker, PlayerState state, DungeonRun run, LivingEntity victim, @Nullable Projectile projectile,
            double damage) {
            this.attacker = attacker;
            this.state = state;
            this.run = run;
            this.victim = victim;
            this.projectile = projectile;
            this.damage = damage;
        }

        boolean melee() {
            return projectile == null;
        }
    }

    /** Damage a player is about to take. Hooks change {@link #damage}. */
    final class Hurt {
        final Player victim;
        final PlayerState state;
        final DungeonRun run;
        /** The mob behind the damage (a projectile's shooter), or null for the environment. */
        final @Nullable LivingEntity attacker;
        final EntityDamageEvent event;
        /** Damage so far. The core has already applied {@link Stats#takenFactor()}. */
        double damage;

        Hurt(Player victim, PlayerState state, DungeonRun run, @Nullable LivingEntity attacker, EntityDamageEvent event,
             double damage) {
            this.victim = victim;
            this.state = state;
            this.run = run;
            this.attacker = attacker;
            this.event = event;
            this.damage = damage;
        }
    }

    /**
     * A dungeon mob killed by a player.
     *
     * @param room  the room the mob died in, or null
     * @param extra the killing blow was plugin damage ({@link DungeonApi#damage}): an explosion, lightning, a
     *              bleed. Kill effects must not chain from it unless a rule says so.
     */
    record Kill(Player killer, PlayerState state, DungeonRun run, @Nullable Room room, LivingEntity mob, boolean extra) {
    }

    // ---- lifecycle ----------------------------------------------------------------------

    /** A player has been admitted: dungeon inventory in place, standing in the start room. */
    default void onEnter(DungeonRun run, Player player, PlayerState state) {
    }

    /**
     * A player is out of the entry for good (returned, gave up, died alone, quit). Remove every attribute
     * modifier, effect and per-player record this module made. The core has already cleared {@link Stats}.
     */
    default void onLeave(DungeonRun run, Player player, PlayerState state) {
    }

    /** The entry is over (nobody left). Drop every per-run record. */
    default void onRunEnd(DungeonRun run) {
    }

    /** A new floor stands and the party has been moved to its start room. {@code run.depth} is already the new one. */
    default void onFloorStart(DungeonRun run) {
    }

    /** A new run (회차) begins; called before {@link #onFloorStart} of its first floor. */
    default void onRunStart(DungeonRun run) {
    }

    /** Every 10 ticks for each entry that isn't building a floor. */
    default void tick(DungeonRun run, int now) {
    }

    // ---- rooms --------------------------------------------------------------------------

    /** A fight room (combat or boss) has locked and its fight begins; {@code players} are the fighters. */
    default void onFightStart(DungeonRun run, Room room, List<Player> players) {
    }

    /** A combat or boss room has been cleared and its doors are open. */
    default void onRoomCleared(DungeonRun run, Room room, List<Player> players) {
    }

    /** The floor's boss is dead (called after {@link #onRoomCleared} for the boss room). */
    default void onBossDefeated(DungeonRun run, Room room, List<Player> players) {
    }

    // ---- combat -------------------------------------------------------------------------

    /** A player's weapon hit on a dungeon mob, before it lands. Not called for plugin damage. */
    default void onHit(Hit hit) {
    }

    /** After every {@link #onHit}: {@code hit.damage} is final. For effects that react to a hit (lifesteal, procs). */
    default void afterHit(Hit hit) {
    }

    /** Damage a player is about to take. */
    default void onHurt(Hurt hurt) {
    }

    /**
     * The hit would kill the player. Return true after saving them (set their health, tell them); the core
     * then cancels the damage. The first module to return true wins.
     */
    default boolean onLethal(DungeonRun run, Player player, PlayerState state) {
        return false;
    }

    /** A dungeon mob died to a player. */
    default void onKill(Kill kill) {
    }

    /** A player went down in a party and now spectates. */
    default void onDown(DungeonRun run, Player player, PlayerState state) {
    }

    /** A downed player is back on their feet. */
    default void onRevive(DungeonRun run, Player player, PlayerState state) {
    }

    // ---- display ------------------------------------------------------------------------

    /** Lines this module adds to the dungeon sidebar of {@code player} (a boon, discount tokens, a bounty). */
    default void sidebar(DungeonRun run, Player player, PlayerState state, List<Component> lines) {
    }

    /**
     * Shows this module's part of the dungeon to a player who has the MCUtil mod, every 2 ticks for each of them
     * (downed ones included). Meant for {@link moe.mchdf.util.mod.ModLink#state}, which only sends what changed.
     */
    default void view(DungeonRun run, Player player, PlayerState state) {
    }

    /** Fills in this module's part of the equipment window of a player who has the MCUtil mod and that window open. */
    default void gear(DungeonRun run, Player player, PlayerState state, GearSheet sheet) {
    }

    /** Lines this module adds under the power-up list in the lore of the hotbar-7 indicator (fate cards). */
    default void indicatorLore(DungeonRun run, Player player, PlayerState state, List<Component> lore) {
    }

    /** The plugin is stopping: remove entities and cancel tasks. Players have already been taken out. */
    default void shutdown() {
    }
}
