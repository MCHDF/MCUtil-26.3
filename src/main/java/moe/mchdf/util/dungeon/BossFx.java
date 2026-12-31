package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Collection;
import java.util.List;

/**
 * The drawing tools of the boss telegraphs: thin glass plates lying on the floor (BlockDisplay), dust
 * rings and lines, and the coloured glow of a boss. Nothing here keeps state; {@link BossFight} owns the
 * entities and removes them.
 */
final class BossFx {

    /** The warning colours of the telegraph language. */
    static final Material DANGER = Material.RED_STAINED_GLASS;
    static final Material SAFE = Material.LIME_STAINED_GLASS;
    /** What a plate flashes to just before it fires. */
    static final Material FLASH = Material.WHITE_STAINED_GLASS;

    static final Color RED = Color.fromRGB(0xE0, 0x30, 0x30);
    static final Color GREEN = Color.fromRGB(0x50, 0xC8, 0x50);
    static final Color BLUE = Color.fromRGB(0x60, 0xB0, 0xFF);
    static final Color PURPLE = Color.fromRGB(0xA0, 0x50, 0xD0);
    static final Color WHITE = Color.fromRGB(0xF0, 0xF0, 0xF0);
    static final Color SAND = Color.fromRGB(0xD8, 0xC0, 0x80);

    /** The scoreboard team of whatever players can walk through. */
    private static final String THROUGH_TEAM = "mcutil_boss_through";

    /** Plate thickness in blocks. */
    private static final float THIN = 0.05f;
    private static final Display.Brightness FULL_BRIGHT = new Display.Brightness(15, 15);
    private static final List<NamedTextColor> GLOW_COLORS = List.of(BossPattern.MELEE, BossPattern.RANGED, BossPattern.BIG);

    private BossFx() {
    }

    /** A plate of {@code sx} by {@code sz} blocks lying on the floor, centred on the display and turned by {@code yaw} radians. */
    static Transformation flat(float sx, float sz, float yaw) {
        Quaternionf rotation = new Quaternionf().rotateY(yaw);
        Vector3f shift = new Vector3f(sx / 2, 0, sz / 2).rotate(rotation).negate();
        return new Transformation(shift, rotation, new Vector3f(sx, THIN, sz), new Quaternionf());
    }

    /** A strip starting at the display and running {@code length} blocks along the direction of {@code yaw} radians. */
    static Transformation strip(float width, float length, float yaw) {
        Quaternionf rotation = new Quaternionf().rotateY(yaw);
        Vector3f shift = new Vector3f(width / 2, 0, 0).rotate(rotation).negate();
        return new Transformation(shift, rotation, new Vector3f(width, THIN, length), new Quaternionf());
    }

    /** The rotation that turns a strip's length toward the horizontal direction. */
    static float yaw(Vector direction) {
        return (float) Math.atan2(direction.getX(), direction.getZ());
    }

    /** Spawns a floor plate with the given shape. The caller registers and removes it. */
    static BlockDisplay plate(Location at, Material glass, Transformation shape, Color glow) {
        Location spot = new Location(at.getWorld(), at.getX(), at.getY(), at.getZ());
        return at.getWorld().spawn(spot, BlockDisplay.class, display -> {
            display.setPersistent(false);
            display.setBlock(glass.createBlockData());
            display.setTransformation(shape);
            display.setBrightness(FULL_BRIGHT);
            display.setGlowing(true);
            display.setGlowColorOverride(glow);
            display.setShadowRadius(0);
        });
    }

    /** Changes a display's shape smoothly over the given ticks. */
    static void morph(Display display, Transformation shape, int ticks) {
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(Math.max(1, ticks));
        display.setTransformation(shape);
    }

    static void dust(Location at, Color color, int count, double spread) {
        at.getWorld().spawnParticle(Particle.DUST, at, count, spread, spread, spread, 0, new Particle.DustOptions(color, 1.2f));
    }

    /** A ring of dust lying just above the floor. */
    static void ring(Location center, double radius, Color color) {
        World world = center.getWorld();
        int points = Math.max(8, (int) (radius * 8));
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.1f);
        for (int i = 0; i < points; i++) {
            double angle = Math.PI * 2 * i / points;
            world.spawnParticle(Particle.DUST, center.getX() + Math.cos(angle) * radius, center.getY() + 0.15,
                    center.getZ() + Math.sin(angle) * radius, 1, 0, 0, 0, 0, dust);
        }
    }

    /** Dust along the segment, one puff every {@code step} blocks. */
    static void line(Location from, Location to, Color color, double step) {
        World world = from.getWorld();
        Vector delta = to.toVector().subtract(from.toVector());
        double length = delta.length();
        if (length < 0.01) {
            return;
        }
        delta.multiply(1 / length);
        Particle.DustOptions dust = new Particle.DustOptions(color, 1f);
        for (double d = 0; d <= length; d += step) {
            world.spawnParticle(Particle.DUST, from.getX() + delta.getX() * d, from.getY() + delta.getY() * d,
                    from.getZ() + delta.getZ() * d, 1, 0, 0, 0, 0, dust);
        }
    }

    /** Particles spread evenly over a disc on the floor. */
    static void disc(Location center, double radius, Particle particle, int count) {
        center.getWorld().spawnParticle(particle, center.getX(), center.getY() + 0.3, center.getZ(), count,
                radius * 0.5, 0.2, radius * 0.5, 0.01);
    }

    /**
     * Makes the entity glow in the colour for these players, or switches the glow off with null. The outline
     * colour of a mob comes from its scoreboard team, so the team is made on each viewer's own scoreboard.
     */
    static void glow(Collection<Player> viewers, Entity entity, NamedTextColor color) {
        for (Player viewer : viewers) {
            Scoreboard board = viewer.getScoreboard();
            for (NamedTextColor other : GLOW_COLORS) {
                Team team = board.getTeam(teamName(other));
                if (other.equals(color)) {
                    if (team == null) {
                        team = board.registerNewTeam(teamName(other));
                        team.color(other);
                    }
                    team.addEntity(entity);
                } else if (team != null) {
                    team.removeEntity(entity);
                }
            }
        }
        entity.setGlowing(color != null);
    }

    /**
     * Lets the player walk through the entity. What pushes a player is worked out by their own game, which knows
     * nothing of {@code setCollidable} and asks the entity's team instead.
     */
    static void letThrough(Player viewer, Entity entity) {
        Scoreboard board = viewer.getScoreboard();
        Team team = board.getTeam(THROUGH_TEAM);
        if (team == null) {
            team = board.registerNewTeam(THROUGH_TEAM);
            team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
        }
        team.addEntity(entity);
    }

    private static String teamName(NamedTextColor color) {
        return "mcutil_boss_" + color;
    }
}
