package moe.mchdf.util.dungeon;

import org.jetbrains.annotations.Nullable;

/**
 * The look of a floor on which one certain boss waits: its blocks for walls, floor and ceiling, its pillars and
 * its cover, and what stands about in its rooms, with more traces of the boss the harder the room
 * ({@link ThemeRoom#k}). {@link ThemeKit} turns a theme into rooms.
 *
 * <p>The boss room is a case of its own: it stays empty, only its walls, floor and ceiling follow the theme
 * ({@link #bossWall}, {@link #bossFrame}, {@link #bossFloor}, {@link #bossCeiling}). Players with the MCUtil mod
 * see the boss's entrance change that room, and the mod only touches plain whole blocks, so nothing else may be
 * in that shell but lamps: no ice, slime, mud, leaves, stairs, bars or anything that glows. The floor shows no
 * red or lime out in the room, where attacks are announced, and not the block that boss lays down to hurt.
 *
 * <p>A theme writes block states without a namespace; {@link ThemeRoom#say} fills in directions by the wall.
 */
abstract class FloorTheme {

    /** What the merchant's stall is made of. */
    record Stall(String plank, String fence, String cloth, String stripe, String lamp, String crate) {
    }

    // ---- walls, floor and ceiling -------------------------------------------------------

    abstract String wall(ThemeRoom.Cell c);

    /** The blocks round a doorway, or null for plain wall. */
    @Nullable String frame(ThemeRoom.Cell c) {
        return null;
    }

    abstract String floor(ThemeRoom.Cell c);

    abstract String ceiling(ThemeRoom.Cell c);

    abstract String bossWall(ThemeRoom.Cell c);

    @Nullable String bossFrame(ThemeRoom.Cell c) {
        return frame(c);
    }

    abstract String bossFloor(ThemeRoom.Cell c);

    abstract String bossCeiling(ThemeRoom.Cell c);

    /** The wall in front of a secret room: near enough to the other blocks, and still to be told from them. */
    abstract String hiddenDoor();

    // ---- what stands in a room ----------------------------------------------------------

    /** The block a treasure stands on. */
    abstract String pedestal();

    abstract Stall stall();

    /** One of the four pillars of a combat room, up to the ceiling. */
    abstract void pillar(ThemeRoom r, int x, int z);

    /** One of four blocks ({@code i}) of a low wall that runs along {@code axis}: cover, two high. */
    abstract void low(ThemeRoom r, int x, int z, int i, char axis);

    /** Everything else, in every room but the boss's. */
    abstract void dress(ThemeRoom r);

    /** A last look at the finished room, when what stood in anybody's way is already gone. */
    void settle(ThemeRoom r) {
    }

    /** The stall at the north wall: a counter three blocks in, the merchant's place behind it. */
    void buildStall(ThemeRoom r) {
        Stall stall = stall();
        for (int along = -2; along <= 2; along++) {
            r.put('n', along, 3, 1, stall.plank);
        }
        for (int y = 1; y <= 3; y++) {
            r.put('n', -3, 3, y, stall.fence);
            r.put('n', 3, 3, y, stall.fence);
        }
        for (int along = -3; along <= 3; along++) {
            for (int depth = 1; depth <= 3; depth++) {
                r.put('n', along, depth, 4, along % 2 == 0 ? stall.cloth : stall.stripe);
            }
        }
        r.put('n', -2, 3, 2, stall.lamp);
        r.put('n', 2, 3, 2, stall.lamp);
        r.put('n', -4, 1, 1, stall.crate);
        r.put('n', 4, 1, 1, stall.crate);
        r.put('n', 4, 1, 2, stall.crate);
    }

    // ---- which theme --------------------------------------------------------------------

    /** The theme of the floor on which that boss waits. */
    static FloorTheme of(BossType boss) {
        return switch (boss) {
            case BOG_ARCHER -> Themes.BOG_ARCHER;
            case SAND_KING -> Themes.SAND_KING;
            case SLIME_LORD -> Themes.SLIME_LORD;
            case GALE_CASTER -> Themes.GALE_CASTER;
            case SWAMP_WITCH -> Themes.SWAMP_WITCH;
            case FROST_HUNTER -> Themes.FROST_HUNTER;
            case RAID_CHIEF -> Themes.RAID_CHIEF;
            case FANG_PRIEST -> Themes.FANG_PRIEST;
            case BASTION_CHAMPION -> Themes.BASTION_CHAMPION;
            case FLAME_WATCHER -> Themes.FLAME_WATCHER;
            case BLACK_KNIGHT -> Themes.BLACK_KNIGHT;
            case PALE_TREE -> Themes.PALE_TREE;
            case DEEP_WARDEN -> Themes.DEEP_WARDEN;
            case VOID_QUEEN -> Themes.VOID_QUEEN;
        };
    }

    private static final class Themes {
        static final FloorTheme BOG_ARCHER = new ThemeBogArcher();
        static final FloorTheme SAND_KING = new ThemeSandKing();
        static final FloorTheme SLIME_LORD = new ThemeSlimeLord();
        static final FloorTheme GALE_CASTER = new ThemeGaleCaster();
        static final FloorTheme SWAMP_WITCH = new ThemeSwampWitch();
        static final FloorTheme FROST_HUNTER = new ThemeFrostHunter();
        static final FloorTheme RAID_CHIEF = new ThemeRaidChief();
        static final FloorTheme FANG_PRIEST = new ThemeFangPriest();
        static final FloorTheme BASTION_CHAMPION = new ThemeBastionChampion();
        static final FloorTheme FLAME_WATCHER = new ThemeFlameWatcher();
        static final FloorTheme BLACK_KNIGHT = new ThemeBlackKnight();
        static final FloorTheme PALE_TREE = new ThemePaleTree();
        static final FloorTheme DEEP_WARDEN = new ThemeDeepWarden();
        static final FloorTheme VOID_QUEEN = new ThemeVoidQueen();
    }
}
