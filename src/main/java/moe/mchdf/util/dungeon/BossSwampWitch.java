package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.SplashPotion;
import org.bukkit.entity.Witch;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * 늪지 마녀 (middle zone): a witch that shows the three potions she is about to throw above her head
 * (green leaves a poison pool, grey slows, red hurts at once) and boils a purple cauldron circle under the
 * players. From 66% she teleports away from whoever comes close and two decoys stand in the room: one hit
 * removes a decoy, and each throws a potion of its own when she does. From 33% she starts a healing ritual:
 * three seconds of drinking, broken by dealing 5% of her max health (she is then stunned for two seconds),
 * otherwise she heals 10%. Awakened: three decoys, and they act out the ritual too.
 */
final class BossSwampWitch extends BossFight {

    private static final int GREEN = 0;
    private static final int GREY = 1;
    private static final int RED = 2;
    private static final Color[] POTION_COLORS = {Color.fromRGB(0x4E, 0x93, 0x31), Color.fromRGB(0x8B, 0x8B, 0x8B),
            Color.fromRGB(0xC8, 0x20, 0x20)};
    private static final int THROW_GAP = 8;
    private static final int POTION_FLIGHT = 18;
    private static final double POOL_RADIUS = 2.5;
    private static final int POOL_TICKS = 60;
    private static final double POOL_DAMAGE = 0.5;
    private static final double SPLASH_RADIUS = 3;
    private static final double SLOW_DAMAGE = 0.5;
    private static final double HARM_DAMAGE = 1.0;
    private static final double CAULDRON_RADIUS = 3;
    private static final double CAULDRON_DAMAGE = 1.2;
    private static final double BLINK_TRIGGER = 4;
    private static final int RITUAL_TICKS = 60;
    private static final double RITUAL_BREAK = 0.05;
    private static final double RITUAL_HEAL = 0.1;
    private static final int RITUAL_STUN = 40;

    private final List<ItemDisplay> shown = new ArrayList<>();
    private final List<Integer> queued = new ArrayList<>();
    private final List<Witch> decoys = new ArrayList<>();
    private boolean ritual;
    private double ritualDamage;

    BossSwampWitch(Spec spec) {
        super(spec);
        debris = Material.MUD;
    }

    @Override
    Mob spawnBody(Location at) {
        return spawn(Witch.class, at, witch -> {
            witch.setCanJoinRaid(false);
            // She throws only what her patterns show first.
            stripGoals(witch);
        });
    }

    @Override
    void patterns() {
        pattern("potions", "물약 3연투").weight(4).cooldown(80).glow(BossPattern.RANGED)
                .sound(Sound.BLOCK_BREWING_STAND_BREW, 1.2f)
                .active(THROW_GAP * 2 + STEP)
                .onStart(this::showPotions)
                .onTelegraph(elapsed -> floatPotions())
                .onFire(this::decoysThrow)
                .onActive(elapsed -> {
                    floatPotions();
                    if (elapsed % THROW_GAP == 0) {
                        throwNext();
                    }
                    return true;
                })
                .onEnd(this::clearPotions)
                .onCancel(this::clearPotions);
        pattern("cauldron", "가마솥 장판").weight(3).cooldown(100).glow(BossPattern.RANGED)
                .sound(Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, 0.7f)
                .onStart(this::cauldron);
        pattern("blink", "순간이동").fromPhase(2).urgent().cooldown(120).telegraph(6).recover(10)
                .when(() -> near(BLINK_TRIGGER))
                .onFire(() -> blink(spotAwayFromPlayers(7, 2)));
        pattern("ritual", "치유 의식").fromPhase(3).weight(3).cooldown(360).telegraph(10).big()
                .glow(BossPattern.RANGED).sound(Sound.ENTITY_WITCH_DRINK, 0.6f)
                .active(RITUAL_TICKS)
                .when(() -> health < maxHealth * 0.95)
                .onFire(this::beginRitual)
                .onActive(elapsed -> {
                    if (elapsed % 10 == 0) {
                        world.spawnParticle(Particle.WITCH, body.getLocation().add(0, 1.2, 0), 12, 0.4, 0.6, 0.4, 0.02);
                        sound(Sound.ENTITY_WITCH_DRINK, 1f);
                    }
                    return ritual;
                })
                .onEnd(this::finishRitual)
                .onCancel(this::stopRitual);
    }

    @Override
    void onPhase(int phase) {
        if (phase >= 2) {
            callDecoys();
        }
    }

    @Override
    void onIdle() {
        if (age % 10 == 0) {
            Player target = nearest();
            if (target != null) {
                keepRange(target, 5, 10);
            }
        }
    }

    // ---- 물약 3연투 -----------------------------------------------------------------------

    private static ItemStack potion(int kind) {
        ItemStack item = new ItemStack(Material.SPLASH_POTION);
        item.editMeta(PotionMeta.class, meta -> meta.setColor(POTION_COLORS[kind]));
        return item;
    }

    private void showPotions() {
        clearPotions();
        for (int i = 0; i < 3; i++) {
            int kind = random.nextInt(3);
            queued.add(kind);
            shown.add(prop(world.spawn(body.getLocation(), ItemDisplay.class, display -> {
                display.setItemStack(potion(kind));
                display.setBillboard(Display.Billboard.CENTER);
                display.setTeleportDuration(STEP);
                display.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.6f, 0.6f, 0.6f),
                        new Quaternionf()));
            })));
        }
        floatPotions();
    }

    /** Keeps the shown potions in a row above her head; the next one to be thrown is the first. */
    private void floatPotions() {
        Location head = body.getLocation().add(0, body.getHeight() + 0.7, 0);
        Vector side = rotate(facing(), Math.PI / 2);
        for (int i = 0; i < shown.size(); i++) {
            ItemDisplay display = shown.get(i);
            if (display.isValid()) {
                Location at = head.clone().add(side.clone().multiply((i - (shown.size() - 1) / 2.0) * 0.6));
                at.setYaw(0);
                at.setPitch(0);
                display.teleport(at);
            }
        }
    }

    private void throwNext() {
        if (queued.isEmpty()) {
            return;
        }
        int kind = queued.removeFirst();
        discard(shown.removeFirst());
        Player target = valid(focus) ? focus : nearest();
        if (target != null) {
            lob(body, target.getLocation(), kind);
        }
    }

    private void decoysThrow() {
        decoys.removeIf(decoy -> !decoy.isValid());
        for (Witch decoy : decoys) {
            Player target = randomTarget();
            if (target != null) {
                lob(decoy, target.getLocation(), random.nextInt(3));
            }
        }
    }

    /** Throws a potion in an arc that comes down on the spot. */
    private void lob(LivingEntity thrower, Location to, int kind) {
        Location from = thrower.getEyeLocation();
        double distance = Math.min(16, flatDistance(from, to));
        Vector velocity = flatDirection(from, to).multiply(distance / POTION_FLIGHT * 1.08);
        // Thrown potions fall 0.05 a tick: this rise brings it back to the floor after the flight time.
        velocity.setY((floorY() - from.getY() + 0.025 * POTION_FLIGHT * POTION_FLIGHT) / POTION_FLIGHT);
        shoot(thrower, SplashPotion.class, velocity, "potion:" + kind, 0, thrown -> thrown.setItem(potion(kind)));
        world.playSound(from, Sound.ENTITY_WITCH_THROW, 1f, 1f);
    }

    private void clearPotions() {
        shown.forEach(this::discard);
        shown.clear();
        queued.clear();
    }

    @Override
    void onProjectileHit(Projectile projectile, String kind, ProjectileHitEvent event) {
        if (!kind.startsWith("potion:")) {
            return;
        }
        Location at = onFloor(projectile.getLocation());
        switch (kind.charAt(kind.length() - 1) - '0') {
            case GREEN -> {
                puddle(at, POOL_RADIUS, POOL_TICKS, Material.SLIME_BLOCK);
                hazard(at, POOL_RADIUS, POOL_TICKS, 20, player -> {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 40, 0));
                    hurt(player, POOL_DAMAGE);
                }, spot -> BossFx.dust(spot.clone().add(0, 0.2, 0), BossFx.GREEN, 10, POOL_RADIUS * 0.5));
            }
            case GREY -> {
                BossFx.dust(at.clone().add(0, 0.5, 0), Color.GRAY, 30, SPLASH_RADIUS * 0.5);
                DisplayFx.shockwave(at, SPLASH_RADIUS, Material.LIGHT_GRAY_STAINED_GLASS, Color.GRAY);
                blast(at, SPLASH_RADIUS, SLOW_DAMAGE, player ->
                        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 1)));
            }
            default -> {
                BossFx.dust(at.clone().add(0, 0.5, 0), BossFx.RED, 30, SPLASH_RADIUS * 0.5);
                DisplayFx.shockwave(at, SPLASH_RADIUS, Material.RED_STAINED_GLASS, BossFx.RED);
                blast(at, SPLASH_RADIUS, HARM_DAMAGE, null);
            }
        }
    }

    // ---- 가마솥 장판 ----------------------------------------------------------------------

    private void cauldron() {
        List<Player> targets = targets();
        for (int i = 0; i < Math.min(2, targets.size()); i++) {
            Location at = onFloor(targets.get(i).getLocation());
            strike(at, CAULDRON_RADIUS, telegraphLength(), CAULDRON_DAMAGE, Material.PURPLE_STAINED_GLASS, BossFx.PURPLE, null, () -> {
                world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.5f);
                world.spawnParticle(Particle.WITCH, at.clone().add(0, 0.5, 0), 60, CAULDRON_RADIUS * 0.5, 0.5, CAULDRON_RADIUS * 0.5, 0.05);
                DisplayFx.burst(at.clone().add(0, 0.5, 0), Material.FERMENTED_SPIDER_EYE, 8, CAULDRON_RADIUS, 0.8f);
            });
        }
    }

    // ---- 순간이동과 분신 -------------------------------------------------------------------

    private void blink(Location to) {
        world.spawnParticle(Particle.PORTAL, body.getLocation().add(0, 1, 0), 40, 0.3, 0.8, 0.3, 0.3);
        teleportBody(to);
        world.spawnParticle(Particle.PORTAL, body.getLocation().add(0, 1, 0), 40, 0.3, 0.8, 0.3, 0.3);
        world.playSound(body.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
    }

    /** Fills the room up to two decoys (three when awakened) and moves her so nobody knows which is real. */
    private void callDecoys() {
        decoys.removeIf(decoy -> !decoy.isValid());
        int wanted = awakened ? 3 : 2;
        while (decoys.size() < wanted) {
            Witch decoy = summon(Witch.class, spotAwayFromPlayers(5, 2), type.name, 1, 0, witch -> {
                witch.setCanJoinRaid(false);
                stripGoals(witch);
                witch.setAware(false);
            });
            if (decoy == null) {
                break;
            }
            decoys.add(decoy);
            world.spawnParticle(Particle.PORTAL, decoy.getLocation().add(0, 1, 0), 30, 0.3, 0.8, 0.3, 0.3);
        }
        blink(spotAwayFromPlayers(6, 2));
    }

    @Override
    void onSummonDamaged(LivingEntity summon, @Nullable Player attacker, EntityDamageEvent event) {
        if (!decoys.contains(summon)) {
            return;
        }
        // A decoy takes no real damage: any hit by a player simply pops it.
        event.setCancelled(true);
        if (attacker != null) {
            decoys.remove(summon);
            later(STEP, () -> dismiss(summon));
        }
    }

    // ---- 치유 의식 ------------------------------------------------------------------------

    private void beginRitual() {
        ritual = true;
        ritualDamage = 0;
        drink(body, true);
        if (awakened) {
            decoys.removeIf(decoy -> !decoy.isValid());
            List<Player> watchers = api.players(run);
            for (Witch decoy : decoys) {
                drink(decoy, true);
                BossFx.glow(watchers, decoy, BossPattern.RANGED);
            }
        }
    }

    private void drink(Mob witch, boolean drinking) {
        if (!(witch instanceof Witch real) || !real.isValid()) {
            return;
        }
        if (drinking) {
            // A witch can only drink a plain potion, not a splash one. It has a colour and no effect.
            ItemStack bottle = new ItemStack(Material.POTION);
            bottle.editMeta(PotionMeta.class, meta -> meta.setColor(BossFx.PURPLE));
            real.setDrinkingPotion(bottle);
            real.setPotionUseTimeLeft(RITUAL_TICKS + 20);
        } else if (real.isDrinkingPotion()) {
            // Vanilla puts the bottle away on its next tick.
            real.setPotionUseTimeLeft(0);
        }
    }

    @Override
    void onDamaged(Player attacker, double amount) {
        if (!ritual) {
            return;
        }
        ritualDamage += amount;
        if (ritualDamage >= maxHealth * RITUAL_BREAK) {
            world.playSound(body.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.5f, 0.8f);
            actionBar("치유 의식을 끊었어요!", NamedTextColor.GREEN);
            stun(RITUAL_STUN, 1);
        }
    }

    private void finishRitual() {
        if (ritual) {
            heal(maxHealth * RITUAL_HEAL);
            world.spawnParticle(Particle.HEART, body.getLocation().add(0, 2, 0), 8, 0.4, 0.3, 0.4, 0);
        }
        stopRitual();
    }

    private void stopRitual() {
        ritual = false;
        drink(body, false);
        List<Player> watchers = api.players(run);
        for (Witch decoy : decoys) {
            if (decoy.isValid()) {
                drink(decoy, false);
                BossFx.glow(watchers, decoy, null);
            }
        }
    }
}
