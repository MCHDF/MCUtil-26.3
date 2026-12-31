package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.QueenActs;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The boss registry: one row per boss with its id, name, home zone, health from the design table and the
 * class that fights. Adding a boss is one {@link BossFight} subclass and one row here; the pools are built
 * from the rows' zones.
 */
enum BossType {
    BOG_ARCHER("bog_archer", "늪의 사수", Depth.Zone.SHALLOW, 170, 6.8, BossBogArcher::new),
    SAND_KING("sand_king", "모래 무덤 왕", Depth.Zone.SHALLOW, 200, 7.3, BossSandKing::new),
    SLIME_LORD("slime_lord", "끈적 군주", Depth.Zone.SHALLOW, 210, 6.5, BossSlimeLord::new),
    GALE_CASTER("gale_caster", "회오리 술사", Depth.Zone.MIDDLE, 280, 6.5, BossGaleCaster::new),
    SWAMP_WITCH("swamp_witch", "늪지 마녀", Depth.Zone.MIDDLE, 260, 7.2, BossSwampWitch::new),
    FROST_HUNTER("frost_hunter", "서리 사냥꾼", Depth.Zone.MIDDLE, 300, 7.3, BossFrostHunter::new),
    RAID_CHIEF("raid_chief", "약탈단 두목", Depth.Zone.DEEP, 480, 7.1, BossRaidChief::new),
    FANG_PRIEST("fang_priest", "송곳니 대사제", Depth.Zone.DEEP, 420, 7.2, BossFangPriest::new),
    BASTION_CHAMPION("bastion_champion", "성채 투사", Depth.Zone.DEEP, 480, 6.9, BossBastionChampion::new),
    FLAME_WATCHER("flame_watcher", "화염 감시자", Depth.Zone.DEEP, 400, 6.8, BossFlameWatcher::new),
    BLACK_KNIGHT("black_knight", "검은 성의 기사", Depth.Zone.ABYSS, 650, 7.4, BossBlackKnight::new),
    PALE_TREE("pale_tree", "창백한 고목", Depth.Zone.ABYSS, 600, 6.8, BossPaleTree::new),
    DEEP_WARDEN("deep_warden", "심연의 파수꾼", Depth.Zone.ABYSS, 800, 8, BossDeepWarden::new),
    VOID_QUEEN(QueenActs.ID, "공허의 여왕", Depth.Zone.ABYSS, 960, 14, QueenActs.ENTRANCE, true, BossVoidQueen::new);

    /** Which boss a boss room got, and in which form; one that is {@link #drawn} has only one. */
    record Pick(BossType type, boolean awakened, boolean strong) {
        Pick {
            awakened |= type.drawn;
            strong &= !type.drawn;
        }
    }

    final String id;
    final String name;
    /** The zone whose pool the boss is in; its phase count comes from here. */
    final Depth.Zone zone;
    /** Health and attack in its home zone, before floor, depth, run and party factors. */
    final double health;
    final double attack;
    /** How many seconds its appearance takes in the MCUtil mod (docs/entrances.md there). */
    final double entrance;
    /**
     * Whether the MCUtil mod draws the whole fight and not only the entrance. Nobody is to meet such a boss whose mod
     * has not said that it can ({@link moe.mchdf.util.mod.ModLink#draws}), so it is in no pool. It is always awakened
     * and never a strong one, and rolls no traits.
     */
    final boolean drawn;
    final Function<BossFight.Spec, BossFight> factory;

    BossType(String id, String name, Depth.Zone zone, double health, double entrance, Function<BossFight.Spec, BossFight> factory) {
        this(id, name, zone, health, BossZone.attack(zone), entrance, false, factory);
    }

    BossType(String id, String name, Depth.Zone zone, double health, double attack, double entrance, boolean drawn,
             Function<BossFight.Spec, BossFight> factory) {
        this.id = id;
        this.name = name;
        this.zone = zone;
        this.health = health;
        this.attack = attack;
        this.entrance = entrance;
        this.drawn = drawn;
        this.factory = factory;
    }

    /** The bosses of one zone that may come on any of its floors. */
    static List<BossType> pool(Depth.Zone zone) {
        List<BossType> pool = new ArrayList<>();
        for (BossType type : values()) {
            if (type.zone == zone && !type.drawn) {
                pool.add(type);
            }
        }
        return pool;
    }
}
