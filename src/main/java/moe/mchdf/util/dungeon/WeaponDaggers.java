package moe.mchdf.util.dungeon;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Tool;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 비도, six daggers that hang in the air around the player. Held right click throws one after another; each sticks in
 * the first mob or wall. A left click tears all of them loose, and they fly back to the player and hurt once more: the
 * mobs they stuck in and whatever is on their way.
 *
 * <p>No dagger is an entity. They are flown here by numbers, one step a tick, and the mod draws them by the same law
 * from the messages it gets (its docs/weapons.md; the speeds and times below stand there too). Whoever's mod cannot, or
 * who has none, sees item displays instead. Like the resonance cannon a dagger hits through an unseen arrow that lives
 * only while the damage is dealt, so the core counts it as a ranged weapon hit and every hook runs for it. The arrow is
 * tagged with {@link DungeonKeys#DAGGER}. Effects that come by chance ({@link #takesChances}) would come far too often
 * with so many small hits: they wait for the recall, and for its first hit on each mob.
 *
 * <p>The item is a flint that wears a vanilla sword's model: nothing vanilla would do anything with it, so the client
 * goes on sending its right clicks while the button is held, and can strike meanwhile.
 */
final class WeaponDaggers {

    static final int COUNT = 6;
    /** What a dagger deals of the weapon's damage when it is thrown, and when it comes back. */
    static final double THROWN = 0.25;
    static final double BACK = 0.33;
    static final int THROW_TICKS = 6;
    static final double RANGE = 12;
    /** 깊이 박기 counts at most so many daggers in one mob. */
    private static final int DEEPEST = 6;

    /** Blocks a tick of a thrown dagger. */
    private static final double SPEED = 36 / 20.0;
    /** A dagger that comes back flies this many blocks a second, and so many more after each second. */
    private static final double BACK_SPEED = 7;
    private static final double BACK_GAIN = 34;
    /** Seconds until the first dagger of a recall comes loose, and from each to the next. */
    private static final double LOOSE_FIRST = 0.05;
    private static final double LOOSE_NEXT = 0.035;
    /** How close to the player it counts as back, and how long it may take at most. */
    private static final double CAUGHT = 0.6;
    private static final int BACK_MOST_TICKS = 80;
    /** How far outside a mob's box a dagger still catches it. */
    private static final double WIDTH = 0.3;
    /** How far a dagger may fall that met nothing, and how fast, in blocks a second. */
    private static final double FALL_REACH = 24;
    private static final double FALL_SPEED = 20;

    /** The extra dagger of 멀티 샷 leaves this much to the side: degrees, and blocks. */
    private static final double ASIDE_DEGREES = 3;
    private static final double ASIDE = 0.16;

    /** The client clicks every 4 ticks while the right button is held; one that is a tick late on the way still counts as held. */
    private static final int HELD_TICKS = 5;
    /** From a recall to the next throw. */
    private static final int REST_TICKS = 7;
    private static final int HINT_TICKS = 40;
    /** A throw only makes a mob stumble; the full push of a hit, every 0.3 s, would keep everything away for good. */
    private static final double STUMBLE = 0.12;

    /** What it looks like without the mod. No sword of the dungeon is golden. */
    private static final NamespacedKey PLAIN_MODEL = NamespacedKey.minecraft("golden_sword");
    private static final float FLOATING_SIZE = 0.32f;
    private static final float FLYING_SIZE = 0.7f;
    private static final int TRAIL_TICKS = 7;

    private enum State { HOME, FLYING, FALLING, STUCK, BACK }

    /** One left click that called daggers back. The next may come while some of this one are still under way. */
    private static final class Recall {
        final int tick;
        final int called;
        /** How many of them are not back yet. */
        int left;
        /** The mobs it has hurt already. */
        final Set<UUID> cut = new HashSet<>();
        /** What 깊이 박기 adds on each mob. */
        final Map<UUID, Double> deep = new HashMap<>();

        Recall(int tick, int called) {
            this.tick = tick;
            this.called = called;
            this.left = called;
        }
    }

    private static final class Dagger {
        final int id;
        State state = State.HOME;
        Vector at = new Vector();
        /** Where it points and flies, of length 1. */
        Vector way = new Vector(0, 1, 0);
        double flown;
        /** Mobs it goes through before it sticks (관통). */
        int left;
        /** Mobs it has hit on this way, there or back. */
        final Set<UUID> struck = new HashSet<>();
        /** The tick it was thrown, lies still after its fall, or comes loose. */
        int since;
        /** What called it back last. */
        @Nullable Recall recall;
        /** The mob it sticks in, where in it, and how that mob stood then. */
        @Nullable LivingEntity in;
        Vector off = new Vector();
        float faced;
        /** What players without the mod see. */
        @Nullable ItemDisplay shown;

        Dagger(int id) {
            this.id = id;
        }

        boolean extra() {
            return id >= COUNT;
        }

        /** Somewhere out there, and not on its way back yet. */
        boolean out() {
            return state != State.HOME && state != State.BACK;
        }
    }

    /** One player's daggers. */
    private static final class Belt {
        final Player player;
        final DungeonRun run;
        final WeaponSpec spec;
        final int floor;
        final List<Dagger> daggers = new ArrayList<>();
        int nextExtra = COUNT;
        int side = 1;
        int clicked = -1000;
        int ready;
        int hinted = -1000;
        int whirlUntil;
        /** The daggers' number that players without the mod were told last. */
        int told = COUNT;

        Belt(Player player, DungeonRun run, WeaponSpec spec) {
            this.player = player;
            this.run = run;
            this.spec = spec;
            this.floor = run.floorsBuilt;
            for (int id = 0; id < COUNT; id++) {
                daggers.add(new Dagger(id));
            }
        }

        int home() {
            return (int) daggers.stream().filter(dagger -> dagger.state == State.HOME).count();
        }
    }

    private final DungeonApi api;
    private final WeaponArsenal arsenal;
    private final Map<UUID, Belt> belts = new HashMap<>();
    private final BukkitTask task;
    /** The mob a dagger is hitting right now: a hit does not push it as an arrow would. */
    private @Nullable LivingEntity hitting;

    WeaponDaggers(DungeonApi api, WeaponArsenal arsenal) {
        this.api = api;
        this.arsenal = arsenal;
        this.task = Bukkit.getScheduler().runTaskTimer(api.plugin(), () -> tick(), 1, 1);
    }

    // ---- what others ask ----------------------------------------------------------------

    /** Whether the player's mod draws the daggers itself. */
    static boolean drawnByMod(Player player) {
        return ModLink.draws(player, Wire.DAGGER);
    }

    /** The picture of this weapon in the windows of the player's mod ({@link Wire.GearPiece}). */
    static String icon(Player player) {
        return drawnByMod(player) ? "mcutil:item/dagger" : PLAIN_MODEL.getKey();
    }

    /** Gives the item its looks without the mod. */
    static void sharpen(ItemStack item) {
        item.editMeta(meta -> {
            meta.setItemModel(PLAIN_MODEL);
            meta.setMaxStackSize(1);
        });
        // Like a sword it breaks nothing in creative mode, where a left click would otherwise.
        item.setData(DataComponentTypes.TOOL, Tool.tool().canDestroyBlocksInCreative(false).build());
    }

    /** A dagger to look at only. It carries the weapon's mark, by which the mod knows what to draw. */
    static ItemStack blade(int tier) {
        ItemStack item = new ItemStack(WeaponFamily.DAGGER.material(tier));
        sharpen(item);
        item.editMeta(meta -> {
            meta.setEnchantmentGlintOverride(tier >= WeaponSpec.TRAIT_TIER);
            meta.getPersistentDataContainer().set(WeaponSpec.KEY, PersistentDataType.STRING,
                    new WeaponSpec(WeaponFamily.DAGGER, tier, List.of()).encode());
        });
        return item;
    }

    static boolean isDagger(@Nullable Projectile projectile) {
        return projectile != null && projectile.getPersistentDataContainer().has(DungeonKeys.DAGGER);
    }

    /** Whether this is a dagger on its way out, not one that comes back. */
    static boolean isThrown(@Nullable Projectile projectile) {
        return projectile != null && "throw".equals(
                projectile.getPersistentDataContainer().get(DungeonKeys.DAGGER, PersistentDataType.STRING));
    }

    /** Whether effects that come by chance, or that throw a mob about, may come from this hit: with daggers once a recall. */
    static boolean takesChances(@Nullable Projectile projectile) {
        String kind = projectile == null ? null
                : projectile.getPersistentDataContainer().get(DungeonKeys.DAGGER, PersistentDataType.STRING);
        return kind == null || kind.equals("back");
    }

    /** Whether this trait of a 비도 works on the way back only. */
    static boolean onlyComingBack(WeaponTrait trait) {
        return trait == WeaponTrait.CHAIN || trait == WeaponTrait.KNOCKBACK;
    }

    // ---- what the player does -----------------------------------------------------------

    private static @Nullable WeaponSpec daggers(@Nullable ItemStack item) {
        WeaponSpec spec = WeaponSpec.of(item);
        return spec != null && spec.family == WeaponFamily.DAGGER ? spec : null;
    }

    private boolean able(Player player) {
        return player.isOnline() && api.run(player) != null && !api.isDown(player)
                && (Services.powerUps == null || !Services.powerUps.choosing(player));
    }

    private @Nullable Belt belt(Player player) {
        DungeonRun run = api.run(player);
        WeaponSpec spec = arsenal.spec(player);
        if (run == null || spec.family != WeaponFamily.DAGGER) {
            return null;
        }
        return belts.computeIfAbsent(player.getUniqueId(), id -> new Belt(player, run, spec));
    }

    /** A right click with the daggers in hand. The client sends one every few ticks while the button is held. */
    void click(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!event.getAction().isRightClick() || event.getHand() != EquipmentSlot.HAND || daggers(event.getItem()) == null) {
            return;
        }
        // Somebody else has taken this click: an altar, the way on, a pick.
        boolean taken = event.useItemInHand() == Event.Result.DENY;
        Belt belt = taken || !able(player) ? null : belt(player);
        if (belt != null) {
            belt.clicked = now();
            if (now() >= belt.ready) {
                throwNext(belt);
            }
        }
    }

    private void throwNext(Belt belt) {
        Player player = belt.player;
        int now = now();
        Dagger next = null;
        for (Dagger dagger : belt.daggers) {
            if (dagger.state == State.HOME) {
                next = dagger;
                break;
            }
        }
        if (next == null) {
            if (now - belt.hinted >= HINT_TICKS && belt.daggers.stream().anyMatch(Dagger::out)) {
                belt.hinted = now;
                player.sendActionBar(Component.text("비도를 다 던졌어요. 좌클릭하면 모두 돌아와요", NamedTextColor.GRAY));
                player.playSound(player.getLocation(), Sound.BLOCK_DISPENSER_FAIL, 0.4f, 1.6f);
            }
            return;
        }
        belt.ready = now + THROW_TICKS;
        Location eye = player.getEyeLocation();
        Vector way = eye.getDirection().normalize();
        player.swingMainHand();
        World world = player.getWorld();
        world.playSound(eye, Sound.ITEM_TRIDENT_THROW, 0.45f, 1.7f);
        leave(belt, next, eye.toVector(), way);
        PlayerState state = api.state(player);
        if (state != null && api.random().nextDouble() < state.stats.raw(Stats.Stat.MULTI_SHOT)) {
            Dagger extra = new Dagger(belt.nextExtra++);
            belt.daggers.add(extra);
            belt.side = -belt.side;
            Vector aside = DisplayFx.across(way)[0].multiply(ASIDE * belt.side);
            world.playSound(eye, Sound.ITEM_TRIDENT_THROW, 0.45f, 2f);
            // Turning to the right is turning about the axis that points down.
            leave(belt, extra, eye.toVector().add(aside), way.clone().rotateAroundY(-Math.toRadians(ASIDE_DEGREES) * belt.side));
        }
        gauge(belt);
    }

    private void leave(Belt belt, Dagger dagger, Vector from, Vector way) {
        dagger.state = State.FLYING;
        dagger.at = from;
        dagger.way = way;
        dagger.flown = 0;
        dagger.left = belt.spec.has(WeaponTrait.PIERCE) ? WeaponTrait.PIERCE_EXTRA[belt.spec.strength() - 1] : 0;
        dagger.struck.clear();
        dagger.since = now();
        dagger.in = null;
        WeaponFx.tell(belt.player, belt.spec, "throw", List.of(), dagger.id, from.getX(), from.getY(), from.getZ(),
                way.getX(), way.getY(), way.getZ(), dagger.extra() ? 1 : 0);
        appear(belt, dagger);
        fly(belt, dagger);
    }

    /** A swing of the hand that holds the daggers: whatever is out there comes back. */
    void recall(Player player) {
        Belt belt = belts.get(player.getUniqueId());
        if (belt == null || !able(player) || daggers(player.getInventory().getItemInMainHand()) == null) {
            return;
        }
        List<Dagger> out = belt.daggers.stream().filter(Dagger::out).toList();
        if (out.isEmpty()) {
            return;
        }
        int now = now();
        Recall recall = new Recall(now, out.size());
        belt.ready = Math.max(belt.ready, now + REST_TICKS);
        WeaponFx.tell(player, belt.spec, "recall", List.of(), out.stream().mapToDouble(dagger -> dagger.id).toArray());
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_TRIDENT_RETURN, 0.9f, 1.3f);
        Map<LivingEntity, List<Dagger>> stuck = new LinkedHashMap<>();
        for (int i = 0; i < out.size(); i++) {
            Dagger dagger = out.get(i);
            dagger.struck.clear();
            if (dagger.in != null && alive(dagger.in)) {
                stuck.computeIfAbsent(dagger.in, mob -> new ArrayList<>()).add(dagger);
                dagger.struck.add(dagger.in.getUniqueId());
            }
            dagger.state = State.BACK;
            dagger.recall = recall;
            dagger.since = now + (int) Math.round((LOOSE_FIRST + LOOSE_NEXT * i) * 20);
        }
        PlayerState state = api.state(player);
        double deep = state == null ? 0 : state.stats.raw(Stats.Stat.DEEP_STAB);
        stuck.forEach((mob, daggers) -> recall.deep.put(mob.getUniqueId(), deep * Math.min(DEEPEST, daggers.size())));
        stuck.forEach((mob, daggers) -> cut(belt, recall, mob, daggers.size(), towards(daggers.getFirst(), player)));
    }

    // ---- every tick ---------------------------------------------------------------------

    private void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (api.run(player) != null && !api.isDown(player)) {
                // They hang around the player before the first one is thrown.
                belt(player);
            }
        }
        for (Belt belt : List.copyOf(belts.values())) {
            Player player = belt.player;
            if (!player.isOnline() || api.run(player) != belt.run) {
                forget(player);
            } else if (belt.floor != belt.run.floorsBuilt || belt.spec != arsenal.spec(player) || api.isDown(player)) {
                // Another floor, another weapon, or nobody to throw: whatever was out there is gone from there.
                home(belt);
            } else {
                tick(belt);
            }
        }
    }

    private void tick(Belt belt) {
        int now = now();
        Player player = belt.player;
        boolean inHand = daggers(player.getInventory().getItemInMainHand()) != null;
        if (now >= belt.ready && now - belt.clicked <= HELD_TICKS && inHand && able(player)) {
            throwNext(belt);
        }
        Map<Recall, Map<LivingEntity, List<Dagger>>> crossed = new LinkedHashMap<>();
        List<Recall> done = new ArrayList<>();
        boolean back = false;
        for (Dagger dagger : List.copyOf(belt.daggers)) {
            switch (dagger.state) {
                case FLYING -> {
                    if (now > dagger.since) {
                        fly(belt, dagger);
                    }
                }
                case FALLING -> {
                    if (now >= dagger.since) {
                        dagger.state = State.STUCK;
                        player.getWorld().playSound(place(belt, dagger), Sound.ITEM_TRIDENT_HIT_GROUND, 0.35f, 1.7f);
                    }
                }
                case STUCK -> follow(dagger);
                case BACK -> {
                    if (now < dagger.since) {
                        follow(dagger);
                    } else if (comeBack(belt, dagger, crossed.computeIfAbsent(dagger.recall, recall -> new LinkedHashMap<>()))) {
                        back = true;
                        if (--dagger.recall.left == 0) {
                            done.add(dagger.recall);
                        }
                    }
                }
                case HOME -> {
                }
            }
        }
        crossed.forEach((recall, mobs) -> mobs.forEach((mob, daggers) ->
                cut(belt, recall, mob, daggers.size(), daggers.getFirst().way)));
        for (Recall recall : done) {
            player.getWorld().playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_CHAIN, 0.8f, 1.5f);
            int whirl = Services.powerUps == null ? 0 : Services.powerUps.daggersBack(player, recall.called);
            if (whirl > 0) {
                belt.whirlUntil = now + whirl;
            }
        }
        if (back) {
            gauge(belt);
        }
        show(belt, inHand);
    }

    /** One tick of a thrown dagger: through the mobs 관통 lets it pass, into the first other mob or wall. */
    private void fly(Belt belt, Dagger dagger) {
        World world = belt.player.getWorld();
        double step = Math.min(SPEED, RANGE - dagger.flown);
        RayTraceResult wall = world.rayTraceBlocks(place(belt, dagger), dagger.way, step, FluidCollisionMode.NEVER, true);
        double free = wall == null ? step : wall.getHitPosition().distance(dagger.at);
        for (LivingEntity mob : mobsOn(belt, dagger, dagger.way, free)) {
            dagger.struck.add(mob.getUniqueId());
            Vector at = entry(mob, dagger.at, dagger.way, free);
            boolean on = dagger.left-- > 0;
            WeaponFx.tell(belt.player, belt.spec, "hit", List.of(mob), dagger.way.getX(), dagger.way.getY(),
                    dagger.way.getZ(), at.getX(), at.getY(), at.getZ(), on ? 1 : 0, dagger.id);
            if (!on) {
                dagger.at = at;
                stick(dagger, mob);
            }
            strike(belt, mob, belt.spec.power() * THROWN, dagger.way, "throw", now() - dagger.since);
            thrownFx(belt, mob);
            if (!on) {
                return;
            }
        }
        dagger.at = dagger.at.clone().add(dagger.way.clone().multiply(free));
        dagger.flown += step;
        if (wall != null) {
            lodge(belt, dagger, 0);
            world.playSound(place(belt, dagger), Sound.ITEM_TRIDENT_HIT_GROUND, 0.45f, 1.6f);
            if (wall.getHitBlock() != null) {
                // A cracked secret wall gives way to it as to an arrow, and there is nothing left to stick in.
                if (api.crackWall(wall.getHitBlock().getLocation().add(0.5, 0.5, 0.5), 0.5)) {
                    fall(belt, dagger);
                } else {
                    Onlookers.particles(Particle.BLOCK, place(belt, dagger), 6, 0.1, 0.1, 0.1, 0.5,
                            wall.getHitBlock().getBlockData());
                }
            }
        } else if (dagger.flown >= RANGE) {
            fall(belt, dagger);
        }
    }

    /** It has met nothing on its whole way: it drops to the floor, a little further on. */
    private void fall(Belt belt, Dagger dagger) {
        Vector down = new Vector(dagger.way.getX(), Math.min(0, dagger.way.getY()) - 1.1, dagger.way.getZ()).normalize();
        RayTraceResult floor = belt.player.getWorld().rayTraceBlocks(place(belt, dagger), down, FALL_REACH,
                FluidCollisionMode.NEVER, true);
        double far = floor == null ? 0 : floor.getHitPosition().distance(dagger.at);
        dagger.at = dagger.at.clone().add(down.clone().multiply(far));
        dagger.way = down;
        lodge(belt, dagger, far / FALL_SPEED);
    }

    private void lodge(Belt belt, Dagger dagger, double seconds) {
        dagger.state = seconds > 0 ? State.FALLING : State.STUCK;
        dagger.in = null;
        dagger.since = now() + (int) Math.round(seconds * 20);
        WeaponFx.tell(belt.player, belt.spec, "stick", List.of(), dagger.id, dagger.at.getX(), dagger.at.getY(), dagger.at.getZ(),
                dagger.way.getX(), dagger.way.getY(), dagger.way.getZ(), seconds);
    }

    private static void stick(Dagger dagger, LivingEntity mob) {
        dagger.state = State.STUCK;
        dagger.in = mob;
        dagger.faced = mob.getBodyYaw();
        // The box of a mob is wider than its body.
        double wide = mob.getWidth() * 0.4;
        Vector feet = mob.getLocation().toVector();
        Vector off = dagger.at.clone().subtract(feet);
        dagger.off = new Vector(Math.clamp(off.getX(), -wide, wide), Math.clamp(off.getY(), 0, mob.getHeight()), Math.clamp(off.getZ(), -wide, wide));
        dagger.at = feet.add(dagger.off);
    }

    /** A dagger in a mob goes where the mob goes. When the mob is gone it lies on the floor below. */
    private void follow(Dagger dagger) {
        LivingEntity mob = dagger.in;
        if (mob == null) {
            return;
        }
        if (!alive(mob)) {
            dagger.in = null;
            RayTraceResult floor = mob.getWorld().rayTraceBlocks(dagger.at.toLocation(mob.getWorld()), new Vector(0, -1, 0),
                    FALL_REACH, FluidCollisionMode.NEVER, true);
            if (floor != null) {
                dagger.at = floor.getHitPosition();
            }
            dagger.way = new Vector(dagger.way.getX() * 0.35, -1, dagger.way.getZ() * 0.35).normalize();
            return;
        }
        double turn = -Math.toRadians(mob.getBodyYaw() - dagger.faced);
        dagger.at = mob.getLocation().toVector().add(dagger.off.clone().rotateAroundY(turn));
    }

    /** One tick of the way back. Returns whether the dagger has arrived. */
    private boolean comeBack(Belt belt, Dagger dagger, Map<LivingEntity, List<Dagger>> crossed) {
        int age = now() - dagger.since + 1;
        dagger.in = null;
        Vector to = towards(dagger, belt.player).multiply(hand(belt.player).distance(dagger.at));
        double far = to.length();
        double step = Math.min(far, (BACK_SPEED + BACK_GAIN * age / 20) / 20);
        if (far > 1.0e-3) {
            dagger.way = to.multiply(1 / far);
            for (LivingEntity mob : mobsOn(belt, dagger, dagger.way, step)) {
                dagger.struck.add(mob.getUniqueId());
                crossed.computeIfAbsent(mob, hit -> new ArrayList<>()).add(dagger);
            }
            dagger.at = dagger.at.clone().add(dagger.way.clone().multiply(step));
        }
        if (far - step > CAUGHT && age < BACK_MOST_TICKS) {
            return false;
        }
        dagger.state = State.HOME;
        if (dagger.extra()) {
            vanish(dagger);
            belt.daggers.remove(dagger);
        }
        return true;
    }

    // ---- hits ---------------------------------------------------------------------------

    /** So many daggers are torn out of the mob, or cut through it on their way back, at once. */
    private void cut(Belt belt, Recall recall, LivingEntity mob, int count, Vector way) {
        double deep = recall.deep.getOrDefault(mob.getUniqueId(), 0.0);
        WeaponFx.tell(belt.player, belt.spec, "cut", List.of(mob), way.getX(), way.getY(), way.getZ(), count, deep * 100);
        mob.getWorld().playSound(mob.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.6f, 1.5f);
        Location chest = WeaponFx.chest(mob);
        plainly(belt, () -> DisplayFx.burst(chest, Material.REDSTONE, 2 + Math.min(DEEPEST, count), 0.7, 0.22f));
        strike(belt, mob, belt.spec.power() * BACK * count * (1 + deep), way, recall.cut.add(mob.getUniqueId()) ? "back" : "again",
                now() - recall.tick);
    }

    /** {@code age} is how many ticks ago the player did what hits now, for whoever wants to know when that was. */
    private void strike(Belt belt, LivingEntity mob, double amount, Vector way, String kind, int age) {
        if (!alive(mob)) {
            return;
        }
        Arrow carrier = mob.getWorld().spawn(WeaponFx.chest(mob), Arrow.class, arrow -> {
            arrow.setPersistent(false);
            arrow.setSilent(true);
            arrow.setGravity(false);
            arrow.setVisibleByDefault(false);
            arrow.setShooter(belt.player);
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            arrow.setVelocity(way.clone());
            if (age > 0) {
                // It has lived for 0 by itself, which cannot be set.
                arrow.setTicksLived(age);
            }
            arrow.getPersistentDataContainer().set(WeaponSpec.KEY, PersistentDataType.STRING, belt.spec.encode());
            arrow.getPersistentDataContainer().set(DungeonKeys.DAGGER, PersistentDataType.STRING, kind);
        });
        // As with the cannon: an attack of the player through the arrow, which nothing dodges or shrugs off.
        DamageSource source = DamageSource.builder(DamageType.PLAYER_ATTACK).withDirectEntity(carrier)
                .withCausingEntity(belt.player).build();
        hitting = mob;
        try {
            mob.setNoDamageTicks(0);
            mob.damage(amount, source);
        } finally {
            hitting = null;
            carrier.remove();
        }
        if (kind.equals("throw") && alive(mob) && !api.isBoss(mob)) {
            mob.knockback(STUMBLE, -way.getX(), -way.getZ());
        }
    }

    void onKnockback(EntityKnockbackEvent event) {
        if (event.getEntity() == hitting) {
            event.setCancelled(true);
        }
    }

    /** What a dagger meets on the next {@code length} blocks of its way and has not hit yet, nearest first. */
    private List<LivingEntity> mobsOn(Belt belt, Dagger dagger, Vector way, double length) {
        BoundingBox area = BoundingBox.of(dagger.at, dagger.at.clone().add(way.clone().multiply(length))).expand(2);
        List<LivingEntity> found = new ArrayList<>();
        for (Entity entity : belt.player.getWorld().getNearbyEntities(area)) {
            if (!(entity instanceof LivingEntity living) || entity instanceof Player || !alive(living)
                    || dagger.struck.contains(living.getUniqueId())
                    || !api.isDungeonMob(living) && !living.getPersistentDataContainer().has(DungeonKeys.GHOST)) {
                continue;
            }
            Integer owner = living.getPersistentDataContainer().get(DungeonKeys.RUN, PersistentDataType.INTEGER);
            if (owner != null && owner != belt.run.id) {
                continue;
            }
            BoundingBox box = living.getBoundingBox().expand(WIDTH);
            if (box.contains(dagger.at) || box.rayTrace(dagger.at, way, length) != null) {
                found.add(living);
            }
        }
        found.sort(Comparator.comparingDouble(living -> living.getBoundingBox().getCenter().subtract(dagger.at).dot(way)));
        return found;
    }

    /** Where on its way the dagger goes into the mob. */
    private static Vector entry(LivingEntity mob, Vector from, Vector way, double length) {
        BoundingBox box = mob.getBoundingBox();
        if (box.contains(from)) {
            return from.clone();
        }
        RayTraceResult hit = box.rayTrace(from, way, length + 1);
        if (hit == null) {
            hit = box.expand(WIDTH).rayTrace(from, way, length);
        }
        return hit == null ? from.clone() : hit.getHitPosition();
    }

    private static boolean alive(LivingEntity mob) {
        return mob.isValid() && !mob.isDead();
    }

    /** Where the daggers come back to. */
    private static Vector hand(Player player) {
        return player.getEyeLocation().toVector().add(new Vector(0, -0.35, 0));
    }

    private static Vector towards(Dagger dagger, Player player) {
        Vector to = hand(player).subtract(dagger.at);
        return to.lengthSquared() < 1.0e-6 ? dagger.way.clone() : to.normalize();
    }

    private static Location place(Belt belt, Dagger dagger) {
        return dagger.at.toLocation(belt.player.getWorld());
    }

    private static int now() {
        return Bukkit.getCurrentTick();
    }

    // ---- without the mod ----------------------------------------------------------------

    private static void plainly(Belt belt, Runnable drawing) {
        DisplayFx.plainly(belt.player.getWorld(), WeaponDaggers::drawnByMod, drawing);
    }

    /** Tells a player without the mod how many are left; the mod shows that by itself. */
    private void gauge(Belt belt) {
        int home = belt.home();
        if (home != belt.told && !drawnByMod(belt.player)) {
            belt.told = home;
            belt.player.sendActionBar(Component.text("비도 ", NamedTextColor.GRAY)
                    .append(Component.text("◆".repeat(home), NamedTextColor.GOLD))
                    .append(Component.text("◇".repeat(COUNT - home), NamedTextColor.DARK_GRAY))
                    .append(Component.text(home == 0 ? " · 좌클릭하면 돌아와요" : "", NamedTextColor.GRAY)));
        }
    }

    private void thrownFx(Belt belt, LivingEntity mob) {
        mob.getWorld().playSound(mob.getLocation(), Sound.ITEM_TRIDENT_HIT, 0.5f, 1.7f);
        Location chest = WeaponFx.chest(mob);
        plainly(belt, () -> DisplayFx.burst(chest, WeaponFx.MOTE[belt.spec.tier - 1], 2, 0.5, 0.2f));
    }

    private void appear(Belt belt, Dagger dagger) {
        Location at = place(belt, dagger);
        plainly(belt, () -> {
            if (dagger.shown == null || !dagger.shown.isValid()) {
                dagger.shown = DisplayFx.blade(at, dagger.way, blade(belt.spec.tier), FLYING_SIZE);
            } else {
                DisplayFx.resize(dagger.shown, FLYING_SIZE);
                DisplayFx.point(dagger.shown, at, dagger.way, 1);
            }
            if (belt.spec.tier >= WeaponSpec.TRAIT_TIER) {
                DisplayFx.trail(dagger.shown, WeaponFx.MOTE[belt.spec.tier - 1], 0.16f, TRAIL_TICKS);
            }
        });
    }

    private static void vanish(Dagger dagger) {
        DisplayFx.remove(dagger.shown);
        dagger.shown = null;
    }

    /** Moves every display to where its dagger is; those at home hang beside the player's shoulders, or circle them. */
    private void show(Belt belt, boolean inHand) {
        boolean watched = belt.player.getWorld().getPlayers().stream().anyMatch(viewer -> !drawnByMod(viewer));
        boolean whirling = now() < belt.whirlUntil;
        Location eye = belt.player.getEyeLocation();
        boolean held = false;
        for (Dagger dagger : belt.daggers) {
            boolean home = dagger.state == State.HOME;
            // The next one to go is the one in the hand.
            boolean first = home && !held;
            held |= home;
            if (!watched || home && (!inHand || first && !whirling)) {
                vanish(dagger);
                continue;
            }
            Location at = place(belt, dagger);
            Vector way = dagger.way;
            if (home && whirling) {
                double angle = now() * 0.475 + Math.PI * 2 * dagger.id / COUNT;
                at = belt.player.getLocation().add(Math.cos(angle) * 2.05, 1.04, Math.sin(angle) * 2.05);
                way = new Vector(-Math.sin(angle), 0, Math.cos(angle));
            } else if (home) {
                int side = dagger.id % 2 == 0 ? 1 : -1;
                int row = dagger.id / 2;
                double yaw = Math.toRadians(eye.getYaw());
                Vector ahead = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
                Vector right = new Vector(-Math.cos(yaw), 0, -Math.sin(yaw));
                at = eye.clone().add(ahead.multiply(1.25)).add(right.clone().multiply(side * (0.78 + 0.18 * row)))
                        .add(0, -0.42 + 0.2 * row + 0.03 * Math.sin(now() * 0.1 + dagger.id), 0);
                // Their tips lean inwards and frame the view.
                way = new Vector(0, 1, 0).add(right.multiply(side * -0.3)).normalize();
            }
            if (dagger.shown == null || !dagger.shown.isValid()) {
                Location start = at;
                Vector points = way;
                plainly(belt, () -> dagger.shown = DisplayFx.blade(start, points, blade(belt.spec.tier), home && !whirling ? FLOATING_SIZE : FLYING_SIZE));
            } else {
                DisplayFx.resize(dagger.shown, home && !whirling ? FLOATING_SIZE : FLYING_SIZE);
                DisplayFx.point(dagger.shown, at, way, home ? 2 : 1);
            }
        }
        // Whoever came into the world after a display was made has to be told as well whom it is for.
        if (now() % 20 == 0) {
            for (Dagger dagger : belt.daggers) {
                if (dagger.shown != null) {
                    ItemDisplay shown = dagger.shown;
                    shown.getWorld().getPlayers().stream().filter(WeaponDaggers::drawnByMod)
                            .forEach(viewer -> viewer.hideEntity(api.plugin(), shown));
                }
            }
        }
    }

    // ---- the end ------------------------------------------------------------------------

    /** All daggers are in their places again at once, wherever they were. */
    private void home(Belt belt) {
        WeaponFx.tell(belt.player, belt.spec, "home", List.of());
        belt.daggers.forEach(WeaponDaggers::vanish);
        belts.remove(belt.player.getUniqueId());
    }

    /** The player has left the entry. */
    void forget(Player player) {
        Belt belt = belts.remove(player.getUniqueId());
        if (belt != null) {
            belt.daggers.forEach(WeaponDaggers::vanish);
        }
    }

    void shutdown() {
        task.cancel();
        belts.values().forEach(belt -> belt.daggers.forEach(WeaponDaggers::vanish));
        belts.clear();
    }
}
