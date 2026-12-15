package moe.mchdf.util.dungeon;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.type.Light;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The sounds, particles and lights of a {@link PowerStage}, all sent to its player alone. The lights are
 * fake block changes: the world never changes, so whatever happens the real blocks only have to be sent again.
 */
final class PowerStageFx {

    private static final float VOLUME = 0.8f;
    /** Light blocks that have no unlit state; they are shown as a dark neighbour instead. */
    private static final Set<Material> GLOW_BLOCKS = Set.of(Material.SEA_LANTERN, Material.GLOWSTONE,
            Material.SHROOMLIGHT, Material.OCHRE_FROGLIGHT, Material.PEARLESCENT_FROGLIGHT, Material.VERDANT_FROGLIGHT);
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST,
            BlockFace.UP, BlockFace.DOWN};

    private final Player player;
    private final PowerStageFrame frame;
    /** Lamps on the player's side of the altar and beyond it, with what each looks like switched off. */
    private final Map<Block, BlockData> near = new LinkedHashMap<>();
    private final Map<Block, BlockData> far = new LinkedHashMap<>();
    private boolean nearLit = true;
    private boolean farLit = true;
    /** The air block that is shown as a light source right now, or null. */
    private @Nullable Block glowCell;

    PowerStageFx(Player player, PowerStageFrame frame, List<Block> lamps) {
        this.player = player;
        this.frame = frame;
        for (Block lamp : lamps) {
            boolean playerSide = frame.local(lamp.getLocation().add(0.5, 0, 0.5)).z >= 0;
            (playerSide ? near : far).put(lamp, dark(lamp));
        }
    }

    /** The blocks of a room that light it and can be shown dark: lit bulbs and lamps, and the glowing cubes. */
    static List<Block> lamps(Location origin, int sizeX, int sizeY, int sizeZ) {
        List<Block> lamps = new ArrayList<>();
        Block corner = origin.getBlock();
        for (int x = 0; x < sizeX; x++) {
            for (int y = 0; y < sizeY; y++) {
                for (int z = 0; z < sizeZ; z++) {
                    Block block = corner.getRelative(x, y, z);
                    Material type = block.getType();
                    if (GLOW_BLOCKS.contains(type)) {
                        lamps.add(block);
                    } else if ((type == Material.REDSTONE_LAMP || type.name().endsWith("COPPER_BULB"))
                            && block.getBlockData() instanceof Lightable lightable && lightable.isLit()) {
                        lamps.add(block);
                    }
                }
            }
        }
        return lamps;
    }

    private static BlockData dark(Block lamp) {
        BlockData data = lamp.getBlockData();
        if (data instanceof Lightable lightable) {
            lightable.setLit(false);
            return data;
        }
        for (BlockFace side : SIDES) {
            Block neighbour = lamp.getRelative(side);
            if (neighbour.getType().isOccluding() && neighbour.getBlockData().getLightEmission() == 0) {
                return neighbour.getBlockData();
            }
        }
        return Material.SMOOTH_BASALT.createBlockData();
    }

    void sound(Sound sound, float pitch) {
        player.playSound(player.getLocation(), sound, SoundCategory.MASTER, VOLUME, pitch);
    }

    // ---- lights -------------------------------------------------------------------------

    void near(boolean lit) {
        if (nearLit != lit) {
            nearLit = lit;
            lamps(near, lit);
        }
    }

    void far(boolean lit) {
        if (farLit != lit) {
            farLit = lit;
            lamps(far, lit);
        }
    }

    private void lamps(Map<Block, BlockData> lamps, boolean lit) {
        if (lamps.isEmpty()) {
            return;
        }
        lamps.forEach((block, dark) -> player.sendBlockChange(block.getLocation(), lit ? block.getBlockData() : dark));
        sound(lit ? Sound.BLOCK_COPPER_BULB_TURN_ON : Sound.BLOCK_COPPER_BULB_TURN_OFF, 1);
    }

    /** Lights the air block at the stage position with this level; 0 or less puts it out. */
    void glow(Vector3f at, int level) {
        Block cell = frame.world(at).getBlock();
        if (glowCell != null && (level <= 0 || !glowCell.equals(cell))) {
            player.sendBlockChange(glowCell.getLocation(), glowCell.getBlockData());
            glowCell = null;
        }
        if (level <= 0 || !cell.isEmpty()) {
            return;
        }
        Light light = (Light) Material.LIGHT.createBlockData();
        light.setLevel(Math.min(light.getMaximumLevel(), level));
        player.sendBlockChange(cell.getLocation(), light);
        glowCell = cell;
    }

    void restoreLights() {
        near(true);
        far(true);
        if (glowCell != null) {
            player.sendBlockChange(glowCell.getLocation(), glowCell.getBlockData());
            glowCell = null;
        }
    }

    // ---- particles ----------------------------------------------------------------------

    private static Vector3f sphere(float radius) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Vector3f v = new Vector3f((float) random.nextGaussian(), (float) random.nextGaussian(),
                (float) random.nextGaussian());
        return v.lengthSquared() < 1.0e-6f ? new Vector3f(0, radius, 0) : v.normalize(radius);
    }

    /** One particle with a direction: with a count of 0 the offset is where it flies and the extra its speed. */
    private <T> void shoot(Particle particle, Vector3f from, Vector3f dir, double speed, @Nullable T data) {
        player.spawnParticle(particle, frame.world(from), 0, dir.x, dir.y, dir.z, speed, data);
    }

    private static Particle.DustOptions dust(Color color, float size) {
        return new Particle.DustOptions(color, size);
    }

    /** Glyphs gathering on the altar from all around. */
    void enchant() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Location to = frame.world(new Vector3f(0, 1, 0));
        for (int i = 0; i < 46; i++) {
            double angle = random.nextDouble(Math.PI * 2);
            double radius = 1.4 + random.nextDouble(1.2);
            player.spawnParticle(Particle.ENCHANT, to, 0, Math.cos(angle) * radius, 0.4 + random.nextDouble(1.5),
                    Math.sin(angle) * radius, 1);
        }
    }

    void dustOut(Vector3f at, Color color, int count, double speed) {
        for (int i = 0; i < count; i++) {
            shoot(Particle.DUST, at, sphere(1), speed, dust(color, 1.2f));
        }
    }

    /** Dust around a point drifting up ({@code dirY} 1) or down (-1). */
    void dustDrift(Vector3f at, Color color, int count, float radius, float dirY) {
        for (int i = 0; i < count; i++) {
            shoot(Particle.DUST, new Vector3f(at).add(sphere(radius)), new Vector3f(0, dirY, 0), 0.3, dust(color, 1.1f));
        }
    }

    void trailIn(Vector3f to, float radius, Color color, int count, int ticks) {
        Location target = frame.world(to);
        for (int i = 0; i < count; i++) {
            trail(frame.world(new Vector3f(to).add(sphere(radius))), target, color, ticks);
        }
    }

    void trail(Location from, Location to, Color color, int ticks) {
        player.spawnParticle(Particle.TRAIL, from, 1, 0, 0, 0, 0, new Particle.Trail(to, color, ticks));
    }

    void debris(Vector3f at, int count) {
        player.spawnParticle(Particle.BLOCK, frame.world(at), count, 0.2, 0.2, 0.2, 0.1,
                PowerStageSeal.SHELL.createBlockData());
    }

    void crumble(PowerStageRig rig) {
        player.spawnParticle(Particle.ITEM, frame.world(rig.rest), 30, 0.2, 0.2, 0.2, 0.08, rig.data.icon());
    }

    void mythicRing(Vector3f at) {
        for (int i = 0; i < 70; i++) {
            double angle = i / 70.0 * Math.PI * 4;
            double speed = 0.12 + (i % 2) * 0.06;
            shoot(Particle.END_ROD, at, new Vector3f((float) Math.cos(angle), i % 5 * 0.1f, (float) Math.sin(angle)),
                    speed, null);
        }
    }

    void totem(Vector3f at) {
        player.spawnParticle(Particle.TOTEM_OF_UNDYING, frame.world(at), 70, 0.1, 0.1, 0.1, 0.4);
    }

    /** Two motes circling the candidate the player looks at. */
    void orbit(PowerStageRig rig, int now) {
        for (int k = 0; k < 2; k++) {
            double angle = now * 0.3 + k * Math.PI;
            Vector3f at = new Vector3f(rig.rest).add((float) Math.cos(angle) * 0.62f, -0.35f,
                    0.4f + (float) Math.sin(angle) * 0.62f);
            shoot(Particle.DUST, at, new Vector3f(0, 1, 0), 0.3, dust(rig.data.look().color(), 0.8f));
        }
    }

    /** A ring rising between the player and the altar. */
    void comboRing() {
        Vector3f center = frame.local(player.getLocation()).add(0, 0, -1.4f);
        for (int i = 0; i < 60; i++) {
            double angle = i / 60.0 * Math.PI * 2;
            Vector3f at = new Vector3f(center).add((float) Math.cos(angle) * 0.9f, 0.4f + i % 4 * 0.12f,
                    (float) Math.sin(angle) * 0.9f);
            shoot(Particle.DUST, at, new Vector3f(0, 1, 0), 0.6,
                    dust(Color.fromRGB(i % 2 == 0 ? 0xE0B3FF : 0xB79CFF), 1.2f));
        }
    }
}
