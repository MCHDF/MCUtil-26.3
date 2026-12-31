package moe.mchdf.util.dungeon;

import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Goat;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Stray;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;

/**
 * The pieces of a {@link FloorTheme} that no block can show: swords stuck in the floor, arrows in a wall, teeth,
 * torn cloth, slime running down, big banners, things hung on a wall and what stands frozen in the ice. A theme
 * writes them like a block state, with lengths in sixteenths of a block:
 *
 * <ul>
 * <li>{@code sword[kind=,facing=|rotation=,lean=,size=,deep=]}: point down, {@code deep} of it in the floor
 * <li>{@code arrows[facing=,n=,seed=]}: {@code n} arrows in the wall behind
 * <li>{@code fang[dir=,long=,wide=,of=]}: a tooth pointing that way, of bone or of the given block
 * <li>{@code cloth[facing=,color=,torn=,long=]}: a cloth hanging on the wall behind, reaching below its block
 * <li>{@code goo[facing=,long=,seed=]} or {@code goo[drop=true,long=]}: slime on the wall behind, or from above
 * <li>{@code flag[facing=,color=,marks=pattern:dye+...,big=]}: a banner on the wall behind
 * <li>{@code rack[facing=,item=,big=,flip=]}: an item flat on the wall behind, on two boards
 * <li>{@code blaze_rod[rotation=,lean=,size=]}: a rod hanging in the air
 * <li>{@code frozen[mob=,facing=]}: a creature that never moves
 * </ul>
 *
 * <p>They belong to the room ({@link Room#entities}) and go with it. None can be touched, and none is seen from
 * more than a room away.
 */
final class ThemeProps {

    private static final Set<String> KINDS = Set.of("sword", "arrows", "fang", "cloth", "goo", "flag", "rack", "blaze_rod",
            "frozen");
    /** Share of the usual 64 blocks from which a piece is drawn. */
    private static final float VIEW_RANGE = 0.5f;
    private static final float PIXEL = 1 / 16f;
    private static final Display.Brightness GLOW = new Display.Brightness(12, 0);

    private ThemeProps() {
    }

    static boolean isProp(String state) {
        int end = state.indexOf('[');
        return end > 0 && KINDS.contains(state.substring(0, end));
    }

    /** Puts the piece into the room; {@code at} is the middle of its block's foot. */
    static void spawn(Room room, Location at, String state) {
        int open = state.indexOf('[');
        Map<String, String> values = new HashMap<>();
        for (String pair : state.substring(open + 1, state.length() - 1).split(",")) {
            int is = pair.indexOf('=');
            values.put(pair.substring(0, is), pair.substring(is + 1));
        }
        Piece piece = new Piece(room, at, values);
        switch (state.substring(0, open)) {
            case "sword" -> piece.sword();
            case "arrows" -> piece.arrows();
            case "fang" -> piece.fang();
            case "cloth" -> piece.cloth();
            case "goo" -> piece.goo();
            case "flag" -> piece.flag();
            case "rack" -> piece.rack();
            case "blaze_rod" -> piece.blazeRod();
            case "frozen" -> piece.frozen();
            default -> throw new IllegalArgumentException(state);
        }
    }

    /**
     * One piece being put up. Its shape is given as it looks towards the south, in sixteenths of its block; the
     * yaw of the entities turns it the way it faces, and with the room.
     */
    private static final class Piece {
        private final Room room;
        private final Location at;
        private final Map<String, String> values;

        Piece(Room room, Location at, Map<String, String> values) {
            this.room = room;
            this.at = at;
            this.values = values;
            String side = values.getOrDefault("facing", values.getOrDefault("dir", "south"));
            float yaw = switch (side) {
                case "west" -> 90;
                case "north" -> 180;
                case "east" -> 270;
                default -> 0;
            };
            if (values.containsKey("rotation")) {
                yaw = number("rotation", 0) * 22.5f;
            }
            at.setYaw(yaw + room.turn * 90);
            at.setPitch(0);
        }

        private float number(String key, float otherwise) {
            String value = values.get(key);
            return value == null ? otherwise : Float.parseFloat(value);
        }

        private static float radians(float degrees) {
            return (float) Math.toRadians(degrees);
        }

        // ---- shapes ---------------------------------------------------------------------

        void sword() {
            float size = number("size", 20);
            float lean = radians(number("lean", 0));
            // The picture's diagonal, less what is in the ground.
            float middle = (size * 1.414f / 2 - number("deep", 5)) * PIXEL;
            item(new ItemStack(material(values.get("kind") + "_sword")),
                    new Vector3f((float) -Math.sin(lean) * middle, (float) Math.cos(lean) * middle, 0),
                    new Quaternionf().rotateZ(lean + radians(-135)), size * PIXEL);
        }

        void arrows() {
            int seed = (int) number("seed", 0);
            for (int i = 0; i < number("n", 1); i++) {
                int base = i * 7 + seed * 13;
                Vector3f middle = new Vector3f((float) (chance(base + 1) * 10 - 5) * PIXEL,
                        (float) (chance(base + 2) * 10 + 3) * PIXEL, -4.2f * PIXEL);
                Quaternionf aim = new Quaternionf().rotateY(radians((float) (chance(base + 4) - .5) * 50))
                        .rotateX(radians((float) (chance(base + 3) - .5) * 50))
                        // From the picture's corner into the wall.
                        .rotateY(radians(90)).rotateZ(radians(-45));
                item(new ItemStack(Material.ARROW), middle, aim, 0.8f);
            }
        }

        void fang() {
            float length = number("long", 16);
            float wide = number("wide", 10);
            Material of = material(values.getOrDefault("of", "bone_block"));
            Material tip = values.containsKey("of") ? of : Material.CALCITE;
            Quaternionf turn = switch (values.getOrDefault("dir", "up")) {
                case "up" -> new Quaternionf();
                case "down" -> new Quaternionf().rotateX(radians(180));
                default -> new Quaternionf().rotateX(radians(90));
            };
            // Two or three pieces, each thinner than the one before and a little further to one side: a bent point.
            int parts = length > 24 ? 3 : 2;
            for (int i = 0; i < parts; i++) {
                float share = (float) i / parts;
                float width = Math.max(1.6f, wide * (1 - (float) Math.pow(share, 1.35)));
                float aside = share * share * wide * .22f;
                box(i == parts - 1 ? tip : of, 8 - width / 2 + aside, share * length, 8 - width / 2,
                        width, length / parts, width, turn);
            }
        }

        void cloth() {
            Material wool = material(values.getOrDefault("color", "red") + "_wool");
            int torn = (int) number("torn", 0);
            float length = number("long", 28);
            int strips = 4;
            for (int i = 0; i < strips; i++) {
                float shorter = torn > 0 ? (i * 14 + torn * 5) % 11 : i == 0 || i == strips - 1 ? 5 : 1;
                box(wool, 1 + i * 3.5f, 15 - length + shorter, 1.2f, 3.5f, length - shorter, .8f, new Quaternionf());
            }
        }

        void goo() {
            float length = number("long", 24);
            if (Boolean.parseBoolean(values.get("drop"))) {
                box(Material.SLIME_BLOCK, 4, 16 - length * .35f, 4, 8, length * .35f, 8, new Quaternionf());
                box(Material.SLIME_BLOCK, 6.2f, 16 - length, 6.2f, 3.6f, length * .65f, 3.6f, new Quaternionf());
                return;
            }
            // A sheet, with a run in it where it reaches far down.
            boolean runs = length > 15;
            float sheet = length * (runs ? .5f : .8f);
            box(Material.SLIME_BLOCK, 0, 16 - sheet, 0, 16, sheet, 1.6f, new Quaternionf());
            if (runs) {
                float run = 2 + (float) chance(number("seed", 0)) * 8;
                box(Material.SLIME_BLOCK, run, 16 - length, 0, 4, length, 2.4f, new Quaternionf());
            }
        }

        void flag() {
            ItemStack banner = new ItemStack(material(values.getOrDefault("color", "white") + "_banner"));
            banner.editMeta(BannerMeta.class, meta -> {
                for (String mark : values.getOrDefault("marks", "").split("\\+")) {
                    int colon = mark.indexOf(':');
                    if (colon > 0) {
                        PatternType pattern = RegistryAccess.registryAccess().getRegistry(RegistryKey.BANNER_PATTERN)
                                .get(NamespacedKey.minecraft(mark.substring(0, colon)));
                        DyeColor dye = DyeColor.valueOf(mark.substring(colon + 1).toUpperCase(Locale.ROOT));
                        meta.addPattern(new Pattern(dye, Objects.requireNonNull(pattern, mark)));
                    }
                }
            });
            float big = number("big", 1);
            // The pole is in the wall; the cloth hangs down from the top of the block.
            item(banner, new Vector3f(0, 1 - 1.27f * big, -0.5f + 0.02f * big), new Quaternionf(), big);
        }

        void rack() {
            for (int low = 3; low <= 11; low += 8) {
                box(Material.DARK_OAK_PLANKS, 1, low, 0, 14, 2.4f, 1.4f, new Quaternionf());
            }
            boolean flip = Boolean.parseBoolean(values.get("flip"));
            item(new ItemStack(material(values.get("item"))), new Vector3f(0, .5f, -0.5f + 2.3f * PIXEL),
                    new Quaternionf().rotateZ(radians(flip ? 90 : 0)), number("big", 1));
        }

        void blazeRod() {
            ItemDisplay rod = item(new ItemStack(Material.BLAZE_ROD), new Vector3f(0, .5f, 0),
                    new Quaternionf().rotateZ(radians(45 + number("lean", 0))), number("size", 2) * .45f);
            rod.setBrightness(GLOW);
        }

        void frozen() {
            Class<? extends Mob> kind = switch (values.get("mob")) {
                case "goat" -> Goat.class;
                case "stray" -> Stray.class;
                default -> Zombie.class;
            };
            keep(at.getWorld().spawn(at, kind, mob -> {
                mob.setAI(false);
                mob.setGravity(false);
                mob.setInvulnerable(true);
                mob.setSilent(true);
                mob.setCollidable(false);
                mob.setCanPickupItems(false);
                mob.setRemoveWhenFarAway(false);
                mob.setPersistent(false);
                mob.setBodyYaw(at.getYaw());
                if (mob instanceof Zombie zombie) {
                    zombie.setAdult();
                    zombie.setShouldBurnInDay(false);
                }
                if (mob instanceof Goat goat) {
                    goat.setAdult();
                }
            }));
        }

        // ---- entities -------------------------------------------------------------------

        /** A stretch of a block: its low corner and its size, turned about the middle of the piece's own block. */
        private void box(Material of, float x, float y, float z, float width, float height, float depth, Quaternionf turn) {
            Vector3f corner = turn.transform(new Vector3f(x * PIXEL - .5f, y * PIXEL - .5f, z * PIXEL - .5f)).add(0, .5f, 0);
            keep(at.getWorld().spawn(at, BlockDisplay.class, display -> {
                display.setPersistent(false);
                display.setViewRange(VIEW_RANGE);
                display.setBlock(of.createBlockData());
                display.setTransformation(new Transformation(corner, turn,
                        new Vector3f(width * PIXEL, height * PIXEL, depth * PIXEL), new Quaternionf()));
            }));
        }

        private ItemDisplay item(ItemStack item, Vector3f middle, Quaternionf turn, float scale) {
            return keep(at.getWorld().spawn(at, ItemDisplay.class, display -> {
                display.setPersistent(false);
                display.setViewRange(VIEW_RANGE);
                display.setItemStack(item);
                display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                // The game shows items from behind here; the turn undoes that.
                display.setTransformation(new Transformation(middle, turn, new Vector3f(scale), new Quaternionf().rotateY(radians(180))));
            }));
        }

        private <T extends Entity> T keep(T entity) {
            room.entities.add(entity);
            return entity;
        }

        private static Material material(String name) {
            return Objects.requireNonNull(Material.matchMaterial(name), name);
        }

        private static double chance(double seed) {
            return ThemeRoom.chance(seed, 0, 0);
        }
    }
}
