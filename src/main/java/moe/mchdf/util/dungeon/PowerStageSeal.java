package moe.mchdf.util.dungeon;

import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.concurrent.ThreadLocalRandom;

/** One seal: eight small blocks stuck together as a 2×2×2 cube around a block of the rarity's colour. */
final class PowerStageSeal {

    static final Material SHELL = Material.POLISHED_DEEPSLATE;
    private static final float CUBE = 0.3f;
    private static final float CORE = 0.5f;
    /** How far a cube's centre is from the seal's along each axis when the seal is closed. */
    private static final float SPREAD = 0.155f;

    private final BlockDisplay[] cubes = new BlockDisplay[8];
    private final BlockDisplay core;
    private Vector3f center;

    PowerStageSeal(PowerStage stage, Material coreBlock, Vector3f from) {
        center = new Vector3f(from);
        for (int i = 0; i < cubes.length; i++) {
            cubes[i] = stage.block(SHELL, center);
        }
        core = stage.block(coreBlock, center);
    }

    private static Vector3f corner(int i, float r) {
        return new Vector3f((i & 1) == 0 ? -r : r, (i & 2) == 0 ? -r : r, (i & 4) == 0 ? -r : r);
    }

    /** @param gap how far the cubes stand apart; 1 is closed */
    void pose(Vector3f at, float gap, float yaw, float roll, float size, int ticks) {
        center = new Vector3f(at);
        Quaternionf rot = new Quaternionf().rotateY(yaw).rotateZ(roll);
        for (int i = 0; i < cubes.length; i++) {
            Vector3f c = corner(i, SPREAD * gap * size).rotate(rot).add(center);
            PowerStageTween.block(cubes[i], c, rot, new Vector3f(CUBE * size), ticks);
        }
        PowerStageTween.block(core, center, rot, new Vector3f(CORE * size), ticks);
    }

    void gap(float gap, float roll, int ticks) {
        pose(center, gap, 0, roll, 1, ticks);
    }

    /** The cubes fly apart and shrink away. */
    void shatter(boolean big) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < cubes.length; i++) {
            Quaternionf rot = new Quaternionf().rotateXYZ(random.nextFloat(3), random.nextFloat(3), random.nextFloat(3));
            PowerStageTween.block(cubes[i], corner(i, big ? 1.1f : 0.7f).add(center), rot, new Vector3f(0.02f),
                    big ? 8 : 6);
        }
        PowerStageTween.block(core, center, new Quaternionf(), new Vector3f(0.02f), 2);
    }

    void remove() {
        for (BlockDisplay cube : cubes) {
            cube.remove();
        }
        core.remove();
    }
}
