package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.Wire;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * What the dungeon's modules offer each other. Each interface is implemented by exactly one module and set
 * here when the dungeon starts ({@link DungeonManager}); everyone else calls through these fields and never
 * names another module's classes.
 */
final class Services {

    /** Set by the power-up module. */
    static PowerUps powerUps;
    /** Set by the treasure module (it owns the consumable list). */
    static Consumables consumables;
    /** Set by the treasure module. */
    static Treasures treasures;
    /** Set by the shop module (it owns the weapon pool). */
    static Weapons weapons;
    /** Set by the mob module. */
    static MobSpawns mobs;
    /** Set by the boss module. */
    static BossHealth bosses;
    /** Set by the boss module: the bosses by id, for the practice room. */
    static BossRoster bossRoster;
    /** Set by the record module; null while records are off (dungeon.db could not be opened). Callers check. */
    static Records records;
    /** One handler per room type; a type without one is an empty room. */
    static final Map<RoomType, RoomHandler> handlers = new EnumMap<>(RoomType.class);

    private Services() {
    }

    // ---- health -------------------------------------------------------------------------

    /** A boss keeps its health in a pool of the boss module's, not on the entity. */
    interface BossHealth {
        /** The share of its health the boss this body belongs to has left (0 to 1), or -1 if it is no boss body. */
        double fraction(LivingEntity body);
    }

    /** Every boss by id, and a way to make a room's next fight a chosen one (the practice room). */
    interface BossRoster {
        List<String> ids();

        String name(String id);

        /** The depth zone the boss belongs to, as shown ("얕은 곳", ...). */
        String zone(String id);

        /** Whether the boss always comes in the same form, whatever {@link #prepare} asks for. */
        boolean oneForm(String id);

        /** Why this player cannot meet the boss, to be told to them, or null if they can. */
        @Nullable String refusal(Player player, String id);

        /** The next fight started in this boss room is this boss, in this form. */
        void prepare(Room room, String id, boolean awakened, boolean strong);

        /** The boss waiting in this room or fighting there; null in other rooms. */
        @Nullable BossInRoom inRoom(Room room);

        /** The look of the floor on which this room's boss waits, or null when the room has none. */
        @Nullable FloorTheme theme(Room room);
    }

    /** A boss room's boss: its id and form. */
    record BossInRoom(String id, boolean awakened, boolean strong) {
    }

    /** Writes what happens in the dungeon to dungeon.db, which the record site reads. */
    interface Records {
        /**
         * The player just got one stack of a power-up. origin is the pick's {@link PickSpec#key()}, or "shop"
         * for one bought without a pick; combos are the player's active combo names in lower case.
         */
        void powerTaken(Player player, String powerId, String origin, Collection<String> combos);

        /**
         * The player now holds this weapon (starting weapon, purchase, treasure, practice menu). Kept so the
         * exit row can name it: the weapon module forgets the player before the records module hears onLeave.
         */
        void weaponEquipped(Player player, String family, int tier);

        /** The player just took this relic into the off hand, in place of the one they had. */
        void relicEquipped(Player player, String relicId);
    }

    /**
     * The share of its health a mob has left (0 to 1), read from the boss's pool for a boss. Effects that
     * depend on a low-health target ask here.
     */
    static double healthFraction(LivingEntity mob) {
        double pooled = bosses == null ? -1 : bosses.fraction(mob);
        if (pooled >= 0) {
            return pooled;
        }
        org.bukkit.attribute.AttributeInstance max = mob.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        return max == null || max.getValue() <= 0 ? 1 : Math.clamp(mob.getHealth() / max.getValue(), 0, 1);
    }

    // ---- power-ups ----------------------------------------------------------------------

    /**
     * One "pick n of these" offer.
     *
     * @param key        identifies the offer: the options are rolled once per (player, key) and stay the same
     *                   when the pick is opened again, and a key that has been picked can't be opened again.
     *                   Keys start with the owning module's name, e.g. {@code "treasure:<room>"},
     *                   {@code "boss:<depth>"}, {@code "altar:<room>"}.
     * @param options    how many options are shown (3, or 4 after a strong boss)
     * @param picks      how many of them the player takes (1, or 2 for a contract's "피의 몫")
     * @param zoneShift  0 rolls rarities by the current depth zone, 1 by the zone one deeper (boss rewards)
     * @param minRarity  0 any, 1 at least 귀함 on every slot (rolled 70% 귀함 / 30% 신비), 2 신비 only
     * @param highSlot   one slot is forced one rarity above what it rolled
     * @param reroll     the pick offers one paid reroll (30 × 1.15^(D-1) silver)
     * @param allowTrade 거래 power-ups may take a slot
     * @param onDone     run once when the player has taken their picks, or null
     */
    record PickSpec(String key, int options, int picks, int zoneShift, int minRarity, boolean highSlot, boolean reroll,
                    boolean allowTrade, @Nullable Runnable onDone) {

        /** The ordinary treasure-room offer: 3 options, pick 1, current zone, a reroll, trades allowed. */
        static PickSpec standard(String key) {
            return new PickSpec(key, 3, 1, 0, 0, false, true, true, null);
        }
    }

    /** A power-up for sale. */
    interface PowerOffer {
        /** How it shows in a shop window (name coloured by rarity, effect and count in the lore). */
        ItemStack icon(Player player);

        String name();

        /** 0 보통, 1 귀함, 2 신비: the shop multiplies the price by 1.5 per step. */
        int rarityStep();

        /** The same as {@link #icon} for the window of the mod. */
        Wire.Supply supply(Player player);
    }

    interface PowerUps {
        /** Stages the pick in front of the player, or tells them why not (already picked). */
        default void openPick(Player player, PickSpec spec) {
            openPick(player, spec, null);
        }

        /**
         * Stages the pick, or tells the player why not (already picked). The candidates rise over {@code site},
         * the middle of the floor under whatever the player clicked (an altar, a pedestal, a chest); null puts
         * the stage a few blocks in front of them.
         */
        void openPick(Player player, PickSpec spec, @Nullable Location site);

        /**
         * Whether a pick is being staged for the player. While it is, their right clicks belong to the stage:
         * everything else that reacts to a right click in the dungeon asks here first and stays out.
         */
        boolean choosing(Player player);

        /** Whether the player has already taken the picks of this key. */
        boolean picked(Player player, String key);

        /** Rolls one power-up the player can still take, by the depth's rarity table, or null if none is left. */
        @Nullable PowerOffer rollOffer(Player player, Random random, int depth);

        /** Gives the offered power-up (stacking it), with the pick sound and action bar. False if it is maxed by now. */
        boolean grant(Player player, PowerOffer offer);

        /** The hotbar-7 indicator item: count, list, totals, then every module's {@link DungeonModule#indicatorLore}. */
        ItemStack indicator(Player player);

        /** Right-click on the indicator: the full list in chat. */
        void showList(Player player);

        // The practice room picks power-ups by hand.

        /** Every power-up's id, in table order. */
        List<String> powerIds();

        /** The power-up as a menu icon, with how many the player holds. */
        ItemStack powerIcon(Player player, String id);

        /** Adds one stack of the power-up, with the usual feedback. False if maxed or unknown. */
        boolean grant(Player player, String id);

        /** Takes every power-up from the player and undoes what they changed. */
        void clear(Player player);

        /**
         * So many daggers a player has called back are all there again: 칼바람 may make them circle the player.
         * Returns for how many ticks they do, 0 when they just go to their places.
         */
        int daggersBack(Player player, int count);
    }

    // ---- consumables --------------------------------------------------------------------

    interface Consumables {
        /** 흔함 · 드묾 · 희귀, in this order. */
        enum Rarity { COMMON, UNCOMMON, RARE }

        /** Id of the plain 회복 물약. */
        String HEAL = "heal";
        /** Id of the 녹슨 열쇠. */
        String RUSTY_KEY = "rusty_key";
        /** Id of the 폭탄. */
        String BOMB = "bomb";

        List<String> ids();

        String name(String id);

        Rarity rarity(String id);

        /** The item for hotbar slots 2-6, tagged and with its stack limit set. */
        ItemStack item(String id, int amount);

        /** A random consumable open at this depth, between the two rarities (inclusive), commoner ones likelier. */
        String random(Random random, int depth, Rarity min, Rarity max);

        /** How many of the id the player carries. */
        int count(Player player, String id);

        /** Takes one of the id from the player's slots; false if they have none. */
        boolean take(Player player, String id);

        /** The consumable for a window of the mod. */
        Wire.Supply supply(Player player, String id);
    }

    // ---- treasure-room state other modules read -----------------------------------------

    interface Treasures {
        /** Discount tokens the player holds (0 to 2). */
        int discountTokens(Player player);

        /** Uses one token (the shop applies 30% off one item); false if the player has none. */
        boolean useDiscountToken(Player player);

        /** The player's boon and the rooms left of it as one short line ("사냥꾼의 가호 · 방 2개"), or null. */
        @Nullable String boon(Player player);

        /** What the player's curse does as one short line ("최대 체력 −4"), or null. */
        @Nullable String curse(Player player);

        /** Every relic's id (the practice room). */
        List<String> relicIds();

        /** The relic as an item, for the player's menu: what it says depends on whether they have the MCUtil mod. */
        ItemStack relicIcon(Player player, String id);

        /**
         * Puts the relic in the player's off hand, replacing what was there. False if the player's MCUtil mod is too
         * old for it, which the player is told.
         */
        boolean equipRelic(Player player, String id);

        // The keys and slots of the MCUtil mod.

        /** The relic in the player's off hand and when it can be used, or null. */
        @Nullable RelicStatus relicStatus(Player player);

        /** The server tick from which the player can use a consumable again. */
        int nextConsumable(Player player);

        /** Uses the consumable in this inventory slot as if it were held; a drink is finished at once. */
        void useConsumable(Player player, int slot);
    }

    /**
     * A worn relic. {@code ready} is the server tick from which it can be used, {@code cooldown} how many ticks it
     * rests after a use, {@code spent} whether it is used up for this room, {@code charge} of {@code chargeOf} how
     * full it is (0 of 0 for a relic that does not fill).
     */
    record RelicStatus(String id, String name, int ready, int cooldown, boolean spent, int charge, int chargeOf) {
    }

    // ---- weapons ------------------------------------------------------------------------

    /** A weapon that can be bought or taken: family, tier and traits fixed. */
    interface WeaponOffer {
        /** The weapon as it will sit in hotbar slot 1 (name, lore, attributes). */
        ItemStack item();

        /** "sword", "axe", "dagger", "resonance" or "trident". */
        String family();

        /** 1 낡은, 2 벼린, 3 명장의, 4 전승의. */
        int tier();

        /** The shop price at this depth, before discounts and trade-in. */
        int price(int depth);

        String name();
    }

    interface Weapons {
        /** Entry: a random family at tier 1 into hotbar slot 1. */
        void giveStarting(Player player);

        /** Puts the player's current weapon back into slot 1 if it is missing (a trident that never returned). */
        void reissue(Player player);

        /** Base damage of one hit of the current weapon, before the player's damage stats. */
        double power(Player player);

        /** The current weapon's family. */
        String family(Player player);

        /** The current weapon, for showing and for swapping back. */
        WeaponOffer current(Player player);

        /**
         * Rolls a weapon from the shop pool of this depth (tier by the zone's table, never below the player's
         * current tier, traits from tier 3).
         *
         * @param family the family to roll, or null for any
         */
        WeaponOffer roll(Player player, Random random, int depth, @Nullable String family);

        /** All five families. */
        List<String> families();

        /** The highest tier there is. */
        int maxTier();

        /** How many traits a weapon of this tier has (0 below the trait tier). */
        int traitCount(int tier);

        /** Ids of the traits a weapon of the family can have. */
        List<String> traits(String family);

        String traitName(String id);

        /**
         * A weapon made to order (the practice room). Traits that don't fit the family or are past the
         * tier's count are left out; null rolls the tier's count at random.
         */
        WeaponOffer make(String family, int tier, @Nullable List<String> traits);

        /**
         * Replaces the weapon in slot 1 with the offer. {@code paid} is remembered for the 25% trade-in of a
         * later purchase (0 for a weapon that was not bought).
         */
        void equip(Player player, WeaponOffer offer, int paid);
    }

    // ---- mobs ---------------------------------------------------------------------------

    interface MobSpawns {
        /**
         * Spawns one ordinary mob from the depth's pool with the run's and party's multipliers, targeting the
         * nearest player, and adds it to {@link Room#mobs} when {@code counted}.
         *
         * @param reward  false for summons and guards: no silver, no drops ({@link DungeonKeys#NO_REWARD})
         * @param counted whether the room's fight waits for this mob to die
         */
        LivingEntity spawnRegular(DungeonRun run, Room room, Location at, boolean reward, boolean counted);

        /**
         * Spawns a mob of the given vanilla type as an elite of this depth (elite health, scale, one or more
         * affixes), with no silver and no drops of its own: the caller rewards the kill. For the mimic, the
         * thing in the pond, the angry merchant.
         */
        LivingEntity spawnElite(DungeonRun run, Room room, Location at, EntityType type, String name);

        /** Health of a plain melee mob of this depth, run and party size: the yardstick for allies and guards. */
        double referenceHealth(DungeonRun run);

        /** Damage of a plain melee mob's hit at this depth and run. */
        double referenceDamage(DungeonRun run);

        /** How far the waves of the fight going on have come, or null without a fight or in one of a single wave. */
        Wire.@Nullable Wave wave(DungeonRun run);

        // The practice room spawns mobs by hand.

        /** Every mob kind's id, roughly by the depth it first appears at. */
        List<String> kindIds();

        String kindName(String id);

        /** The vanilla type of the kind, for a spawn-egg icon. */
        EntityType kindType(String id);

        /** Every elite affix's id. */
        List<String> affixIds();

        String affixName(String id);

        /**
         * Spawns one mob of the kind (a whole pack for a pack kind) with this run's numbers, paying silver as a
         * wave mob would, not waited for by the room. An elite takes {@code affixes}, or random ones when empty.
         */
        List<LivingEntity> spawnKind(DungeonRun run, Room room, Location at, String id, boolean elite,
                                     java.util.Collection<String> affixes);
    }
}
