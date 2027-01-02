package moe.mchdf.util.dungeon;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Random;

/**
 * What the dungeon's core ({@link DungeonManager}) offers its modules: who is where, the silver wallet,
 * healing, plugin damage, the consumable slots, downed players and entity clean-up. Modules never reach
 * into the manager; they hold this.
 */
interface DungeonApi {

    /** Where silver comes from: decides which multipliers apply and is logged to check the income split. */
    enum SilverSource { MOB, ROOM_CLEAR, BOSS, TREASURE, SECRET, OTHER }

    Plugin plugin();

    World world();

    /** The dungeon's shared random, for things that need no seed. */
    Random random();

    // ---- who and where ------------------------------------------------------------------

    /** The entry the player is in (on their feet or downed), or null. */
    @Nullable DungeonRun run(Player player);

    @Nullable PlayerState state(Player player);

    /** Online members still in the entry, downed ones included. */
    List<Player> players(DungeonRun run);

    /** Online members on their feet: the ones who fight, pick, buy and earn. */
    List<Player> alive(DungeonRun run);

    /** Downed members who are spectating, first down first. */
    List<Player> downed(DungeonRun run);

    boolean isDown(Player player);

    /** The room whose walls the player stands inside, or null (a doorway, between floors). */
    @Nullable Room room(Player player);

    // ---- silver -------------------------------------------------------------------------

    int silver(Player player);

    /** Adds exactly this much to one wallet: a refund, a gambling win, a sale. No multipliers. */
    void addSilver(Player player, int amount);

    /** Takes the amount if the player has it; false (and nothing taken) otherwise. */
    boolean spendSilver(Player player, int amount);

    /**
     * Silver picked up or awarded to the party: every player on their feet gets {@code amount} times their
     * own multipliers ({@link Stats.Stat#SILVER}, and {@link Stats.Stat#MOB_SILVER} for {@link SilverSource#MOB}),
     * with the action-bar "+n" and the sound. Downed players get nothing.
     */
    void earnSilver(DungeonRun run, int amount, SilverSource source);

    /**
     * Drops one iron-nugget pile worth {@code amount} with a "+n 은화" name. Whoever of the party picks it up
     * triggers {@link #earnSilver}. A pile lies for 90 seconds; a pile given a room is collected for the
     * party 3 seconds after that room is cleared.
     */
    void dropSilver(DungeonRun run, @Nullable Room room, Location at, int amount, SilverSource source);

    // ---- health and damage --------------------------------------------------------------

    double maxHealth(LivingEntity entity);

    /**
     * Heals the player through their {@link Stats.Stat#HEAL} factor, never above max health. Every heal a
     * module gives goes through here. Returns what was actually restored.
     */
    double heal(Player player, double amount);

    /** Re-applies max health, speed and attack speed from {@link PlayerState#stats}. Call after changing those. */
    void refreshStats(Player player);

    /**
     * "지금 무기 공격력": the current weapon's base damage times the player's {@link Stats#damageFactor()}.
     * Consumables, relics and power-up effects scale from this.
     */
    double weaponPower(Player player);

    /**
     * Plugin damage from a player to a mob (explosions, lightning, bleeding, thorns): credited to the player
     * for the kill, but {@link DungeonModule#onHit} and {@link DungeonModule#afterHit} do not run for it, so
     * effects never feed themselves. Bosses take it through their own health pool like any other hit.
     */
    void damage(Player source, LivingEntity target, double amount);

    /**
     * Whether the damage event being handled right now comes from {@link #damage}. Such an event names the
     * player as the damager like a melee hit does; whoever reacts to melee hits (thorns, a frontal block)
     * asks here first.
     */
    boolean pluginDamage();

    /** Makes the player take no damage for this many ticks (a dash, a revive). */
    void invulnerable(Player player, int ticks);

    // ---- items --------------------------------------------------------------------------

    /** Whether the consumable (with its amount) fits in the player's consumable slots, stacking onto its own kind. */
    boolean canFit(Player player, ItemStack consumable);

    /** Puts the consumable into the player's consumable slots, stacking onto its own kind. Returns how many did not fit. */
    int giveConsumable(Player player, ItemStack consumable);

    /** Rebuilds the hotbar-7 indicator (power-ups, fate cards) for the player. */
    void refreshIndicator(Player player);

    /**
     * Whether the player has the inventory to themselves: in creative mode in the practice room ({@link CoreCreative}).
     * Then nothing of theirs is moved or covered up to keep the dungeon's items in their slots.
     */
    boolean ownsInventory(Player player);

    // ---- downed players -----------------------------------------------------------------

    /**
     * Puts a downed player back on their feet at the location with this fraction of max health and the
     * given ticks of invulnerability. False if they are not downed.
     */
    boolean revive(Player downed, Location at, double healthFraction, int invulnerableTicks);

    // ---- entities -----------------------------------------------------------------------

    /** Remembers an entity as part of the room; it is removed when the room is. Returns the entity. */
    <T extends Entity> T track(Room room, T entity);

    /** Whether the dungeon spawned this mob (wave mob, boss, summon), allies excluded. */
    boolean isDungeonMob(Entity entity);

    boolean isBoss(Entity entity);

    boolean isElite(Entity entity);

    // ---- secret rooms -------------------------------------------------------------------

    /**
     * Breaks open any cracked secret-room wall within {@code radius} blocks of the location, as a projectile
     * hit would (a bomb's blast). Walls of a room still in a fight hold. True if one opened.
     */
    boolean crackWall(Location at, double radius);

    /**
     * Shows where the floor's secret rooms are that nobody has opened yet: they appear on the minimap and
     * their cracked walls glow through the walls for a while. {@code player} is who did it (the glow is drawn
     * from them). Returns how many walls were revealed, 0 when the floor has none left.
     */
    int revealSecrets(DungeonRun run, Player player);

    // ---- leaving ------------------------------------------------------------------------

    /** Asks the player whether to give up. In the practice room they leave at once. */
    void openGiveUp(Player player);

    /** Gives up without asking again. */
    void giveUp(Player player);

    /** Opens the menu of the practice room for a player who is in it. */
    void openPractice(Player player);

    // ---- the rest -----------------------------------------------------------------------

    /** Every registered module, in registration order. */
    List<DungeonModule> modules();

    /** A gold "던전" chat line. */
    void info(Player player, String text);

    /** A red chat line. */
    void error(Player player, String text);
}
