package moe.mchdf.util.dungeon;

import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Sends a display entity the pose it should reach; the client draws the straight line in between. */
final class PowerStageTween {

    /** The scale of something that is there but not to be seen yet. */
    static final float HIDDEN = 0.001f;

    private PowerStageTween() {
    }

    static Transformation pose(Vector3f pos, Quaternionf rot, Vector3f scale) {
        return new Transformation(pos, rot, scale, new Quaternionf());
    }

    static void to(Display display, Vector3f pos, Quaternionf rot, Vector3f scale, int ticks) {
        // The delay has to be set again every time, or no new interpolation starts.
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(ticks);
        display.setTransformation(pose(pos, rot, scale));
    }

    /** A block display hangs by its corner: half its size is taken off the centre it should have. */
    static void block(Display display, Vector3f center, Quaternionf rot, Vector3f scale, int ticks) {
        Vector3f half = new Vector3f(scale).mul(0.5f).rotate(rot);
        to(display, new Vector3f(center).sub(half), rot, scale, ticks);
    }

    /** Changes the size only, where the entity stands. For text displays. */
    static void scale(Display display, float scale, int ticks) {
        to(display, new Vector3f(), new Quaternionf(), new Vector3f(scale), ticks);
    }
}
