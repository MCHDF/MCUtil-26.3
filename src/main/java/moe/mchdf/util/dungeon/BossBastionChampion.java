package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Hoglin;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PiglinBrute;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zoglin;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 성채 투사 (deep zone): a piglin brute with a golden axe that runs up and hits as brutes do. It swings
 * three times at the fan in front of it, pausing half a second before the last swing, and raises a golden
 * shield: while the shield is up, hits from the front do 70% less, the brute turns only slowly, and the
 * stance ends in a short shield bash along a floor line. From 66% two hoglins join and the shield stays up
 * longer. From 33% it throws the shield away for good, runs faster and leaps onto a marked circle.
 * Awakened: zoglins instead of hoglins, and four swings.
 */
final class BossBastionChampion extends BossFight {

    private static final double SCALE = 1.3;
    private static final double MELEE_DAMAGE = 1.0;
    private static final int COMBO_GAP = 12;
    /** The wait before the last swing: half a second. */
    private static final int COMBO_PAUSE = 10;
    private static final double COMBO_RADIUS = 4;
    private static final double COMBO_HALF_ANGLE = Math.toRadians(50);
    private static final double COMBO_DAMAGE = 0.9;
    private static final double COMBO_LUNGE = 0.45;
    private static final int GUARD_RAISE = 10;
    private static final int GUARD_TICKS = 100;
    private static final int GUARD_TICKS_LATE = 160;
    /** Degrees the brute turns in one step while it holds the shield: 45 a second. */
    private static final float GUARD_TURN = 4.5f;
    private static final double SHIELD_TAKEN = 0.3;
    /** Hits from within 70 degrees of where it faces meet the shield. */
    private static final double SHIELD_FRONT_COS = Math.cos(Math.toRadians(70));
    private static final double BASH_RANGE = 7;
    private static final double BASH_WIDTH = 2;
    private static final double BASH_SPEED = 0.9;
    private static final int BASH_TICKS = 10;
    private static final double BASH_DAMAGE = 1.0;
    private static final double BERSERK_SPEED = 0.1;
    private static final double LEAP_RADIUS = 3.5;
    private static final double LEAP_DAMAGE = 1.4;
    private static final int LEAP_TICKS = 14;
    private static final double HELPER_SCALE = 0.8;
    private static final double HELPER_DAMAGE = 0.6;
    private static final NamespacedKey BERSERK_KEY = new NamespacedKey("mcutil", "boss_champion_berserk");

    private BlockDisplay shield;
    private boolean shielding;
    private boolean bashed;
    private Line bashLine;
    private int blockSoundAt;
    private Location landing;

    BossBastionChampion(Spec spec) {
        super(spec);
        debris = Material.GILDED_BLACKSTONE;
        blade = Material.ORANGE_STAINED_GLASS;
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(PiglinBrute.class, at, brute -> {
            brute.setImmuneToZombification(true);
            brute.getEquipment().setItemInMainHand(new ItemStack(Material.GOLDEN_AXE));
            base(brute, Attribute.SCALE, SCALE);
            vanillaDamage(brute, MELEE_DAMAGE);
        });
    }

    @Override
    void patterns() {
        int swings = awakened ? 4 : 3;
        pattern("combo", swings + "연타").weight(4).cooldown(90).glow(BossPattern.MELEE)
                .sound(Sound.ENTITY_PIGLIN_BRUTE_ANGRY, 0.7f)
                .when(() -> near(COMBO_RADIUS + 1.5))
                .active(comboTicks(swings, COMBO_GAP, COMBO_PAUSE) + STEP)
                .onStart(() -> combo(swings, telegraphLength(), COMBO_GAP, COMBO_PAUSE, COMBO_RADIUS, COMBO_HALF_ANGLE,
                        COMBO_DAMAGE, COMBO_LUNGE, null,
                        () -> world.playSound(body.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.4f, 0.6f)));
        pattern("guard", "금 방패").phases(1, 2).weight(3).cooldown(200).telegraph(GUARD_RAISE).glow(BossPattern.MELEE)
                .sound(Sound.ITEM_SHIELD_BLOCK, 0.6f)
                .active(GUARD_TICKS_LATE + BASH_TICKS + 8).recover(16)
                .onStart(this::raiseShield)
                .onTelegraph(elapsed -> holdShield())
                .onActive(this::guard)
                .onEnd(this::dropShield)
                .onCancel(this::dropShield);
        pattern("leap", "도약 내려찍기").fromPhase(3).weight(4).cooldown(100).big().glow(BossPattern.BIG)
                .sound(Sound.ENTITY_PIGLIN_BRUTE_ANGRY, 0.5f)
                .onStart(this::markLanding)
                .onTelegraph(elapsed -> {
                    if (elapsed == Math.max(STEP, telegraphLength() - LEAP_TICKS)) {
                        leap(landing, Math.min(LEAP_TICKS, telegraphLength() - STEP), null);
                    }
                });
    }

    @Override
    void onPhase(int phase) {
        if (phase == 2) {
            for (int i = 0; i < 2; i++) {
                Location at = spotAwayFromPlayers(4, 2);
                if (awakened) {
                    summon(Zoglin.class, at, "조글린", 1, HELPER_DAMAGE, zoglin -> {
                        zoglin.setAdult();
                        base(zoglin, Attribute.SCALE, HELPER_SCALE);
                    });
                } else {
                    summon(Hoglin.class, at, "호글린", 1, HELPER_DAMAGE, hoglin -> {
                        hoglin.setAdult();
                        hoglin.setImmuneToZombification(true);
                        hoglin.setIsAbleToBeHunted(false);
                        base(hoglin, Attribute.SCALE, HELPER_SCALE);
                    });
                }
            }
        } else if (phase == 3) {
            // The shield is gone for the rest of the fight.
            dropShield();
            modify(body, Attribute.MOVEMENT_SPEED, BERSERK_KEY, BERSERK_SPEED);
            Location at = body.getLocation();
            world.playSound(at, Sound.ITEM_SHIELD_BREAK, 1.5f, 0.7f);
            DisplayFx.debris(at, 2.5, Material.GOLD_BLOCK, 12);
            DisplayFx.burst(at.clone().add(0, 1.2, 0), Material.SHIELD, 1, 1.5, 1.6f);
            actionBar("투사가 방패를 버리고 광폭해졌어요!", NamedTextColor.RED);
        }
    }

    @Override
    double takenFactor(Player attacker, LivingEntity hit) {
        if (!shielding) {
            return 1;
        }
        Vector toAttacker = flatDirection(body.getLocation(), attacker.getLocation());
        if (toAttacker.dot(facing()) < SHIELD_FRONT_COS) {
            return 1;
        }
        if (age >= blockSoundAt) {
            blockSoundAt = age + 6;
            world.playSound(body.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
        }
        return SHIELD_TAKEN;
    }

    // ---- 금 방패와 방패 밀치기 --------------------------------------------------------------

    private void raiseShield() {
        dropShield();
        shielding = true;
        bashed = false;
        Location at = body.getLocation();
        at.setPitch(0);
        // An upright plate in front of the brute; the display's own yaw keeps it there as the brute turns.
        shield = prop(BossFx.plate(at, Material.GOLD_BLOCK, new Transformation(new Vector3f(-0.9f, 0.2f, 0.9f), new Quaternionf(),
                new Vector3f(1.8f, 2.1f, 0.15f), new Quaternionf()), Color.YELLOW));
        shield.setRotation(at.getYaw(), 0);
        shield.setTeleportDuration(STEP);
    }

    private void holdShield() {
        if (shield != null && shield.isValid()) {
            Location at = body.getLocation();
            at.setPitch(0);
            shield.teleport(at);
        }
    }

    /** The stance: turn slowly after the nearest player, then show the line of the bash, then bash. */
    private boolean guard(int elapsed) {
        int hold = phase >= 2 ? GUARD_TICKS_LATE : GUARD_TICKS;
        if (elapsed < hold - telegraph) {
            Player target = nearest();
            if (target != null) {
                Location at = body.getLocation();
                float wanted = at.clone().setDirection(flatDirection(at, target.getLocation())).getYaw();
                float turn = Math.clamp(wrap(wanted - at.getYaw()), -GUARD_TURN, GUARD_TURN);
                body.setRotation(at.getYaw() + turn, 0);
            }
        } else if (elapsed < hold) {
            if (bashLine == null) {
                bashLine = new Line(body.getLocation(), BossFx.DANGER, BossFx.RED, BASH_WIDTH);
                bashLine.aim(body.getLocation(), facing(), BASH_RANGE);
                world.playSound(body.getLocation(), Sound.ENTITY_PIGLIN_BRUTE_ANGRY, 1.4f, 1.2f);
            }
            if (elapsed >= hold - AIM_LOCK) {
                bashLine.lock();
            }
        } else if (!bashed) {
            bashed = true;
            Vector direction = bashLine == null ? facing() : bashLine.direction.clone();
            clearBashLine();
            world.playSound(body.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1.4f, 0.7f);
            dash(direction, BASH_SPEED, BASH_TICKS, 0.8, BASH_DAMAGE, player -> knock(player, body.getLocation(), 1.3, 0.5), null, null);
        }
        holdShield();
        return elapsed < hold || moving();
    }

    private static float wrap(float degrees) {
        float wrapped = degrees % 360;
        if (wrapped > 180) {
            wrapped -= 360;
        } else if (wrapped < -180) {
            wrapped += 360;
        }
        return wrapped;
    }

    private void clearBashLine() {
        if (bashLine != null) {
            bashLine.remove();
            bashLine = null;
        }
    }

    private void dropShield() {
        shielding = false;
        clearBashLine();
        discard(shield);
        shield = null;
    }

    // ---- 도약 내려찍기 --------------------------------------------------------------------

    private void markLanding() {
        landing = clamp((valid(focus) ? focus : body).getLocation(), 1.5);
        Location at = landing;
        strike(at, LEAP_RADIUS, telegraphLength(), LEAP_DAMAGE, player -> knock(player, at, 0.9, 0.5), () -> {
            world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.9f, 0.7f);
            DisplayFx.spikes(at, LEAP_RADIUS, Material.GILDED_BLACKSTONE, 6, 1.4f, 0.5f, 6);
        });
    }
}
