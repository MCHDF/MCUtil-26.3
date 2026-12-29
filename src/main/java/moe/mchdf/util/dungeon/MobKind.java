package moe.mchdf.util.dungeon;

import org.bukkit.Material;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.Bogged;
import org.bukkit.entity.Breeze;
import org.bukkit.entity.CaveSpider;
import org.bukkit.entity.Creaking;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Illusioner;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PiglinBrute;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.Silverfish;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Witch;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.Zombie;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

/**
 * The dungeon's wave mobs: vanilla mobs told apart by name, equipment, numbers and behaviour. Health and
 * attack are the values before the depth, run and party factors; a health of 0 keeps the vanilla value.
 * A kind opens at its first depth and belongs to the zone that depth lies in.
 */
enum MobKind {

    // ---- shallow (D1-2): chasers, an archer, a swarm ------------------------------------
    HUNGRY_CORPSE(Zombie.class, "굶주린 시체", 20, 3, 2, 1, Role.MELEE, Gear.worn(1, 0)),
    BONE_ARCHER(Skeleton.class, "뼈 궁수", 16, 3, 3, 1, Role.RANGED, Gear.worn(0, 0).hand(Material.BOW),
            Trait.KEEP_DISTANCE),
    FANG_SPIDER(CaveSpider.class, "독니 거미", 12, 2, 2, 1, Role.MELEE, Gear.NONE, Trait.POISON_BITE),
    SILVERFISH_SWARM(Silverfish.class, "좀벌레 떼", 6, 0.5, 2, 1, Role.MELEE, Gear.NONE, Trait.PACK),
    SAND_CORPSE(Husk.class, "모래 시체", 24, 3, 3, 2, Role.MELEE, Gear.worn(0, 2), Trait.HUNGER_HIT),

    // ---- middle (D3-4): shield, charge, blast, split, debuffs ---------------------------
    SHIELD_BEARER(Zombie.class, "방패병", 26, 4, 4, 3, Role.MELEE, Gear.worn(0, 3).offHand(Material.SHIELD),
            Trait.FRONT_SHIELD),
    CHARGING_BOAR(Hoglin.class, "돌격 멧돼지", 30, 5, 4, 3, Role.MELEE, Gear.NONE, Trait.CHARGE),
    UNSTABLE_CREEPER(Creeper.class, "불안정한 크리퍼", 16, 12, 3, 3, Role.MELEE, Gear.NONE, Trait.BLAST),
    STICKY(Slime.class, "끈적이", 0, 3, 4, 3, Role.MELEE, Gear.NONE),
    SWAMP_ARCHER(Bogged.class, "늪 궁수", 16, 3, 3, 3, Role.RANGED, Gear.worn(0, 0).hand(Material.BOW),
            Trait.REPOSITION),
    HERB_WITCH(Witch.class, "약초 마녀", 0, 3, 4, 4, Role.RANGED, Gear.NONE, Trait.DEBUFF_POTIONS),

    // ---- deep (D5-8): summons, healing, teleports, an aura ------------------------------
    WRAITH_SUMMONER(Evoker.class, "망령 소환사", 30, 6, 7, 5, Role.SUPPORT, Gear.NONE, Trait.SUMMONER),
    HEALER(Witch.class, "회복술사", 22, 0, 5, 5, Role.SUPPORT, Gear.NONE, Trait.HEALER),
    VOID_STALKER(Enderman.class, "공허 추적자", 34, 5, 5, 5, Role.MELEE, Gear.NONE, Trait.STALK),
    GUST_SPIRIT(Breeze.class, "돌풍 정령", 0, 3, 5, 5, Role.RANGED, Gear.NONE),
    BLACK_SWORDSMAN(WitherSkeleton.class, "검은 뼈 검사", 30, 5, 4, 5, Role.MELEE,
            Gear.worn(0, 0).hand(Material.STONE_SWORD), Trait.WITHER_HIT),
    GUARDIAN_KNIGHT(PiglinBrute.class, "수호 기사", 40, 6, 6, 6, Role.SUPPORT,
            Gear.worn(0, 0).hand(Material.GOLDEN_AXE), Trait.AURA),
    BATTERING_RAM(Ravager.class, "파성추", 60, 8, 9, 7, Role.MELEE, Gear.NONE, Trait.CHARGE, Trait.ROAR),

    // ---- abyss (D9+): mixed roles and gimmicks ------------------------------------------
    LAVA_SPLITTER(MagmaCube.class, "용암 분열체", 0, 5, 7, 9, Role.MELEE, Gear.NONE, Trait.FIRE_SPLIT),
    ASH_PRIEST(Blaze.class, "재의 사제", 30, 5, 6, 9, Role.RANGED, Gear.NONE, Trait.RISE),
    SHADOW_ILLUSIONIST(Illusioner.class, "그림자 환술사", 30, 4, 7, 9, Role.RANGED, Gear.NONE.hand(Material.BOW)),
    STILL_ONE(Creaking.class, "멈춘 자", 40, 6, 6, 9, Role.MELEE, Gear.NONE),
    ABYSS_SUMMONER(Evoker.class, "심연 소환사", 40, 7, 8, 10, Role.SUPPORT, Gear.NONE, Trait.SUMMONER, Trait.STALK),
    RIDER_RAM(Ravager.class, "기수 파성추", 60, 8, 14, 11, Role.KEY, Gear.NONE, Trait.CHARGE, Trait.ROAR, Trait.RIDER);

    /** What a mob is for in a wave. KEY mobs only take the key slot of a hard room's last wave. */
    enum Role { MELEE, RANGED, SUPPORT, KEY }

    /** Behaviours on top of the vanilla mob. */
    enum Trait {
        /** Backs away when a player comes within 3 blocks. */
        KEEP_DISTANCE,
        /** Its bite gives Poison I for 2 seconds. */
        POISON_BITE,
        /** Comes as three bodies that pay out together. */
        PACK,
        /** Its hit gives Hunger (for show: hunger is frozen inside) and Slowness I for 3 seconds. */
        HUNGER_HIT,
        /** Takes 70% less from the front; an axe lowers the shield for 3 seconds. */
        FRONT_SHIELD,
        /** Stomps for a second, then runs in a straight line; a wall stuns it for 2 seconds. */
        CHARGE,
        /** Blows up next to a player: no block damage, no damage to mobs. */
        BLAST,
        /** Moves somewhere else after every second arrow. */
        REPOSITION,
        /** Throws only slowness and weakness. */
        DEBUFF_POTIONS,
        /** Vexes: at most 3 alive and 6 in its life; they go when it dies. */
        SUMMONER,
        /** Never attacks, runs from players and heals the most hurt ally every 5 seconds. */
        HEALER,
        /** Teleports behind its target, announced by a sound half a second earlier. */
        STALK,
        /** Its hit gives Wither II for 3 seconds. */
        WITHER_HIT,
        /** Allies within 5 blocks take 40% less damage. */
        AURA,
        /** Pushes nearby players away with a roar. */
        ROAR,
        /** Leaves 3 seconds of fire where it splits. */
        FIRE_SPLIT,
        /** Below half health it jumps high into the air every 2 seconds. */
        RISE,
        /** Carries a summoner on its back. */
        RIDER
    }

    /**
     * What a kind holds and wears. Armor tiers: 0 none, 1 leather, 2 chainmail, 3 iron, 4 diamond; a kind
     * met in a later zone than its own wears one tier more per zone passed.
     */
    record Gear(boolean wearsArmor, int helmet, int chest, @Nullable Material hand, @Nullable Material offHand) {

        static final Gear NONE = new Gear(false, 0, 0, null, null);

        private static final Material[] HELMETS = {null, Material.LEATHER_HELMET, Material.CHAINMAIL_HELMET,
                Material.IRON_HELMET, Material.DIAMOND_HELMET};
        private static final Material[] CHESTS = {null, Material.LEATHER_CHESTPLATE, Material.CHAINMAIL_CHESTPLATE,
                Material.IRON_CHESTPLATE, Material.DIAMOND_CHESTPLATE};

        static Gear worn(int helmet, int chest) {
            return new Gear(true, helmet, chest, null, null);
        }

        Gear hand(Material item) {
            return new Gear(wearsArmor, helmet, chest, item, offHand);
        }

        Gear offHand(Material item) {
            return new Gear(wearsArmor, helmet, chest, hand, item);
        }

        /** The helmet after {@code steps} zones; a kind with no armor of its own starts wearing a helmet. */
        @Nullable Material helmet(int steps) {
            if (!wearsArmor) {
                return null;
            }
            int tier = helmet > 0 ? helmet + steps : chest > 0 ? 0 : steps;
            return HELMETS[Math.min(tier, HELMETS.length - 1)];
        }

        @Nullable Material chest(int steps) {
            if (!wearsArmor || chest == 0) {
                return null;
            }
            return CHESTS[Math.min(chest + steps, CHESTS.length - 1)];
        }
    }

    /** Bodies in a {@link Trait#PACK}. */
    static final int PACK_SIZE = 3;

    final String id;
    final Class<? extends Mob> type;
    final String label;
    /** Base health, or 0 for the vanilla value. */
    final double health;
    /** Base damage of one hit, arrow, fang or (at the centre) blast. */
    final double attack;
    final int threat;
    final int firstDepth;
    final Role role;
    final Gear gear;
    final Set<Trait> traits;

    MobKind(Class<? extends Mob> type, String label, double health, double attack, int threat, int firstDepth,
            Role role, Gear gear, Trait... traits) {
        this.id = name().toLowerCase(java.util.Locale.ROOT);
        this.type = type;
        this.label = label;
        this.health = health;
        this.attack = attack;
        this.threat = threat;
        this.firstDepth = firstDepth;
        this.role = role;
        this.gear = gear;
        this.traits = traits.length == 0 ? EnumSet.noneOf(Trait.class) : EnumSet.of(traits[0], traits);
    }

    Depth.Zone zone() {
        return Depth.zone(firstDepth);
    }

    boolean has(Trait trait) {
        return traits.contains(trait);
    }

    /** Bodies this kind puts into the room when it spawns, a rider included. */
    int heads() {
        return has(Trait.RIDER) ? 2 : bodies();
    }

    /** Bodies on their own feet. */
    int bodies() {
        return has(Trait.PACK) ? PACK_SIZE : 1;
    }

    /** Packs and the rider pair stay plain: an elite is one body. */
    boolean canBeElite() {
        return heads() == 1;
    }

    /** Slime and magma cube size, or 0 for other mobs. */
    int cubeSize() {
        return this == STICKY ? 3 : this == LAVA_SPLITTER ? 4 : 0;
    }

    /** Movement speed as a factor of the vanilla value. */
    double speed() {
        return this == FANG_SPIDER ? 0.85 : this == BLACK_SWORDSMAN ? 1.15 : 1;
    }

    /**
     * Body size as a factor of the vanilla value; model and hitbox grow together. A cave spider's own
     * 0.7 x 0.5 box is too low and narrow to hit with a thrown trident, so it gets 1.05 x 0.75.
     */
    double scale() {
        return this == FANG_SPIDER ? 1.5 : 1;
    }

    /** Seconds between two teleports of a {@link Trait#STALK} kind, in ticks. */
    int stalkPeriod() {
        return this == ABYSS_SUMMONER ? 160 : 120;
    }
}
