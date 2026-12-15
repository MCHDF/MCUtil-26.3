package moe.mchdf.util.dungeon;

import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One candidate of a {@link PowerStage}: its seal, the floating item, the name under it, the card and the click box. */
final class PowerStageRig {

    /** Text sizes; starting values to be tuned against the game's font. */
    private static final float LABEL = 0.56f;
    private static final float CARD = 0.60f;
    private static final float SIZE = 0.76f;
    private static final float SIZE_FOCUS = 1.02f;
    private static final float SIZE_DIM = 0.64f;
    /** How far the candidate being looked at comes towards the player. */
    private static final float LEAN = 0.42f;

    enum Look { NORMAL, FOCUS, DIM }

    final PowerStageOffer.Candidate data;
    /** Where the candidate floats. Gaze angles are always measured to here, never to where it has leaned to. */
    final Vector3f rest;
    /** Null when the candidates were shown before and appear without seals. */
    final @Nullable PowerStageSeal seal;
    final ItemDisplay item;
    private final TextDisplay label;
    private final TextDisplay card;

    /** The seal is broken and the item shows. */
    boolean open;
    /** The taking sequence moves the item itself. */
    private boolean held;
    private Look look = Look.NORMAL;
    private int nextAt;
    private int nextTicks;

    PowerStageRig(PowerStage stage, PowerStageOffer.Candidate data, Vector3f rest, boolean sealed) {
        this.data = data;
        this.rest = rest;
        seal = sealed ? new PowerStageSeal(stage, data.look().core, PowerStage.SEAL_START) : null;
        item = stage.item(data.icon(), rest, data.look().color());
        label = stage.text(PowerStageCard.text(data.name(), data.look().rgb), new Vector3f(rest).add(0, -0.68f, 0), false);
        card = stage.text(data.card(), new Vector3f(rest).add(0, 0.5f, 0.12f), true);
        stage.hitbox(rest, 0.9f, 1.1f);
    }

    void reveal(int now) {
        open = true;
        PowerStageTween.to(item, rest, new Quaternionf(), new Vector3f(0.98f), 3);
        PowerStageTween.scale(label, LABEL, 4);
        nextAt = now + 3;
        nextTicks = 3;
    }

    void look(Look next, int now) {
        if (!open || look == next) {
            return;
        }
        boolean was = look == Look.FOCUS;
        boolean on = next == Look.FOCUS;
        look = next;
        item.setGlowing(on);
        int light = next == Look.DIM ? 9 : 15;
        item.setBrightness(new Display.Brightness(light, light));
        if (on || was) {
            PowerStageTween.scale(card, on ? CARD : PowerStageTween.HIDDEN, 3);
            PowerStageTween.scale(label, on ? PowerStageTween.HIDDEN : LABEL, 3);
        }
        nextAt = now;
        nextTicks = on ? 3 : 4;
    }

    /**
     * Keeps the item floating: every eight ticks it works out what the item looks like eight ticks later and
     * sends that as the next interpolation.
     *
     * @param eye the player's eye in stage coordinates
     */
    void hover(int now, Vector3f eye) {
        if (!open || held || now < nextAt) {
            return;
        }
        int ticks = nextTicks;
        float t = now + ticks;
        float phase = t / 22f + data.index() * 1.7f;
        boolean focus = look == Look.FOCUS;
        Vector3f pos = new Vector3f(rest).add(0, (float) Math.sin(phase) * 0.045f, 0);
        Vector3f toEye = new Vector3f(eye).sub(pos).mul(1, 0, 1);
        if (focus && toEye.lengthSquared() > 0.25f) {
            pos.add(new Vector3f(toEye).normalize(LEAN));
        }
        float yaw = (float) Math.atan2(toEye.x, toEye.z)
                + (float) (focus ? Math.sin(t / 9f) * 0.16 : Math.sin(phase * 0.8f) * 0.5);
        float size = focus ? SIZE_FOCUS : look == Look.DIM ? SIZE_DIM : SIZE;
        PowerStageTween.to(item, pos, new Quaternionf().rotateY(yaw), new Vector3f(size), ticks);
        nextAt = now + ticks;
        nextTicks = 8;
    }

    void foldText() {
        PowerStageTween.scale(card, PowerStageTween.HIDDEN, 2);
        PowerStageTween.scale(label, PowerStageTween.HIDDEN, 2);
    }

    /** Moves the item; from now on {@link #hover} leaves it alone. */
    void move(Vector3f pos, float yawDegrees, float size, int ticks) {
        held = true;
        PowerStageTween.to(item, pos, new Quaternionf().rotateY((float) Math.toRadians(yawDegrees)), new Vector3f(size),
                ticks);
    }

    void removeSeal() {
        if (seal != null) {
            seal.remove();
        }
    }
}
