package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Attack effects drawn with display entities instead of particles: a shockwave ring, flying debris, the
 * trail of a swing, spikes out of the floor, a column, a beam, a burst of item sprites and a patch lying
 * on the floor. Bosses and wave mobs share them.
 *
 * <p>Every effect is for show only and looks after itself: its entities are never saved and are removed
 * after a fixed time, or by {@link #clear} when the dungeon shuts down. The ones that return their entities
 * ({@link #patch}, {@link #ray}, {@link Ring}) live as long as the caller says.
 *
 * <p>A display only interpolates a change made after the client has seen it, so every effect spawns in its
 * starting shape and moves {@link #LEAD} ticks later.
 */
final class DisplayFx {

    /** Ticks between spawning a display and its first move. */
    private static final int LEAD = 2;
    private static final Display.Brightness FULL_BRIGHT = new Display.Brightness(15, 15);
    private static final Set<Entity> LIVE = new HashSet<>();
    /** From whom what is drawn right now is hidden, see {@link #plainly}; null for nobody. */
    private static @Nullable Predicate<Player> concealed;

    private DisplayFx() {
    }

    // ---- who sees it --------------------------------------------------------------------

    /**
     * Lets something be drawn for players without the mod only, because the mod draws the same in its own way. That
     * holds for whatever it draws later as well. With nobody like that in the world nothing is drawn at all.
     */
    static void plainly(World world, Runnable drawing) {
        plainly(world, ModLink::has, drawing);
    }

    /** The same for something only newer mods draw: {@code drawnByMod} says whose does. */
    static void plainly(World world, Predicate<Player> drawnByMod, Runnable drawing) {
        if (!world.getPlayers().stream().allMatch(drawnByMod)) {
            draw(drawnByMod, drawing);
        }
    }

    private static void draw(@Nullable Predicate<Player> conceal, Runnable drawing) {
        Predicate<Player> before = concealed;
        concealed = conceal;
        try {
            drawing.run();
        } finally {
            concealed = before;
        }
    }

    /** Called for every display before it appears. */
    private static void conceal(Display display) {
        if (concealed != null) {
            display.getWorld().getPlayers().stream().filter(concealed).forEach(viewer -> viewer.hideEntity(plugin(), display));
        }
    }

    // ---- lifetime -----------------------------------------------------------------------

    static Plugin plugin() {
        return JavaPlugin.getProvidingPlugin(DisplayFx.class);
    }

    private static void later(int ticks, Runnable action) {
        Plugin plugin = plugin();
        if (plugin.isEnabled()) {
            Predicate<Player> conceal = concealed;
            Bukkit.getScheduler().runTaskLater(plugin, () -> draw(conceal, action), Math.max(1, ticks));
        }
    }

    private static void expire(Entity entity, int ticks) {
        LIVE.add(entity);
        later(ticks, () -> remove(entity));
    }

    /** Removes an effect entity now. */
    static void remove(@Nullable Entity entity) {
        if (entity != null) {
            LIVE.remove(entity);
            entity.remove();
        }
    }

    /** Removes every effect still showing; called when the dungeon shuts down. */
    static void clear() {
        for (Entity entity : List.copyOf(LIVE)) {
            entity.remove();
        }
        LIVE.clear();
    }

    // ---- shapes -------------------------------------------------------------------------

    /** A block stretched to {@code sx} by {@code sy} by {@code sz}, turned by {@code turn} about its centre, which sits at {@code centre}. */
    static Transformation box(Vector3f centre, Quaternionf turn, float sx, float sy, float sz) {
        Vector3f shift = new Vector3f(sx / 2, sy / 2, sz / 2).rotate(turn).negate().add(centre);
        return new Transformation(shift, new Quaternionf(turn), new Vector3f(sx, sy, sz), new Quaternionf());
    }

    /** A bar starting at the display and running {@code length} along the direction {@code turn} gives to +Z. */
    private static Transformation bar(Quaternionf turn, float width, float height, float length) {
        Vector3f shift = new Vector3f(width / 2, height / 2, 0).rotate(turn).negate();
        return new Transformation(shift, new Quaternionf(turn), new Vector3f(width, height, length), new Quaternionf());
    }

    private static Transformation sprite(Vector3f at, float size) {
        return new Transformation(at, new Quaternionf(), new Vector3f(size, size, size), new Quaternionf());
    }

    private static Location plain(Location at) {
        return new Location(at.getWorld(), at.getX(), at.getY(), at.getZ());
    }

    private static BlockDisplay block(Location at, BlockData data, Transformation shape, @Nullable Color glow) {
        return at.getWorld().spawn(plain(at), BlockDisplay.class, display -> {
            conceal(display);
            display.setPersistent(false);
            display.setBlock(data);
            display.setTransformation(shape);
            display.setBrightness(FULL_BRIGHT);
            display.setShadowRadius(0);
            if (glow != null) {
                display.setGlowing(true);
                display.setGlowColorOverride(glow);
            }
        });
    }

    private static void morph(Display display, Transformation shape, int ticks) {
        if (display.isValid()) {
            display.setInterpolationDelay(0);
            display.setInterpolationDuration(Math.max(1, ticks));
            display.setTransformation(shape);
        }
    }

    private static float random(double from, double to) {
        return (float) ThreadLocalRandom.current().nextDouble(from, to);
    }

    private static Quaternionf tumble() {
        return new Quaternionf().rotateXYZ(random(-3, 3), random(-3, 3), random(-3, 3));
    }

    // ---- one-shot effects ---------------------------------------------------------------

    /** A ring that races outward over the floor from the spot to the radius and thins out there. */
    static void shockwave(Location floor, double radius, Material material, @Nullable Color glow) {
        Ring ring = new Ring(floor, material, glow, radius > 5 ? 20 : 12, 0.3, 0.25f, 0.12f);
        later(LEAD, () -> ring.set(radius, 0.25f, 0.12f, 6));
        later(LEAD + 6, () -> ring.set(radius, 0.02f, 0.01f, 3));
        later(LEAD + 10, ring::remove);
    }

    /** A ring that shows at its full radius for a moment: the reach of an aura or a roar. */
    static void pulse(Location floor, double radius, Material material, @Nullable Color glow) {
        Ring ring = new Ring(floor, material, glow, 12, radius, 0.02f, 0.01f);
        later(LEAD, () -> ring.set(radius, 0.2f, 0.1f, 3));
        later(LEAD + 5, () -> ring.set(radius, 0.02f, 0.01f, 5));
        later(LEAD + 11, ring::remove);
    }

    /** Chunks of the block thrown up from the spot, landing up to {@code radius} away. */
    static void debris(Location at, double radius, BlockData block, int count) {
        for (int i = 0; i < count; i++) {
            double angle = random(0, Math.PI * 2);
            float reach = (float) radius * random(0.4, 1);
            float dx = (float) Math.cos(angle) * reach;
            float dz = (float) Math.sin(angle) * reach;
            float size = random(0.18, 0.42);
            float apex = random(0.8, 2);
            BlockDisplay piece = block(at, block, box(new Vector3f(dx * 0.1f, size / 2, dz * 0.1f), new Quaternionf(), size, size, size), null);
            expire(piece, LEAD + 12);
            later(LEAD, () -> morph(piece, box(new Vector3f(dx * 0.6f, apex, dz * 0.6f), tumble(), size, size, size), 5));
            later(LEAD + 5, () -> morph(piece, box(new Vector3f(dx, 0.05f, dz), tumble(), 0.05f, 0.05f, 0.05f), 6));
        }
    }

    static void debris(Location at, double radius, Material block, int count) {
        debris(at, radius, block.createBlockData(), count);
    }

    /**
     * The trail of a swing: a glowing blade that sweeps over the fan in front of the spot, from one edge
     * to the other, at chest height.
     */
    static void sweep(Location feet, Vector direction, double radius, double halfAngle, Material material, @Nullable Color glow) {
        float middle = (float) Math.atan2(direction.getX(), direction.getZ());
        float total = (float) (halfAngle * 2);
        int stages = Math.max(1, (int) Math.ceil(total / 1.8));
        float length = (float) radius;
        Location at = plain(feet).add(0, 1, 0);
        for (int blade = 0; blade < 2; blade++) {
            float width = blade == 0 ? 0.45f : 0.2f;
            float lift = blade * 0.25f;
            int delay = blade;
            BlockDisplay display = block(at.clone().add(0, lift, 0), material.createBlockData(),
                    bar(new Quaternionf().rotateY(middle - (float) halfAngle), width, 0.05f, length), glow);
            expire(display, LEAD + delay + stages * 2 + 3);
            for (int stage = 1; stage <= stages; stage++) {
                float yaw = middle - (float) halfAngle + total * stage / stages;
                later(LEAD + delay + (stage - 1) * 2, () -> morph(display, bar(new Quaternionf().rotateY(yaw), width, 0.05f, length), 2));
            }
            later(LEAD + delay + stages * 2, () -> morph(display,
                    bar(new Quaternionf().rotateY(middle + (float) halfAngle), 0.02f, 0.02f, length), 2));
        }
    }

    /** A full turn of blades around the spot. */
    static void spin(Location feet, double radius, Material material, @Nullable Color glow) {
        for (int i = 0; i < 3; i++) {
            double angle = Math.PI * 2 * i / 3;
            sweep(feet, new Vector(Math.sin(angle), 0, Math.cos(angle)), radius, Math.PI / 3, material, glow);
        }
    }

    /**
     * Spikes of the block shooting out of the floor inside the radius, the first one in the middle. They
     * stand for {@code hold} ticks and sink back.
     */
    static void spikes(Location floor, double radius, BlockData block, int count, float height, float width, int hold) {
        for (int i = 0; i < count; i++) {
            double angle = random(0, Math.PI * 2);
            float reach = i == 0 ? 0 : (float) radius * random(0.25, 0.9);
            float x = (float) Math.cos(angle) * reach;
            float z = (float) Math.sin(angle) * reach;
            float tall = i == 0 ? height : height * random(0.5, 0.9);
            Quaternionf lean = new Quaternionf().rotateY(random(0, 6)).rotateX(i == 0 ? 0 : random(-0.3, 0.3));
            Transformation down = box(new Vector3f(x, 0, z), lean, width, 0.02f, width);
            Transformation up = box(new Vector3f(0, tall / 2, 0).rotate(lean).add(x, 0, z), lean, width, tall, width);
            BlockDisplay spike = block(floor, block, down, null);
            int delay = i % 3;
            expire(spike, LEAD + delay + hold + 9);
            later(LEAD + delay, () -> morph(spike, up, 3));
            later(LEAD + delay + 3 + hold, () -> morph(spike, down, 4));
        }
    }

    static void spikes(Location floor, double radius, Material block, int count, float height, float width, int hold) {
        spikes(floor, radius, block.createBlockData(), count, height, width, hold);
    }

    /** A column of the block (fire, for one) that shoots up from the floor, stands for {@code hold} ticks and drops. */
    static void column(Location floor, Material block, double radius, double height, int hold) {
        float wide = (float) (radius * 1.4);
        Transformation low = box(new Vector3f(0, 0.05f, 0), new Quaternionf(), wide, 0.1f, wide);
        Transformation high = box(new Vector3f(0, (float) height / 2, 0), new Quaternionf(), wide, (float) height, wide);
        BlockDisplay display = block(floor, block.createBlockData(), low, null);
        expire(display, LEAD + hold + 9);
        later(LEAD, () -> morph(display, high, 3));
        later(LEAD + 3 + hold, () -> morph(display, low, 4));
    }

    /** A beam between two points that flashes and thins away. */
    static void beam(Location from, Location to, Material material, @Nullable Color glow, float width, int hold) {
        BlockDisplay display = ray(from, to, material, glow, width);
        if (display == null) {
            return;
        }
        expire(display, LEAD + hold + 6);
        later(LEAD + hold, () -> aim(display, from, to, 0.01f, 4));
    }

    /** Item sprites that always face the viewer, flying apart from the spot and shrinking away. */
    static void burst(Location at, Material item, int count, double spread, float size) {
        ItemStack stack = new ItemStack(item);
        for (int i = 0; i < count; i++) {
            double angle = random(0, Math.PI * 2);
            float reach = (float) spread * random(0.5, 1);
            Vector3f end = new Vector3f((float) Math.cos(angle) * reach, random(0.2, 1.4), (float) Math.sin(angle) * reach);
            ItemDisplay sprite = at.getWorld().spawn(plain(at), ItemDisplay.class, display -> {
                conceal(display);
                display.setPersistent(false);
                display.setItemStack(stack);
                display.setBillboard(Display.Billboard.CENTER);
                display.setBrightness(FULL_BRIGHT);
                display.setShadowRadius(0);
                display.setTransformation(sprite(new Vector3f(), size * 0.5f));
            });
            expire(sprite, LEAD + 12);
            later(LEAD, () -> morph(sprite, sprite(end, size), 6));
            later(LEAD + 6, () -> morph(sprite, sprite(new Vector3f(end).add(0, -0.3f, 0), 0.02f), 5));
        }
    }

    /**
     * A ring of item sprites standing across {@code axis} (the line a sound wave travels), that springs out
     * from a quarter of the radius to the full radius and fades. The sprites move as entities, not by their
     * translation, because a billboard turns the translation with the sprite.
     */
    static void ring(Location center, Vector axis, double radius, Material item, int count, float size, int delay) {
        Vector[] basis = across(axis);
        ItemStack stack = new ItemStack(item);
        double turn = random(0, Math.PI * 2);
        later(delay, () -> {
            for (int i = 0; i < count; i++) {
                double angle = turn + Math.PI * 2 * i / count;
                Vector offset = basis[0].clone().multiply(Math.cos(angle)).add(basis[1].clone().multiply(Math.sin(angle)));
                Location from = plain(center).add(offset.clone().multiply(radius * 0.25));
                Location to = plain(center).add(offset.clone().multiply(radius));
                ItemDisplay sprite = itemSprite(from, stack, size * 0.6f, null);
                expire(sprite, LEAD + 9);
                later(LEAD, () -> {
                    if (sprite.isValid()) {
                        sprite.setTeleportDuration(5);
                        sprite.teleport(to);
                        morph(sprite, sprite(new Vector3f(), size), 3);
                    }
                });
                later(LEAD + 4, () -> morph(sprite, sprite(new Vector3f(), 0.02f), 5));
            }
        });
    }

    /**
     * A trail behind a flying projectile: every other tick a small sprite of the item is left where it is and
     * shrinks away. Stops when the projectile lands, is gone, or after {@code maxTicks}.
     */
    static void trail(Entity projectile, Material item, float size, int maxTicks) {
        Plugin plugin = plugin();
        if (!plugin.isEnabled()) {
            return;
        }
        ItemStack stack = new ItemStack(item);
        Predicate<Player> conceal = concealed;
        new org.bukkit.scheduler.BukkitRunnable() {
            int age;

            @Override
            public void run() {
                age += 2;
                boolean landed = projectile instanceof org.bukkit.entity.AbstractArrow arrow && arrow.isInBlock();
                if (!projectile.isValid() || landed || age > maxTicks) {
                    cancel();
                    return;
                }
                draw(conceal, () -> {
                    ItemDisplay mote = itemSprite(projectile.getLocation(), stack, size, null);
                    expire(mote, LEAD + 7);
                    later(LEAD, () -> morph(mote, sprite(new Vector3f(0, random(-0.1, 0.15), 0), 0.02f), 6));
                });
            }
        }.runTaskTimer(plugin, 1L, 2L);
    }

    /**
     * A flat blade of the block, as wide as {@code width}, that flies from the spot along the direction for
     * {@code length} blocks and thins away: a sword's wave. It is tilted a little, like the swing it came from.
     */
    static void slashWave(Location from, Vector direction, double length, double width, Material material,
                          @Nullable Color glow) {
        Vector dir = direction.clone().normalize();
        Location start = plain(from);
        start.setDirection(dir);
        Location end = start.clone().add(dir.clone().multiply(length));
        Quaternionf tilt = new Quaternionf().rotateZ(random(-0.35, 0.35));
        BlockDisplay blade = start.getWorld().spawn(start, BlockDisplay.class, display -> {
            conceal(display);
            display.setPersistent(false);
            display.setBlock(material.createBlockData());
            display.setTransformation(box(new Vector3f(), tilt, (float) width * 0.4f, 0.06f, 0.3f));
            display.setBrightness(FULL_BRIGHT);
            display.setShadowRadius(0);
            if (glow != null) {
                display.setGlowing(true);
                display.setGlowColorOverride(glow);
            }
        });
        int travel = Math.max(3, (int) Math.round(length / 1.6));
        expire(blade, LEAD + travel + 6);
        later(LEAD, () -> {
            if (blade.isValid()) {
                morph(blade, box(new Vector3f(), tilt, (float) width, 0.08f, 0.35f), 2);
                blade.setTeleportDuration(Math.min(59, travel));
                blade.teleport(end);
            }
        });
        later(LEAD + travel, () -> morph(blade, box(new Vector3f(), tilt, (float) width * 1.2f, 0.01f, 0.05f), 5));
    }

    /** Two unit vectors at right angles to the axis and to each other. */
    static Vector[] across(Vector axis) {
        Vector forward = axis.clone().normalize();
        Vector helper = Math.abs(forward.getY()) > 0.95 ? new Vector(1, 0, 0) : new Vector(0, 1, 0);
        Vector right = forward.clone().crossProduct(helper).normalize();
        Vector up = right.clone().crossProduct(forward).normalize();
        return new Vector[]{right, up};
    }

    // ---- effects the caller keeps -------------------------------------------------------

    /**
     * An item sprite facing the viewer that the caller moves about (with {@link Entity#teleport}, smoothed over
     * {@code smoothing} ticks) and ends with {@link #fling}, {@link #fade} or {@link #remove}.
     */
    static ItemDisplay orb(Location at, Material item, float size, @Nullable Color glow, int smoothing) {
        ItemDisplay display = itemSprite(at, new ItemStack(item), size, glow);
        display.setTeleportDuration(Math.clamp(smoothing, 0, 59));
        LIVE.add(display);
        return display;
    }

    /** Resizes an {@link #orb} over the ticks, and lights its glow up or puts it out. */
    static void reshape(ItemDisplay display, float size, @Nullable Color glow, int ticks) {
        if (!display.isValid()) {
            return;
        }
        morph(display, sprite(new Vector3f(), size), ticks);
        display.setGlowing(glow != null);
        if (glow != null) {
            display.setGlowColorOverride(glow);
        }
    }

    /** Sends an {@link #orb} flying to the spot, shrinking on the way, and removes it there. */
    static void fling(ItemDisplay display, Location to, int ticks) {
        if (!display.isValid()) {
            remove(display);
            return;
        }
        display.setTeleportDuration(Math.clamp(ticks, 1, 59));
        display.teleport(plain(to));
        morph(display, sprite(new Vector3f(), 0.05f), ticks);
        later(ticks + 1, () -> remove(display));
    }

    /** Shrinks an {@link #orb} away and removes it. */
    static void fade(ItemDisplay display, int ticks) {
        if (!display.isValid()) {
            remove(display);
            return;
        }
        morph(display, sprite(new Vector3f(), 0.01f), ticks);
        later(ticks + 1, () -> remove(display));
    }

    /** An item whose picture shows a blade from the lower left to the upper right, lying so that the blade points to +Z. */
    private static Transformation blade(float size) {
        // An item display shows its item from behind, so the blade starts out to the upper left.
        // The last part rolls it upright: one that points up shows its flat side ahead and behind.
        Quaternionf turn = new Quaternionf().rotateZ((float) Math.PI / 4)
                .mul(new Quaternionf().rotationTo(new Vector3f(-1, 1, 0).normalize(), new Vector3f(0, 0, 1)));
        return new Transformation(new Vector3f(), turn, new Vector3f(size, size, size), new Quaternionf());
    }

    /**
     * A sword or dagger that points along {@code way}, for the caller to move with {@link #point} and to end with
     * {@link #remove}.
     */
    static ItemDisplay blade(Location at, Vector way, ItemStack stack, float size) {
        return at.getWorld().spawn(plain(at).setDirection(way), ItemDisplay.class, display -> {
            conceal(display);
            display.setPersistent(false);
            display.setItemStack(stack);
            display.setBrightness(FULL_BRIGHT);
            display.setShadowRadius(0);
            display.setTransformation(blade(size));
            LIVE.add(display);
        });
    }

    /** Moves a {@link #blade} to the spot and turns it, smoothed over so many ticks. */
    static void point(ItemDisplay display, Location at, Vector way, int smoothing) {
        if (display.getTeleportDuration() != smoothing) {
            display.setTeleportDuration(smoothing);
        }
        display.teleport(plain(at).setDirection(way));
    }

    static void resize(ItemDisplay display, float size) {
        if (display.getTransformation().getScale().x() != size) {
            display.setTransformation(blade(size));
        }
    }

    private static ItemDisplay itemSprite(Location at, ItemStack stack, float size, @Nullable Color glow) {
        return at.getWorld().spawn(plain(at), ItemDisplay.class, display -> {
            conceal(display);
            display.setPersistent(false);
            display.setItemStack(stack);
            display.setBillboard(Display.Billboard.CENTER);
            display.setBrightness(FULL_BRIGHT);
            display.setShadowRadius(0);
            display.setTransformation(sprite(new Vector3f(), size));
            if (glow != null) {
                display.setGlowing(true);
                display.setGlowColorOverride(glow);
            }
        });
    }

    /**
     * A patch of the block lying on the floor, an eight-pointed star inside the radius, that grows in. The
     * caller removes the two entities (a boss fight registers them as props).
     */
    static List<BlockDisplay> patch(Location floor, double radius, Material material, @Nullable Color glow) {
        float side = (float) (radius * Math.sqrt(2));
        List<BlockDisplay> plates = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Quaternionf turn = new Quaternionf().rotateY((float) (Math.PI / 4 * i));
            float y = 0.03f + i * 0.01f;
            BlockDisplay plate = block(floor, material.createBlockData(), box(new Vector3f(0, y, 0), turn, 0.3f, 0.04f, 0.3f), glow);
            later(LEAD, () -> morph(plate, box(new Vector3f(0, y, 0), turn, side, 0.04f, side), 5));
            plates.add(plate);
        }
        return plates;
    }

    /** A patch that removes itself after the ticks. */
    static void patch(Location floor, double radius, Material material, @Nullable Color glow, int ticks) {
        for (BlockDisplay plate : patch(floor, radius, material, glow)) {
            expire(plate, ticks);
        }
    }

    /** A thin beam from one point to another that the caller keeps pointing with {@link #aim} and removes. Null when the points coincide. */
    static @Nullable BlockDisplay ray(Location from, Location to, Material material, @Nullable Color glow, float width) {
        Transformation shape = between(from, to, width);
        if (shape == null) {
            return null;
        }
        BlockDisplay display = block(from, material.createBlockData(), shape, glow);
        display.setTeleportDuration(2);
        return display;
    }

    /** Points a {@link #ray} from one point to another over the ticks. */
    static void aim(BlockDisplay ray, Location from, Location to, float width, int ticks) {
        Transformation shape = between(from, to, width);
        if (shape == null || !ray.isValid()) {
            return;
        }
        ray.teleport(plain(from));
        morph(ray, shape, ticks);
    }

    private static @Nullable Transformation between(Location from, Location to, float width) {
        Vector3f delta = new Vector3f((float) (to.getX() - from.getX()), (float) (to.getY() - from.getY()),
                (float) (to.getZ() - from.getZ()));
        float length = delta.length();
        if (length < 0.05f) {
            return null;
        }
        Quaternionf turn = new Quaternionf().rotationTo(new Vector3f(0, 0, 1), delta.div(length));
        return bar(turn, width, width, length);
    }

    /** A ring of thin segments on the floor whose radius the caller sets; it moves there smoothly. */
    static final class Ring {
        private final List<BlockDisplay> segments = new ArrayList<>();
        private final float[] angles;

        Ring(Location floor, Material material, @Nullable Color glow, int count, double radius, float band, float height) {
            angles = new float[count];
            Location at = plain(floor).add(0, 0.04, 0);
            for (int i = 0; i < count; i++) {
                angles[i] = (float) (Math.PI * 2 * i / count);
                BlockDisplay segment = block(at, material.createBlockData(), shape(i, radius, band, height), glow);
                LIVE.add(segment);
                segments.add(segment);
            }
        }

        private Transformation shape(int index, double radius, float band, float height) {
            Quaternionf turn = new Quaternionf().rotateY(angles[index]);
            float length = (float) (2 * radius * Math.tan(Math.PI / angles.length)) * 1.03f;
            Vector3f centre = new Vector3f(0, height / 2, (float) radius).rotate(turn);
            return box(centre, turn, Math.max(0.02f, length), height, band);
        }

        void set(double radius, float band, float height, int ticks) {
            for (int i = 0; i < segments.size(); i++) {
                morph(segments.get(i), shape(i, radius, band, height), ticks);
            }
        }

        /** The entities, for a caller that wants them removed with something of its own. */
        List<BlockDisplay> segments() {
            return List.copyOf(segments);
        }

        void remove() {
            segments.forEach(DisplayFx::remove);
            segments.clear();
        }
    }
}
