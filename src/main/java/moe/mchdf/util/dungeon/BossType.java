package moe.mchdf.util.dungeon;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The boss registry: one row per boss with its id, name, home zone, health from the design table and the
 * class that fights. Adding a boss is one {@link BossFight} subclass and one row here; the pools are built
 * from the rows' zones.
 */
enum BossType {
    BOG_ARCHER("bog_archer", "늪의 사수", Depth.Zone.SHALLOW, 170, BossBogArcher::new),
    SAND_KING("sand_king", "모래 무덤 왕", Depth.Zone.SHALLOW, 200, BossSandKing::new),
    SLIME_LORD("slime_lord", "끈적 군주", Depth.Zone.SHALLOW, 210, BossSlimeLord::new),
    GALE_CASTER("gale_caster", "회오리 술사", Depth.Zone.MIDDLE, 280, BossGaleCaster::new),
    SWAMP_WITCH("swamp_witch", "늪지 마녀", Depth.Zone.MIDDLE, 260, BossSwampWitch::new),
    FROST_HUNTER("frost_hunter", "서리 사냥꾼", Depth.Zone.MIDDLE, 300, BossFrostHunter::new);

    /** Which boss a boss room got, and in which form. */
    record Pick(BossType type, boolean awakened, boolean strong) {
    }

    final String id;
    final String name;
    /** The zone whose pool the boss is in; its phase count comes from here. */
    final Depth.Zone zone;
    /** Health in its home zone, before floor, run and party factors. */
    final double health;
    final Function<BossFight.Spec, BossFight> factory;

    BossType(String id, String name, Depth.Zone zone, double health, Function<BossFight.Spec, BossFight> factory) {
        this.id = id;
        this.name = name;
        this.zone = zone;
        this.health = health;
        this.factory = factory;
    }

    /** The bosses of one zone. */
    static List<BossType> pool(Depth.Zone zone) {
        List<BossType> pool = new ArrayList<>();
        for (BossType type : values()) {
            if (type.zone == zone) {
                pool.add(type);
            }
        }
        return pool;
    }
}
