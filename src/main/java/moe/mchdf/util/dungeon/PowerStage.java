package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * One player choosing a power-up, staged in the world instead of a window. Sealed cubes rise from the altar
 * and break open one by one, the commonest first; the candidate the player looks at grows and opens its card;
 * a right click takes it and it flies to hotbar slot 7. Everything is shown to this player alone.
 *
 * <p>The stage is OPEN while the seals rise and break (a right click skips the rest), CHOOSE while it waits
 * for the player, REROLL while the candidates go back into the altar and TAKE while the chosen one is
 * presented. It runs on one 1-tick task and a {@link PowerStageTimeline} of "at tick n do this". However it
 * ends, {@link #close()} removes every entity, puts the lights back and takes off the reach modifier.
 */
final class PowerStage {

    private enum State { OPEN, CHOOSE, REROLL, TAKE, CLOSED }

    /** {@link #gaze} values that are no candidate. */
    private static final int NONE = -1;
    private static final int REROLL = -2;
    /** A display that is moved in the tick it was made may jump to the end: the first move waits this long. */
    private static final int SPAWN_DELAY = 2;
    /** Ticks the seals take to rise before the first one is revealed. */
    private static final int RISE = 20;
    /** How close to a candidate the player has to look (radians), and how much easier it is to keep one. */
    private static final float CANDIDATE_ANGLE = 0.20f;
    private static final float KEEP_ANGLE = 0.05f;
    private static final float REROLL_ANGLE = 0.13f;
    /** A click counts once the player has looked at the same thing for this long. */
    private static final int GAZE_TICKS = 5;
    /** One click can arrive as two events. */
    private static final int CLICK_GAP = 4;
    /** A right click skips the reveal from this tick on. */
    private static final int SKIP_FROM = 6;
    /** Walking this far from the altar closes the stage; the candidates stay as they are. */
    private static final double MAX_DISTANCE = 8;
    /** The candidates float about four blocks from the eye, a block more than a player reaches. */
    private static final double EXTRA_REACH = 3;
    private static final float[] START_YAW = {-0.7f, 0.5f, 0.7f};

    /** Where the seals come out of the altar. */
    static final Vector3f SEAL_START = new Vector3f(0, 0.9f, 0);
    private static final Vector3f COIN = new Vector3f(0.80f, 1.00f, 0.90f);
    private static final Vector3f INTO_ALTAR = new Vector3f(0, 0.95f, 0);
    /** Where the chosen candidate turns before it flies to the player. */
    private static final Vector3f SHOWCASE = new Vector3f(0, 1.72f, 1.50f);
    /** The air block over the altar that flashes when a 신비 breaks open. */
    private static final Vector3f GLOW = new Vector3f(0, 1.5f, 0);
    private static final float COIN_SIZE = 0.34f;
    private static final float COIN_SIZE_FOCUS = 0.46f;
    private static final float COIN_TEXT = 0.45f;

    private final Plugin plugin;
    private final Player player;
    private final PowerStageOffer.Game game;
    private final Consumer<PowerStage> onClose;
    private final NamespacedKey reachKey;
    private final PowerStageFrame frame;
    private final PowerStageFx fx;
    private final PowerStageTimeline time = new PowerStageTimeline();
    private final List<Entity> spawned = new ArrayList<>();
    /** Displays of the room that would show through the candidates; hidden from the player meanwhile. */
    private final List<Entity> covered = new ArrayList<>();
    private final List<PowerStageRig> rigs = new ArrayList<>();
    private final BukkitTask task;

    private State state = State.OPEN;
    private PowerStageOffer offer;
    private @Nullable ItemDisplay coin;
    private @Nullable TextDisplay coinText;
    private @Nullable BlockDisplay beam;
    private @Nullable PowerStageRig lastMythic;
    private int gaze = NONE;
    private int gazeSince;
    private int openedAt;
    private int lastClick = -CLICK_GAP;
    /** A power-up was given and hotbar slot 7 does not show it yet. */
    private boolean hotbarPending;
    private boolean took;
    private boolean finished;

    PowerStage(Plugin plugin, Player player, PowerStageFrame frame, List<Block> lamps, PowerStageOffer offer,
               PowerStageOffer.Game game, Consumer<PowerStage> onClose) {
        this.plugin = plugin;
        this.player = player;
        this.frame = frame;
        this.offer = offer;
        this.game = game;
        this.onClose = onClose;
        reachKey = new NamespacedKey(plugin, "power_stage_reach");
        fx = new PowerStageFx(player, frame, lamps);
        cover();
        extendReach(true);
        begin();
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    Player player() {
        return player;
    }

    /** Whether the player took a candidate and the stage played to its end. */
    boolean finished() {
        return finished;
    }

    /** The middle of the floor under the stage's altar. */
    Location origin() {
        return frame.origin().clone();
    }

    /** Where candidate {@code slot} of {@code slots} floats: a shallow arc that opens towards the player. */
    private static Vector3f rest(int slot, int slots) {
        float spacing = slots <= 3 ? 1.75f : slots == 4 ? 1.5f : 6f / (slots - 1);
        float x = (slot - (slots - 1) / 2f) * spacing;
        return new Vector3f(x, 1.78f, 0.10f + 0.0816f * x * x);
    }

    // ---- opening ------------------------------------------------------------------------

    private void begin() {
        state = State.OPEN;
        openedAt = time.now();
        gaze = NONE;
        boolean sealed = !offer.revealed();
        for (PowerStageOffer.Candidate candidate : offer.candidates()) {
            rigs.add(new PowerStageRig(this, candidate, rest(candidate.index(), Math.max(1, offer.slots())), sealed));
        }
        if (offer.canReroll()) {
            boolean enough = offer.silver() >= offer.rerollCost();
            coin = item(new ItemStack(Material.IRON_NUGGET), COIN, Color.WHITE);
            coinText = text(PowerStageCard.text("다시 뽑기", 0xFFFFFF).appendNewline()
                            .append(PowerStageCard.text("은화 " + offer.rerollCost(), enough ? 0xFFE27A : 0xFF7A7A)),
                    new Vector3f(COIN).add(0, 0.19f, 0.05f), false);
            hitbox(COIN, 0.5f, 0.6f);
        }
        // A click that misses every candidate still has to reach the server, also with an empty hand.
        hitbox(new Vector3f(0, 1.9f, 0), 5f, 3.2f);

        if (!sealed) {
            time.after(SPAWN_DELAY, () -> rigs.forEach(rig -> rig.reveal(time.now())));
            time.after(SPAWN_DELAY + 4, this::ready);
            return;
        }

        fx.sound(Sound.ENTITY_ENDER_DRAGON_FLAP, 0.7f);
        fx.sound(Sound.BLOCK_STONE_PLACE, 0.8f);
        fx.enchant();
        for (int i = 0; i < rigs.size(); i++) {
            PowerStageRig rig = rigs.get(i);
            PowerStageSeal seal = rig.seal;
            if (seal == null) {
                continue;
            }
            float pitch = 1 + i * 0.2f;
            float yaw = START_YAW[rig.data.index() % START_YAW.length];
            time.after(SPAWN_DELAY + i * 3, () -> {
                seal.pose(new Vector3f(rig.rest).add(0, 0.3f, 0), 1, yaw, 0, 1, 8);
                fx.sound(Sound.BLOCK_STONE_PLACE, pitch);
            });
            time.after(SPAWN_DELAY + i * 3 + 8, () -> seal.pose(rig.rest, 1, 0, 0, 1, 4));
        }

        // The sort is stable: candidates of one rarity are revealed left to right.
        List<PowerStageRig> order = new ArrayList<>(rigs);
        order.sort(Comparator.comparing(rig -> rig.data.look()));
        lastMythic = null;
        int at = SPAWN_DELAY + RISE;
        for (PowerStageRig rig : order) {
            if (rig.data.look() == PowerStageLook.MYSTIC) {
                lastMythic = rig;
            }
            time.after(at, () -> tease(rig));
            at += rig.data.look().length;
        }
        time.after(at, this::ready);
    }

    /** Opens the seal's cracks and lets them fall back a little. */
    private void pulse(PowerStageSeal seal, int at, float gap, float roll) {
        time.after(at, () -> seal.gap(gap, roll, 2));
        time.after(at + 2, () -> seal.gap(1 + (gap - 1) * 0.35f, 0, 3));
    }

    /** The build-up before a seal breaks: longer and louder the rarer what is inside. */
    private void tease(PowerStageRig rig) {
        PowerStageSeal seal = rig.seal;
        if (seal == null) {
            return;
        }
        PowerStageLook look = rig.data.look();
        switch (look) {
            case COMMON -> {
                fx.sound(Sound.BLOCK_STONE_PLACE, 1.3f);
                seal.gap(1.25f, 0.06f, 3);
            }
            case RARE -> {
                fx.sound(Sound.BLOCK_STONE_PLACE, 1.1f);
                fx.dustDrift(rig.rest, look.color(), 14, 0.45f, 1);
                pulse(seal, 0, 1.25f, 0.10f);
                time.after(5, () -> fx.sound(Sound.BLOCK_STONE_PLACE, 1.4f));
                pulse(seal, 5, 1.45f, -0.12f);
            }
            case TRADE -> {
                fx.sound(Sound.ENTITY_WARDEN_HEARTBEAT, 0.8f);
                pulse(seal, 0, 1.20f, 0.05f);
                time.after(4, () -> fx.near(false));
                time.after(7, () -> fx.near(true));
                time.after(9, () -> {
                    fx.near(false);
                    fx.sound(Sound.ENTITY_WARDEN_HEARTBEAT, 0.9f);
                });
                pulse(seal, 9, 1.40f, -0.08f);
                time.after(12, () -> fx.near(true));
                Vector3f below = new Vector3f(rig.rest).add(0, -0.25f, 0);
                for (int k = 0; k < 5; k++) {
                    time.after(k * 4, () -> fx.dustDrift(below, Color.fromRGB(0xB3262B), 8, 0.3f, -1));
                }
                time.after(17, () -> seal.gap(0.90f, 0, 3));
            }
            case MYSTIC -> {
                fx.near(false);
                time.after(7, () -> fx.far(false));
                int[] beats = {10, 18, 25, 30};
                for (int k = 0; k < beats.length; k++) {
                    float pitch = 1 + k * 0.12f;
                    time.after(beats[k], () -> fx.sound(Sound.ENTITY_WARDEN_HEARTBEAT, pitch));
                    pulse(seal, beats[k], 1.22f + k * 0.2f, (k % 2 == 0 ? 1 : -1) * (0.05f + k * 0.03f));
                }
                for (int k = 0; k < 8; k++) {
                    time.after(8 + k * 3, () -> fx.trailIn(rig.rest, 1.5f, Color.fromRGB(0xFFC23D), 7, 12));
                }
                time.after(35, () -> {
                    seal.pose(rig.rest, 0.82f, 0, 0, 0.8f, 5);
                    fx.sound(Sound.ENTITY_ENDER_DRAGON_FLAP, 1.6f);
                });
            }
        }
        time.after(look.breakAt, () -> shatter(rig));
    }

    private void shatter(PowerStageRig rig) {
        PowerStageSeal seal = rig.seal;
        if (rig.open || seal == null) {
            return;
        }
        PowerStageLook look = rig.data.look();
        boolean mythic = look == PowerStageLook.MYSTIC;
        seal.shatter(mythic);
        rig.reveal(time.now());
        time.after(9, seal::remove);
        fx.debris(rig.rest, mythic ? 40 : 22);
        switch (look) {
            case COMMON -> fx.sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1);
            case RARE -> {
                fx.sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.2f);
                fx.sound(Sound.BLOCK_DECORATED_POT_SHATTER, 1.2f);
                fx.dustOut(rig.rest, look.color(), 26, 1);
            }
            case TRADE -> {
                fx.sound(Sound.ENTITY_WITHER_AMBIENT, 0.7f);
                fx.dustDrift(rig.rest, Color.fromRGB(0xC92D32), 20, 0.3f, -1);
                fx.dustDrift(rig.rest, Color.fromRGB(0x5A1014), 20, 0.3f, -1);
            }
            case MYSTIC -> mythicBurst(rig);
        }
    }

    private void mythicBurst(PowerStageRig rig) {
        fx.sound(Sound.ENTITY_GENERIC_EXPLODE, 1.2f);
        fx.sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 1);
        fx.mythicRing(rig.rest);
        fx.dustOut(rig.rest, Color.fromRGB(0xFFC23D), 40, 1.5);

        // A pillar of light from the floor, thinning away.
        removeBeam();
        BlockDisplay pillar = block(Material.OCHRE_FROGLIGHT, new Vector3f(rig.rest.x, 0.1f, rig.rest.z));
        beam = pillar;
        Vector3f middle = new Vector3f(rig.rest.x, 2.9f, rig.rest.z - 0.02f);
        time.after(SPAWN_DELAY, () -> PowerStageTween.block(pillar, middle, new Quaternionf(),
                new Vector3f(0.1f, 5.8f, 0.1f), 3));
        time.after(SPAWN_DELAY + 6, () -> PowerStageTween.block(pillar, middle, new Quaternionf(),
                new Vector3f(0.005f, 5.8f, 0.005f), 8));
        time.after(SPAWN_DELAY + 15, pillar::remove);

        fx.glow(GLOW, 15);
        for (int k = 1; k <= 10; k++) {
            int level = Math.round(15 - k * 1.5f);
            time.after(6 + k * 2, () -> fx.glow(GLOW, level));
        }
        // With two 신비 in one offer the room stays dark until the last one has broken.
        if (rig == lastMythic) {
            time.after(14, () -> fx.far(true));
            time.after(18, () -> fx.near(true));
        }
    }

    private void ready() {
        if (state != State.OPEN) {
            return;
        }
        state = State.CHOOSE;
        game.revealed();
        if (coin != null && coinText != null) {
            PowerStageTween.to(coin, COIN, new Quaternionf(), new Vector3f(COIN_SIZE), 4);
            PowerStageTween.scale(coinText, COIN_TEXT, 4);
        }
        player.sendActionBar(PowerStageCard.text("마음에 드는 파워업을 바라보고 우클릭", 0xFFFFFF));
    }

    /** Breaks every seal that is still whole at once. */
    private void skip() {
        time.clear();
        fx.restoreLights();
        removeBeam();
        for (PowerStageRig rig : rigs) {
            PowerStageSeal seal = rig.seal;
            if (seal == null) {
                continue;
            }
            if (rig.open) {
                seal.remove();
            } else {
                seal.pose(rig.rest, 1.1f, 0, 0, 1, 0);
                shatter(rig);
            }
        }
        time.after(8, this::ready);
    }

    // ---- every tick ---------------------------------------------------------------------

    private void tick() {
        if (state == State.CLOSED) {
            return;
        }
        if (!player.isOnline() || player.isDead() || !player.getWorld().equals(frame.origin().getWorld())
                || player.getLocation().distanceSquared(frame.origin()) > MAX_DISTANCE * MAX_DISTANCE) {
            close();
            return;
        }
        time.tick();
        if (state != State.OPEN && state != State.CHOOSE) {
            return;
        }
        Location eye = player.getEyeLocation();
        if (state == State.CHOOSE) {
            if (time.now() % 2 == 0) {
                updateGaze(eye);
            }
            if (time.now() % 4 == 0 && gaze >= 0) {
                fx.orbit(rigs.get(gaze), time.now());
            }
        }
        Vector3f localEye = frame.local(eye);
        for (PowerStageRig rig : rigs) {
            rig.hover(time.now(), localEye);
        }
    }

    /** Finds what the player looks at: the nearest candidate inside the angle, or the reroll if that is nearer still. */
    private void updateGaze(Location eye) {
        Vector3f dir = eye.getDirection().toVector3f();
        int best = NONE;
        float bestAngle = CANDIDATE_ANGLE;
        for (int i = 0; i < rigs.size(); i++) {
            float angle = angle(eye, dir, rigs.get(i).rest) - (i == gaze ? KEEP_ANGLE : 0);
            if (angle < bestAngle) {
                bestAngle = angle;
                best = i;
            }
        }
        if (coin != null) {
            float angle = angle(eye, dir, COIN);
            if (angle < REROLL_ANGLE && angle < bestAngle) {
                best = REROLL;
            }
        }
        if (best == gaze) {
            return;
        }
        gaze = best;
        gazeSince = time.now();
        for (int i = 0; i < rigs.size(); i++) {
            rigs.get(i).look(i == gaze ? PowerStageRig.Look.FOCUS
                    : gaze >= 0 ? PowerStageRig.Look.DIM : PowerStageRig.Look.NORMAL, time.now());
        }
        if (coin != null) {
            PowerStageTween.to(coin, COIN, new Quaternionf(),
                    new Vector3f(gaze == REROLL ? COIN_SIZE_FOCUS : COIN_SIZE), 3);
        }
        if (gaze != NONE) {
            fx.sound(Sound.UI_BUTTON_CLICK, gaze == REROLL ? 0.8f : 1 + gaze * 0.12f);
        }
    }

    private float angle(Location eye, Vector3f dir, Vector3f target) {
        return frame.world(target).subtract(eye).toVector().toVector3f().angle(dir);
    }

    // ---- input --------------------------------------------------------------------------

    /** A right click of the player, on anything. What it means is decided by where they look, not by what was hit. */
    void click() {
        int now = time.now();
        if (now - lastClick < CLICK_GAP) {
            return;
        }
        lastClick = now;
        if (state == State.OPEN) {
            if (now - openedAt > SKIP_FROM && !offer.revealed()) {
                skip();
            }
        } else if (state == State.CHOOSE && gaze != NONE && now - gazeSince >= GAZE_TICKS) {
            if (gaze == REROLL) {
                reroll();
            } else {
                take(rigs.get(gaze));
            }
        }
    }

    private void reroll() {
        PowerStageOffer next = game.reroll(player);
        if (next == null) {
            fx.sound(Sound.UI_BUTTON_CLICK, 0.5f);
            return;
        }
        state = State.REROLL;
        offer = next;
        time.clear();
        fx.restoreLights();
        fx.sound(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f);
        for (PowerStageRig rig : rigs) {
            rig.foldText();
            rig.item.setGlowing(false);
            rig.move(INTO_ALTAR, 143, 0.05f, 7);
        }
        hideCoin(INTO_ALTAR);
        time.after(9, () -> {
            despawn();
            if (offer.candidates().isEmpty()) {
                close();
            } else {
                begin();
            }
        });
    }

    private void take(PowerStageRig rig) {
        // Giving and remembering come first: whatever interrupts the show, the pick is made exactly once.
        PowerStageOffer.PickResult result = game.pick(player, rig.data);
        if (result == null) {
            fx.sound(Sound.UI_BUTTON_CLICK, 0.5f);
            return;
        }
        state = State.TAKE;
        took = true;
        hotbarPending = true;
        time.clear();
        fx.restoreLights();
        removeBeam();
        PowerStageLook look = rig.data.look();
        fx.sound(Sound.BLOCK_STONE_PLACE, 0.9f);
        for (PowerStageRig each : rigs) {
            each.foldText();
            each.removeSeal();
        }
        hideCoin(COIN);

        time.after(1, () -> {
            for (PowerStageRig other : rigs) {
                if (other != rig) {
                    other.move(new Vector3f(other.rest).add(0, -0.2f, 0), 0, 0.02f, 3);
                    fx.crumble(other);
                }
            }
            if (rigs.size() > 1) {
                fx.sound(Sound.BLOCK_DECORATED_POT_SHATTER, 1);
            }
        });

        rig.item.setGlowing(true);
        rig.move(SHOWCASE, 162, 1.1f, 5);
        time.after(5, () -> rig.move(SHOWCASE, 324, 1.25f, 5));
        time.after(6, () -> {
            if (look == PowerStageLook.MYSTIC) {
                fx.totem(SHOWCASE);
            } else {
                fx.dustOut(SHOWCASE, look.color(), look == PowerStageLook.COMMON ? 16 : 30, 1);
            }
        });
        time.after(10, () -> rig.move(SHOWCASE, 360, 1.1f, 2));
        time.after(13, () -> {
            // The player may have walked since the click: the landing spot is worked out now.
            rig.item.setGlowing(false);
            fx.sound(Sound.ENTITY_ENDER_DRAGON_FLAP, 1.3f);
            Location to = belowEye();
            rig.move(frame.local(to), 468, 0.12f, 7);
            for (int i = 0; i < 22; i++) {
                fx.trail(frame.world(SHOWCASE), to, look.color(), 6 + i % 10);
            }
        });
        time.after(20, () -> {
            rig.item.remove();
            finishHotbar();
            fx.sound(look.takeSound, look.takePitch);
            player.sendActionBar(result.actionBar());
            if (look == PowerStageLook.MYSTIC) {
                title(rig.data.name(), "신비 파워업", look.rgb);
            }
            if (look == PowerStageLook.MYSTIC || look == PowerStageLook.TRADE) {
                game.announce(player, rig.data);
            }
        });

        PowerStageOffer.Combo combo = result.combo();
        if (combo == null) {
            time.after(24, this::finish);
            return;
        }
        float[] chime = {1, 1.26f, 1.5f};
        for (int k = 0; k < chime.length; k++) {
            float pitch = chime[k];
            time.after(36 + k * 3, () -> fx.sound(Sound.BLOCK_AMETHYST_BLOCK_CHIME, pitch));
        }
        time.after(36, () -> {
            fx.comboRing();
            title(combo.name(), "조합 완성", 0xE0B3FF);
            player.sendActionBar(PowerStageCard.text("조합 완성: " + combo.name(), 0xE0B3FF)
                    .append(PowerStageCard.text(" · " + combo.effect(), 0xFFFFFF)));
        });
        time.after(58, this::finish);
    }

    private void finish() {
        finished = took;
        close();
    }

    /** A point a little below and in front of the player's eyes, towards hotbar slot 7. */
    private Location belowEye() {
        Location eye = player.getEyeLocation();
        double yaw = Math.toRadians(eye.getYaw());
        Vector ahead = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector right = new Vector(-ahead.getZ(), 0, ahead.getX());
        return eye.add(ahead.multiply(0.75)).add(right.multiply(0.18)).subtract(0, 0.62, 0);
    }

    private void title(String main, String sub, int rgb) {
        player.showTitle(Title.title(PowerStageCard.text(main, rgb), PowerStageCard.text(sub, 0xFFFFFF),
                Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(900), Duration.ofMillis(250))));
    }

    private void hideCoin(Vector3f to) {
        if (coin == null || coinText == null) {
            return;
        }
        PowerStageTween.scale(coinText, PowerStageTween.HIDDEN, 2);
        PowerStageTween.to(coin, to, new Quaternionf(), new Vector3f(PowerStageTween.HIDDEN), 6);
    }

    private void finishHotbar() {
        if (hotbarPending) {
            hotbarPending = false;
            game.refreshHotbar(player);
        }
    }

    // ---- entities -----------------------------------------------------------------------

    private <T extends Entity> T spawn(Location at, Class<T> type, Consumer<T> setup) {
        T entity = at.getWorld().spawn(at, type, made -> {
            made.setVisibleByDefault(false);
            made.setPersistent(false);
            setup.accept(made);
        });
        player.showEntity(plugin, entity);
        spawned.add(entity);
        return entity;
    }

    /** A block display at the stage position, made too small to see: the first move lets it grow. */
    BlockDisplay block(Material material, Vector3f at) {
        return spawn(frame.origin(), BlockDisplay.class, display -> {
            display.setBlock(material.createBlockData());
            display.setBrightness(new Display.Brightness(15, 15));
            display.setTransformation(PowerStageTween.pose(at, new Quaternionf(), new Vector3f(PowerStageTween.HIDDEN)));
        });
    }

    ItemDisplay item(ItemStack icon, Vector3f at, Color glow) {
        return spawn(frame.origin(), ItemDisplay.class, display -> {
            display.setItemStack(icon);
            display.setBrightness(new Display.Brightness(15, 15));
            display.setGlowColorOverride(glow);
            display.setTransformation(PowerStageTween.pose(at, new Quaternionf(), new Vector3f(PowerStageTween.HIDDEN)));
        });
    }

    /**
     * A text that always faces the player. A billboard turns its translation along with it, so unlike the
     * other displays a text stands at its real position and only its size is changed.
     */
    TextDisplay text(Component text, Vector3f at, boolean card) {
        return spawn(frame.world(at), TextDisplay.class, display -> {
            display.text(text);
            display.setBillboard(Display.Billboard.CENTER);
            display.setShadowed(true);
            display.setLineWidth(220);
            display.setBrightness(new Display.Brightness(15, 15));
            if (card) {
                display.setBackgroundColor(Color.fromARGB(204, 12, 14, 18));
            }
            display.setTransformation(PowerStageTween.pose(new Vector3f(), new Quaternionf(),
                    new Vector3f(PowerStageTween.HIDDEN)));
        });
    }

    /** A click box centred on the stage position. */
    void hitbox(Vector3f center, float width, float height) {
        spawn(frame.world(new Vector3f(center).sub(0, height / 2, 0)), Interaction.class, box -> {
            box.setInteractionWidth(width);
            box.setInteractionHeight(height);
            box.setResponsive(true);
        });
    }

    /** Hides the room's own floating items and texts around the altar from the player until the stage closes. */
    private void cover() {
        Location middle = frame.world(new Vector3f(0, 1.8f, 0.3f));
        for (Entity entity : middle.getWorld().getNearbyEntities(middle, 3.2, 2.2, 3.2)) {
            if ((entity instanceof TextDisplay || entity instanceof ItemDisplay) && player.canSee(entity)) {
                player.hideEntity(plugin, entity);
                covered.add(entity);
            }
        }
    }

    private void removeBeam() {
        if (beam != null) {
            beam.remove();
            beam = null;
        }
    }

    private void despawn() {
        spawned.forEach(Entity::remove);
        spawned.clear();
        rigs.clear();
        coin = null;
        coinText = null;
        beam = null;
    }

    private void extendReach(boolean on) {
        AttributeInstance reach = player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        if (reach == null) {
            return;
        }
        reach.removeModifier(reachKey);
        if (on) {
            // Transient: never written to the player's file, so a crash can't leave it behind.
            reach.addTransientModifier(new AttributeModifier(reachKey, EXTRA_REACH, AttributeModifier.Operation.ADD_NUMBER));
        }
    }

    /** Ends the stage, whatever it was doing. Safe to call more than once. */
    void close() {
        if (state == State.CLOSED) {
            return;
        }
        state = State.CLOSED;
        task.cancel();
        time.clear();
        despawn();
        extendReach(false);
        if (player.isOnline()) {
            fx.restoreLights();
            for (Entity entity : covered) {
                if (entity.isValid()) {
                    player.showEntity(plugin, entity);
                }
            }
            finishHotbar();
        }
        covered.clear();
        onClose.accept(this);
    }
}
