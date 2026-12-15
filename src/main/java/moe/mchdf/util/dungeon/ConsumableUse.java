package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Wolf;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What the 14 consumables do. Damage is a multiple of the user's weapon power and goes through
 * {@link DungeonApi#damage}, so it only ever reaches dungeon mobs; nothing here breaks a block.
 */
final class ConsumableUse {

    /** On a thrown consumable's projectile: the consumable id, a string. */
    static final NamespacedKey THROWN = new NamespacedKey("mcutil", "dungeon_thrown");

    static final double HEAL_FRACTION = 0.3;
    static final double BIG_HEAL_FRACTION = 0.7;
    /** 재생 I for 5 seconds is one health every 2.5 seconds; given through the heal pipeline instead. */
    static final int BIG_HEAL_PULSES = 2;
    static final int BIG_HEAL_PULSE_TICKS = 50;
    static final int PURIFY_TICKS = 60;
    static final int GALE_TICKS = 200;
    static final int STONESKIN_TICKS = 160;
    static final double STONESKIN_TAKEN = 0.6;
    static final int BERSERK_TICKS = 160;
    static final double BERSERK_DAMAGE = 1.4;
    static final String STONESKIN_SOURCE = "treasure:stoneskin";
    static final String BERSERK_SOURCE = "treasure:berserk";

    static final int BOMB_FUSE_TICKS = 40;
    static final double BOMB_RADIUS = 3;
    static final double BOMB_POWER = 3;
    static final double BOMB_SPEED = 0.9;
    static final double THROW_SPEED = 1.3;
    static final double FIRE_RADIUS = 2.5;
    static final int FIRE_TICKS = 100;
    static final double FIRE_POWER = 0.5;
    static final double FROST_RADIUS = 4;
    static final int FROST_TICKS = 80;
    static final int FROST_BOSS_TICKS = 30;
    /** Slowness IV: 60% slower. */
    static final int FROST_AMPLIFIER = 3;
    static final double SMOKE_RADIUS = 6;
    static final int SMOKE_TICKS = 80;
    static final int THUNDER_TARGETS = 5;
    static final double THUNDER_RANGE = 12;
    static final double THUNDER_POWER = 2.5;
    static final int WOLVES = 2;
    static final int WOLF_TICKS = 400;
    /** A wolf's bite as a share of the summoner's weapon power, and the least it is. */
    static final double WOLF_POWER = 0.5;
    static final double WOLF_MIN_DAMAGE = 4;
    static final double WOLF_MIN_HEALTH = 20;
    static final double WOLF_SEEK_RANGE = 16;
    static final double REVIVE_FRACTION = 0.5;
    static final int REVIVE_INVULNERABLE_TICKS = 40;

    /** The wolves of one bone whistle. */
    private record Pack(UUID owner, DungeonRun run, Room room, List<Wolf> wolves, int until) {
    }

    /** A mob that has lost sight of one player until a tick. */
    private record Smoke(UUID player, int until) {
    }

    private final DungeonApi api;
    private final TreasureModule module;
    private final List<Pack> packs = new ArrayList<>();
    private final Map<UUID, Smoke> smoked = new HashMap<>();

    ConsumableUse(DungeonApi api, TreasureModule module) {
        this.api = api;
        this.module = module;
    }

    // ---- drinks -------------------------------------------------------------------------

    /** The effect of a finished drink. */
    void drink(Player player, PlayerState state, TreasurePlayer profile, ConsumableType type, int now) {
        double max = api.maxHealth(player);
        double potion = Math.max(0, state.stats.raw(Stats.Stat.POTION_HEAL));
        switch (type) {
            case HEAL -> {
                api.heal(player, max * HEAL_FRACTION * potion);
                hearts(player);
            }
            case BIG_HEAL -> {
                api.heal(player, max * BIG_HEAL_FRACTION * potion);
                profile.regenPulses = BIG_HEAL_PULSES;
                profile.nextRegen = now + BIG_HEAL_PULSE_TICKS;
                hearts(player);
            }
            case MILK -> {
                for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
                    if (effect.getType().getEffectCategory() == PotionEffectType.Category.HARMFUL) {
                        player.removePotionEffect(effect.getType());
                    }
                }
                player.setFireTicks(0);
                player.setFreezeTicks(0);
                profile.purifyUntil = now + PURIFY_TICKS;
                player.playSound(player.getLocation(), Sound.ENTITY_WANDERING_TRADER_DRINK_MILK, 1f, 1f);
            }
            case GALE -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, GALE_TICKS, 1));
                player.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, GALE_TICKS, 0));
            }
            case STONESKIN -> {
                state.stats.set(STONESKIN_SOURCE, Stats.Stat.TAKEN_MULT, STONESKIN_TAKEN);
                profile.stoneskinUntil = now + STONESKIN_TICKS;
                player.sendActionBar(Component.text("8초 동안 받는 피해가 줄어요.", NamedTextColor.GRAY));
            }
            case BERSERK -> {
                state.stats.set(BERSERK_SOURCE, Stats.Stat.DAMAGE_MULT, BERSERK_DAMAGE);
                profile.berserkUntil = now + BERSERK_TICKS;
                player.sendActionBar(Component.text("8초 동안 주는 피해가 늘어요.", NamedTextColor.GOLD));
            }
            default -> {
            }
        }
    }

    private void hearts(Player player) {
        player.getWorld().spawnParticle(Particle.HEART, player.getLocation().add(0, 1.2, 0), 6, 0.4, 0.4, 0.4, 0);
    }

    // ---- right-click items --------------------------------------------------------------

    /** Uses a thrown or instant consumable. Returns whether one is spent. */
    boolean use(Player player, DungeonRun run, ConsumableType type, int now) {
        switch (type) {
            case BOMB -> {
                Snowball ball = launch(player, type, BOMB_SPEED);
                Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
                    // Still in the air when the fuse runs out.
                    if (ball.isValid()) {
                        Location at = ball.getLocation();
                        ball.remove();
                        explode(player, at);
                    }
                }, BOMB_FUSE_TICKS);
                player.getWorld().playSound(player.getLocation(), Sound.ENTITY_TNT_PRIMED, 0.8f, 1.2f);
                return true;
            }
            case FIRE_BOTTLE, FROST_ORB -> {
                launch(player, type, THROW_SPEED);
                player.getWorld().playSound(player.getLocation(), Sound.ENTITY_SNOWBALL_THROW, 0.8f, 0.8f);
                return true;
            }
            case SMOKE_ORB -> {
                smoke(player, run, now);
                return true;
            }
            case THUNDER_SCROLL -> {
                return thunder(player);
            }
            case WOLF_WHISTLE -> {
                return wolves(player, run, now);
            }
            case REVIVE_LANTERN -> {
                return reviveOther(player, run);
            }
            case RUSTY_KEY -> {
                api.info(player, "녹슨 열쇠는 열쇠 상자를 열 때 저절로 쓰여요.");
                return false;
            }
            case SECRET_BELL -> {
                return ringBell(player, run);
            }
            default -> {
                return false;
            }
        }
    }

    /** 탐지의 종: shows the floor's hidden secret rooms to the whole party. Kept when there are none. */
    private boolean ringBell(Player player, DungeonRun run) {
        int found = api.revealSecrets(run, player);
        if (found == 0) {
            api.info(player, "이 층에는 아직 숨은 비밀 방이 없어요. 종은 쓰지 않았어요.");
            player.playSound(player.getLocation(), Sound.BLOCK_BELL_USE, 0.6f, 0.6f);
            return false;
        }
        Location at = player.getLocation();
        at.getWorld().playSound(at, Sound.BLOCK_BELL_USE, 1.2f, 1.2f);
        at.getWorld().playSound(at, Sound.BLOCK_BELL_RESONATE, 1f, 1f);
        DisplayFx.pulse(at, 6, Material.AMETHYST_BLOCK, org.bukkit.Color.fromRGB(0xD67BFF));
        for (Player member : api.players(run)) {
            api.info(member, (member.equals(player) ? "" : player.getName() + "님이 ") + "탐지의 종을 울렸어요: 비밀 방 "
                    + found + "곳이 지도에 보라색으로 표시되고, 금 간 벽이 60초 동안 빛나요.");
        }
        return true;
    }

    private Snowball launch(Player player, ConsumableType type, double speed) {
        Vector velocity = player.getEyeLocation().getDirection().multiply(speed);
        return player.launchProjectile(Snowball.class, velocity, ball -> {
            ball.setItem(new ItemStack(type.material));
            ball.setPersistent(false);
            ball.getPersistentDataContainer().set(THROWN, PersistentDataType.STRING, type.id);
        });
    }

    /** A thrown consumable has hit something. Friends are flown through; anything else sets it off. */
    void hit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Snowball ball)) {
            return;
        }
        ConsumableType type = ConsumableType.byId(ball.getPersistentDataContainer().get(THROWN, PersistentDataType.STRING));
        if (type == null) {
            return;
        }
        // The plugin does the damage: the vanilla snowball hit never happens.
        event.setCancelled(true);
        Entity struck = event.getHitEntity();
        if (struck != null && !api.isDungeonMob(struck)) {
            return;
        }
        Location at = struck != null ? struck.getLocation() : ball.getLocation();
        int lived = ball.getTicksLived();
        ball.remove();
        if (!(ball.getShooter() instanceof Player player) || !player.isOnline() || api.run(player) == null) {
            return;
        }
        switch (type) {
            case BOMB -> rest(player, at, Math.max(1, BOMB_FUSE_TICKS - lived));
            case FIRE_BOTTLE -> fire(player, at);
            case FROST_ORB -> frost(at);
            default -> {
            }
        }
    }

    /** The bomb lies where it landed until its fuse runs out. */
    private void rest(Player player, Location at, int ticks) {
        ItemDisplay display = at.getWorld().spawn(at.clone().add(0, 0.3, 0), ItemDisplay.class, entity -> {
            entity.setPersistent(false);
            entity.setItemStack(new ItemStack(Material.TNT));
            entity.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.6f),
                    new AxisAngle4f()));
        });
        DungeonRun run = api.run(player);
        Room room = run == null ? null : run.roomAt(at);
        if (room != null) {
            api.track(room, display);
        }
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
            display.remove();
            explode(player, at);
        }, ticks);
    }

    private void explode(Player player, Location at) {
        if (!player.isOnline() || api.run(player) == null) {
            return;
        }
        World world = at.getWorld();
        world.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
        world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1f);
        double damage = api.weaponPower(player) * BOMB_POWER;
        for (LivingEntity mob : module.mobsNear(at, BOMB_RADIUS)) {
            api.damage(player, mob, damage);
        }
        api.crackWall(at, BOMB_RADIUS);
    }

    /** A fire zone without fire blocks: mobs inside look lit and are hurt once a second. */
    private void fire(Player player, Location at) {
        World world = at.getWorld();
        world.playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 0.8f);
        world.playSound(at, Sound.ENTITY_BLAZE_SHOOT, 0.7f, 1f);
        DungeonRun run = api.run(player);
        new BukkitRunnable() {
            private final Set<LivingEntity> lit = new HashSet<>();
            private int age;

            @Override
            public void run() {
                if (age >= FIRE_TICKS || !player.isOnline() || api.run(player) != run) {
                    for (LivingEntity mob : lit) {
                        if (mob.isValid()) {
                            mob.setVisualFire(TriState.NOT_SET);
                        }
                    }
                    cancel();
                    return;
                }
                for (int i = 0; i < 12; i++) {
                    double angle = Math.random() * Math.PI * 2;
                    double distance = Math.sqrt(Math.random()) * FIRE_RADIUS;
                    world.spawnParticle(Particle.FLAME, at.getX() + Math.cos(angle) * distance, at.getY() + 0.2,
                            at.getZ() + Math.sin(angle) * distance, 1, 0, 0.1, 0, 0.01);
                }
                if (age % 20 == 0) {
                    List<LivingEntity> inside = module.mobsNear(at, FIRE_RADIUS);
                    for (LivingEntity mob : new ArrayList<>(lit)) {
                        if (!inside.contains(mob)) {
                            lit.remove(mob);
                            if (mob.isValid()) {
                                mob.setVisualFire(TriState.NOT_SET);
                            }
                        }
                    }
                    double damage = api.weaponPower(player) * FIRE_POWER;
                    for (LivingEntity mob : inside) {
                        mob.setVisualFire(TriState.TRUE);
                        lit.add(mob);
                        api.damage(player, mob, damage);
                    }
                }
                age += 5;
            }
        }.runTaskTimer(api.plugin(), 0, 5);
    }

    private void frost(Location at) {
        World world = at.getWorld();
        world.spawnParticle(Particle.SNOWFLAKE, at.clone().add(0, 0.5, 0), 80, FROST_RADIUS / 2, 0.5, FROST_RADIUS / 2, 0.02);
        world.playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 1.6f);
        for (LivingEntity mob : module.mobsNear(at, FROST_RADIUS)) {
            int ticks = api.isBoss(mob) ? FROST_BOSS_TICKS : FROST_TICKS;
            mob.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, FROST_AMPLIFIER));
        }
    }

    private void smoke(Player player, DungeonRun run, int now) {
        Location at = player.getLocation();
        World world = at.getWorld();
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, at.clone().add(0, 0.8, 0), 60, 1.5, 0.8, 1.5, 0.01);
        world.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 0.8, 0), 40, 1.2, 0.6, 1.2, 0.02);
        world.playSound(at, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 0.7f);
        List<Player> others = new ArrayList<>(api.alive(run));
        others.remove(player);
        for (LivingEntity entity : module.mobsNear(at, SMOKE_RADIUS)) {
            if (!(entity instanceof Mob mob)) {
                continue;
            }
            if (api.isBoss(mob)) {
                // A boss only turns to someone else, if there is anyone.
                if (player.equals(mob.getTarget()) && !others.isEmpty()) {
                    others.sort(Comparator.comparingDouble(other -> other.getLocation().distanceSquared(mob.getLocation())));
                    mob.setTarget(others.getFirst());
                }
                continue;
            }
            smoked.put(mob.getUniqueId(), new Smoke(player.getUniqueId(), now + SMOKE_TICKS));
            if (player.equals(mob.getTarget())) {
                mob.setTarget(null);
            }
        }
    }

    /** Whether the mob may not pick this target right now (it is in a player's smoke). */
    boolean blinded(Entity mob, Entity target, int now) {
        Smoke smoke = smoked.get(mob.getUniqueId());
        return smoke != null && now < smoke.until && smoke.player.equals(target.getUniqueId());
    }

    private boolean thunder(Player player) {
        Location at = player.getLocation();
        List<LivingEntity> mobs = module.mobsNear(at, THUNDER_RANGE);
        if (mobs.isEmpty()) {
            api.error(player, "가까이에 번개를 맞을 몹이 없어요.");
            return false;
        }
        mobs.sort(Comparator.comparingDouble(mob -> mob.getLocation().distanceSquared(at)));
        double damage = api.weaponPower(player) * THUNDER_POWER;
        for (LivingEntity mob : mobs.subList(0, Math.min(THUNDER_TARGETS, mobs.size()))) {
            mob.getWorld().strikeLightningEffect(mob.getLocation());
            api.damage(player, mob, damage);
        }
        return true;
    }

    private boolean wolves(Player player, DungeonRun run, int now) {
        Room room = api.room(player);
        if (room == null) {
            api.error(player, "방 안에서만 늑대를 부를 수 있어요.");
            return false;
        }
        removeWolves(player.getUniqueId());
        double damage = Math.max(WOLF_MIN_DAMAGE, api.weaponPower(player) * WOLF_POWER);
        double health = Math.max(WOLF_MIN_HEALTH, Services.mobs == null ? 0 : Services.mobs.referenceHealth(run));
        List<Wolf> wolves = new ArrayList<>();
        for (int i = 0; i < WOLVES; i++) {
            Location at = player.getLocation().add(i == 0 ? 1 : -1, 0, 0);
            if (!room.contains(at) || !at.getBlock().isPassable()) {
                at = player.getLocation();
            }
            Wolf wolf = at.getWorld().spawn(at, Wolf.class, CreatureSpawnEvent.SpawnReason.CUSTOM, entity -> {
                entity.setPersistent(false);
                entity.setRemoveWhenFarAway(false);
                entity.setAdult();
                entity.setTamed(true);
                entity.setOwner(player);
                entity.setSitting(false);
                entity.getPersistentDataContainer().set(DungeonKeys.MOB, PersistentDataType.STRING, "ally_wolf");
                entity.getPersistentDataContainer().set(DungeonKeys.RUN, PersistentDataType.INTEGER, run.id);
                entity.getPersistentDataContainer().set(DungeonKeys.ALLY, PersistentDataType.BOOLEAN, true);
                entity.customName(Component.text(player.getName() + "의 늑대", NamedTextColor.GREEN));
                AttributeInstance attack = entity.getAttribute(Attribute.ATTACK_DAMAGE);
                if (attack != null) {
                    attack.setBaseValue(damage);
                }
                AttributeInstance maxHealth = entity.getAttribute(Attribute.MAX_HEALTH);
                if (maxHealth != null) {
                    maxHealth.setBaseValue(health);
                    entity.setHealth(maxHealth.getValue());
                }
            });
            api.track(room, wolf);
            wolves.add(wolf);
            wolf.getWorld().spawnParticle(Particle.POOF, wolf.getLocation().add(0, 0.5, 0), 10, 0.3, 0.3, 0.3, 0.02);
        }
        packs.add(new Pack(player.getUniqueId(), run, room, wolves, now + WOLF_TICKS));
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 0.8f, 1.6f);
        return true;
    }

    /** Removes the player's wolves, if any. */
    void removeWolves(UUID owner) {
        for (Iterator<Pack> it = packs.iterator(); it.hasNext(); ) {
            Pack pack = it.next();
            if (pack.owner.equals(owner)) {
                dismiss(pack);
                it.remove();
            }
        }
    }

    void removeWolves(DungeonRun run) {
        for (Iterator<Pack> it = packs.iterator(); it.hasNext(); ) {
            Pack pack = it.next();
            if (pack.run == run) {
                dismiss(pack);
                it.remove();
            }
        }
    }

    private void dismiss(Pack pack) {
        for (Wolf wolf : pack.wolves) {
            if (wolf.isValid()) {
                wolf.getWorld().spawnParticle(Particle.POOF, wolf.getLocation().add(0, 0.5, 0), 10, 0.3, 0.3, 0.3, 0.02);
                wolf.remove();
            }
            pack.room.entities.remove(wolf);
        }
    }

    private boolean reviveOther(Player player, DungeonRun run) {
        List<Player> downed = api.downed(run);
        if (downed.isEmpty()) {
            api.info(player, "되살릴 파티원이 없어요. 죽을 만큼 다치면 등불이 저절로 쓰여요.");
            return false;
        }
        Player target = downed.getFirst();
        if (!api.revive(target, player.getLocation(), REVIVE_FRACTION, REVIVE_INVULNERABLE_TICKS)) {
            return false;
        }
        lanternEffect(player.getLocation());
        for (Player member : api.players(run)) {
            api.info(member, player.getName() + "님이 되살림 등불로 " + target.getName() + "님을 되살렸어요.");
        }
        return true;
    }

    /** The lantern saves its carrier from a lethal hit. Returns whether one was spent. */
    boolean reviveSelf(Player player) {
        if (!module.items.take(player, ConsumableType.REVIVE_LANTERN.id)) {
            return false;
        }
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        double max = attribute == null ? api.maxHealth(player) : Math.min(attribute.getValue(), api.maxHealth(player));
        player.setHealth(Math.max(1, max * REVIVE_FRACTION));
        player.setFireTicks(0);
        api.invulnerable(player, REVIVE_INVULNERABLE_TICKS);
        lanternEffect(player.getLocation());
        api.info(player, "되살림 등불이 꺼지며 목숨을 지켜 줬어요.");
        return true;
    }

    private void lanternEffect(Location at) {
        at.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, at.clone().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.03);
        at.getWorld().playSound(at, Sound.ITEM_TOTEM_USE, 0.8f, 1.2f);
    }

    // ---- polling ------------------------------------------------------------------------

    /** Ends a player's timed buffs and pays out the heals still owed. */
    void tickPlayer(Player player, PlayerState state, TreasurePlayer profile, int now) {
        if (profile.stoneskinUntil != 0 && now >= profile.stoneskinUntil) {
            profile.stoneskinUntil = 0;
            state.stats.clear(STONESKIN_SOURCE);
        }
        if (profile.berserkUntil != 0 && now >= profile.berserkUntil) {
            profile.berserkUntil = 0;
            state.stats.clear(BERSERK_SOURCE);
        }
        if (profile.regenPulses > 0 && now >= profile.nextRegen) {
            profile.regenPulses--;
            profile.nextRegen = now + BIG_HEAL_PULSE_TICKS;
            if (!state.down) {
                api.heal(player, 1);
            }
        }
    }

    /** Wolves of the run: gone after 20 seconds or once their owner leaves the room; otherwise kept hunting. */
    void tick(DungeonRun run, int now) {
        smoked.values().removeIf(smoke -> now >= smoke.until);
        for (Iterator<Pack> it = packs.iterator(); it.hasNext(); ) {
            Pack pack = it.next();
            if (pack.run != run) {
                continue;
            }
            Player owner = Bukkit.getPlayer(pack.owner);
            pack.wolves.removeIf(wolf -> !wolf.isValid());
            if (now >= pack.until || pack.wolves.isEmpty() || owner == null || api.run(owner) != run || api.isDown(owner)
                    || !pack.room.boxContains(owner.getLocation())) {
                dismiss(pack);
                it.remove();
                continue;
            }
            for (Wolf wolf : pack.wolves) {
                LivingEntity target = wolf.getTarget();
                if (target != null && target.isValid() && !target.isDead() && api.isDungeonMob(target)) {
                    continue;
                }
                List<LivingEntity> mobs = module.mobsNear(wolf.getLocation(), WOLF_SEEK_RANGE);
                mobs.removeIf(mob -> !pack.room.boxContains(mob.getLocation()));
                mobs.sort(Comparator.comparingDouble(mob -> mob.getLocation().distanceSquared(wolf.getLocation())));
                wolf.setTarget(mobs.isEmpty() ? null : mobs.getFirst());
            }
        }
    }

    void shutdown() {
        for (Pack pack : packs) {
            dismiss(pack);
        }
        packs.clear();
        smoked.clear();
    }
}
