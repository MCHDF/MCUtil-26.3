package moe.mchdf.util.dungeon;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.AbstractCubeMob;
import org.bukkit.entity.Breeze;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.SlimeSplitEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The floor bosses. Picks a boss for every boss room from the depth's pool, runs its {@link BossFight}
 * through the room's {@link RoomHandler}, and owns the events a fight needs: a boss's damage is taken out
 * of the event into the fight's own health pool, and what a boss, its summons and its projectiles deal to
 * players is set from the zone's numbers.
 */
final class BossModule implements DungeonModule, Listener {

    /** On every body, summon and projectile of a fight: the factor of the boss's attack its hits deal. A double. */
    static final NamespacedKey DAMAGE = new NamespacedKey("mcutil", "boss_damage");
    /** On a fight's projectile: which attack it belongs to, a string the boss class reads when it lands. */
    static final NamespacedKey PROJECTILE = new NamespacedKey("mcutil", "boss_projectile");
    /** On the click box of a reward altar: "depth:strong". */
    static final NamespacedKey ALTAR = new NamespacedKey("mcutil", "boss_altar");
    /** On a player's projectile that has already hurt a boss it would have bounced off. */
    private static final NamespacedKey SPENT = new NamespacedKey("mcutil", "boss_spent");

    /** Chance of a "강한 기운" boss from the next zone, and the first depth it can happen at. */
    static final double STRONG_CHANCE = 0.10;
    static final int STRONG_FROM_DEPTH = 2;
    /**
     * From this run (회차) on, floor bosses come from the abyss pool, every boss is awakened, and 공허의 여왕 waits on
     * the run's last floor for a party that can see her.
     */
    static final int AWAKENED_FROM_RUN = 3;
    /** Ticks after a run's first floor starts before the awakened warning title, so the floor title is read first. */
    private static final int AWAKENED_WARNING_DELAY = 70;
    /** Power-up options at the reward altar: after an ordinary boss and after a strong one. */
    static final int OPTIONS = 3;
    static final int OPTIONS_STRONG = 4;
    /** Blocks between the room's middle and the reward altar. */
    static final double ALTAR_OFFSET = 3;
    /** Damage that kills any body: the killing blow is let through as this much. */
    private static final double LETHAL = 1.0e6;
    private static final String PICK = "boss:pick";

    /** Which bosses an entry has met, so a floor never repeats the last one and forms are used once each. */
    private static final class History {
        final Set<BossType> met = EnumSet.noneOf(BossType.class);
        final Set<BossType> awakened = EnumSet.noneOf(BossType.class);
        BossType last;
    }

    final DungeonApi api;
    /** Bodies of bosses by entity id: hits on these go to the fight's health pool. */
    final Map<UUID, BossFight> bodies = new HashMap<>();
    /** Bodies, summons and projectiles by entity id: what these deal to players is set by the fight. */
    final Map<UUID, BossFight> owned = new HashMap<>();
    private final Map<Room, BossFight> fights = new IdentityHashMap<>();
    private final Map<DungeonRun, History> histories = new IdentityHashMap<>();
    private final BukkitTask timer;
    /** Set while a pattern hurts a player directly: the exact damage, so the per-mob factor is not applied on top. */
    private double direct = -1;

    BossModule(DungeonApi api) {
        this.api = api;
        Services.handlers.put(RoomType.BOSS, new Handler());
        Services.bossRoster = new Roster();
        Services.bosses = body -> {
            BossFight fight = bodies.get(body.getUniqueId());
            return fight == null || fight.maxHealth <= 0 ? -1 : Math.clamp(fight.health / fight.maxHealth, 0, 1);
        };
        timer = Bukkit.getScheduler().runTaskTimer(api.plugin(), this::tick, 1, 1);
    }

    // ---- choosing a boss ----------------------------------------------------------------

    /**
     * The boss of the next boss room of this entry. In order: a strong boss from the next zone (10% from
     * D2, never an abyss boss), a boss of the pool's zone not met yet, an awakened form of one met before,
     * a boss of a shallower zone not met yet; when all of that is used up the lists start over. Never the
     * boss of the floor before. The pool is the depth's zone, but the abyss pool belongs to runs from
     * {@link #AWAKENED_FROM_RUN} on, whatever the depth: before that a depth of D9 or more still draws from
     * the deep pool. From that run every boss comes awakened, so the awakened-again step is skipped and
     * the history counts each boss as met once. A boss that the mod has to draw is in none of these pools: 공허의
     * 여왕 has a floor of her own ({@link Handler#plan}).
     */
    private BossType.Pick pick(DungeonRun run) {
        History history = histories.computeIfAbsent(run, key -> new History());
        Random random = api.random();
        boolean abyss = awakenedRun(run);
        Depth.Zone zone = abyss ? Depth.Zone.ABYSS : Depth.zone(Math.max(1, run.depth));
        if (!abyss && zone == Depth.Zone.ABYSS) {
            zone = Depth.Zone.DEEP;
        }
        BossType.Pick pick = null;
        if (run.depth >= STRONG_FROM_DEPTH && !abyss && zone.deeper() != Depth.Zone.ABYSS
                && random.nextDouble() < STRONG_CHANCE) {
            BossType strong = any(random, unmet(history, BossType.pool(zone.deeper())));
            if (strong != null) {
                pick = new BossType.Pick(strong, false, true);
            }
        }
        if (pick == null) {
            pick = ordinary(random, history, zone);
        }
        if (pick == null) {
            // Every base and awakened form has been used: start over.
            history.met.clear();
            history.awakened.clear();
            pick = ordinary(random, history, zone);
        }
        if (pick == null) {
            pick = new BossType.Pick(any(random, BossType.pool(zone)), false, false);
        }
        history.last = pick.type();
        (pick.awakened() ? history.awakened : history.met).add(pick.type());
        return abyss && !pick.awakened() ? new BossType.Pick(pick.type(), true, pick.strong()) : pick;
    }

    /** Whether this run is one where the abyss pool is open and every boss is awakened. */
    static boolean awakenedRun(DungeonRun run) {
        return run.run >= AWAKENED_FROM_RUN;
    }

    /** Whether everybody in the entry can see this boss, those who are down included: one that the mod has to draw needs it. */
    private boolean seenByAll(DungeonRun run, BossType type) {
        return !type.drawn || api.players(run).stream().allMatch(player -> ModLink.draws(player, type.id));
    }

    /** The line under the title of an awakened run. */
    static String awakenedLine(DungeonRun run) {
        return awakenedSince(run) + " 모든 보스가 각성한 채로 나타나요";
    }

    private static String awakenedSince(DungeonRun run) {
        return run.run == AWAKENED_FROM_RUN ? "이번 회차부터" : "이번 회차에도";
    }

    @Override
    public void onRunStart(DungeonRun run) {
        if (!awakenedRun(run)) {
            return;
        }
        for (Player player : api.players(run)) {
            player.sendMessage(Component.text("[경고] ", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                    .append(Component.text(awakenedSince(run) + " 모든 층 보스가 각성한 채로 나타나요. "
                            + "심연의 보스가 깨어났고, 각성 페이즈가 하나 더 있으며 패턴이 두 개씩 이어져요.",
                            NamedTextColor.RED).decoration(TextDecoration.BOLD, false)));
        }
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
            for (Player player : api.players(run)) {
                if (!player.isOnline() || api.run(player) != run) {
                    continue;
                }
                // The mod's card of the floor has already said so.
                if (!ModLink.has(player)) {
                    player.showTitle(Title.title(
                            Component.text("⚠ 각성의 회차 ⚠", NamedTextColor.DARK_RED, TextDecoration.BOLD),
                            Component.text(awakenedLine(run), NamedTextColor.RED),
                            Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(4), Duration.ofSeconds(1))));
                }
                player.playSound(Sound.sound(Key.key("entity.wither.spawn"), Sound.Source.MASTER, 0.7f, 0.8f),
                        Sound.Emitter.self());
                player.playSound(Sound.sound(Key.key("entity.elder_guardian.curse"), Sound.Source.MASTER, 0.8f, 0.7f),
                        Sound.Emitter.self());
            }
        }, AWAKENED_WARNING_DELAY);
    }

    private @Nullable BossType.Pick ordinary(Random random, History history, Depth.Zone zone) {
        BossType fresh = any(random, unmet(history, BossType.pool(zone)));
        if (fresh != null) {
            return new BossType.Pick(fresh, false, false);
        }
        List<BossType> back = new ArrayList<>();
        for (BossType type : history.met) {
            // In the abyss every boss is awakened already: an awakened rerun would just repeat one.
            if (zone != Depth.Zone.ABYSS && !history.awakened.contains(type) && type != history.last) {
                back.add(type);
            }
        }
        BossType again = any(random, back);
        if (again != null) {
            return new BossType.Pick(again, true, false);
        }
        List<BossType> shallower = new ArrayList<>();
        for (BossType type : BossType.values()) {
            if (type.zone.ordinal() < zone.ordinal()) {
                shallower.add(type);
            }
        }
        BossType earlier = any(random, unmet(history, shallower));
        return earlier == null ? null : new BossType.Pick(earlier, false, false);
    }

    private static List<BossType> unmet(History history, List<BossType> pool) {
        List<BossType> open = new ArrayList<>();
        for (BossType type : pool) {
            if (!history.met.contains(type) && type != history.last) {
                open.add(type);
            }
        }
        return open;
    }

    private static @Nullable BossType any(Random random, List<BossType> from) {
        return from.isEmpty() ? null : from.get(random.nextInt(from.size()));
    }

    // ---- the roster (practice room) -----------------------------------------------------

    private static final class Roster implements Services.BossRoster {

        @Override
        public List<String> ids() {
            List<String> ids = new ArrayList<>();
            for (BossType type : BossType.values()) {
                ids.add(type.id);
            }
            return ids;
        }

        @Override
        public String name(String id) {
            BossType type = byId(id);
            return type == null ? id : type.name;
        }

        @Override
        public String zone(String id) {
            BossType type = byId(id);
            return type == null ? "" : type.zone.label;
        }

        @Override
        public boolean oneForm(String id) {
            BossType type = byId(id);
            return type != null && type.drawn;
        }

        @Override
        public @Nullable String refusal(Player player, String id) {
            BossType type = byId(id);
            return type == null || !type.drawn || ModLink.draws(player, id) ? null
                    : type.name + "은 MCUtil 모드가 그려 주는 보스예요. 이 보스를 아는 버전의 모드로 들어오면 부를 수 있어요.";
        }

        @Override
        public void prepare(Room room, String id, boolean awakened, boolean strong) {
            BossType type = byId(id);
            if (type != null) {
                room.data.put(PICK, new BossType.Pick(type, awakened, strong));
            }
        }

        @Override
        public Services.@Nullable BossInRoom inRoom(Room room) {
            return room.data.get(PICK) instanceof BossType.Pick pick
                    ? new Services.BossInRoom(pick.type().id, pick.awakened(), pick.strong()) : null;
        }

        @Override
        public @Nullable FloorTheme theme(Room room) {
            return room.data.get(PICK) instanceof BossType.Pick pick ? FloorTheme.of(pick.type()) : null;
        }

        private static @Nullable BossType byId(String id) {
            for (BossType type : BossType.values()) {
                if (type.id.equals(id)) {
                    return type;
                }
            }
            return null;
        }
    }

    // ---- display ------------------------------------------------------------------------

    @Override
    public void view(DungeonRun run, Player player, PlayerState state) {
        BossFight shown = null;
        for (BossFight fight : fights.values()) {
            if (fight.run == run && fight.shownTo(player)) {
                shown = fight;
            }
        }
        ModBoss.show(player, shown);
    }

    // ---- the boss room ------------------------------------------------------------------

    private final class Handler implements RoomHandler {

        /**
         * Chosen before the floor is built, because the whole floor looks like its boss's home ({@link FloorTheme}).
         * The last floor of an awakened run belongs to 공허의 여왕, if everybody can see her.
         */
        @Override
        public void plan(DungeonRun run, Room room) {
            boolean queen = awakenedRun(run) && run.floor >= run.floorsInRun && seenByAll(run, BossType.VOID_QUEEN);
            room.data.put(PICK, queen ? new BossType.Pick(BossType.VOID_QUEEN, true, false) : pick(run));
        }

        @Override
        public void fightStart(DungeonRun run, Room room, List<Player> players) {
            BossFight old = fights.remove(room);
            if (old != null) {
                old.cleanup();
            }
            BossType.Pick pick;
            if (room.data.get(PICK) instanceof BossType.Pick chosen && seenByAll(run, chosen.type())) {
                pick = chosen;
            } else {
                // Somebody's mod can no longer show them the chosen one, or choosing failed when the floor was planned.
                pick = pick(run);
                room.data.put(PICK, pick);
            }
            BossFight fight = pick.type().factory.apply(new BossFight.Spec(BossModule.this, run, room, pick.type(),
                    pick.awakened(), pick.strong()));
            fights.put(room, fight);
            try {
                fight.start(players);
            } catch (RuntimeException e) {
                // A boss that can't be put into the world must not lock the party in: the room counts as cleared.
                api.plugin().getLogger().log(Level.SEVERE, "Boss fight could not start: " + pick.type().id, e);
                fights.remove(room);
                fight.cleanup();
            }
        }

        @Override
        public boolean fightTick(DungeonRun run, Room room, List<Player> players, int now) {
            BossFight fight = fights.get(room);
            return fight == null || fight.coreTick(players);
        }

        @Override
        public void removed(DungeonRun run, Room room) {
            BossFight fight = fights.remove(room);
            if (fight != null) {
                fight.cleanup();
            }
        }
    }

    /** The fights' own timer. */
    private void tick() {
        if (fights.isEmpty()) {
            return;
        }
        for (BossFight fight : new ArrayList<>(fights.values())) {
            try {
                fight.tick();
            } catch (RuntimeException e) {
                api.plugin().getLogger().log(Level.WARNING, "Boss fight step failed: " + fight.type.id, e);
            }
        }
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        for (BossFight fight : fights.values()) {
            if (fight.run == run) {
                fight.forget(player);
                fight.rescaleParty();
            }
        }
    }

    @Override
    public void onRunEnd(DungeonRun run) {
        histories.remove(run);
        fights.entrySet().removeIf(entry -> {
            if (entry.getValue().run != run) {
                return false;
            }
            entry.getValue().cleanup();
            return true;
        });
    }

    @Override
    public void shutdown() {
        timer.cancel();
        for (BossFight fight : new ArrayList<>(fights.values())) {
            fight.cleanup();
        }
        fights.clear();
        histories.clear();
        bodies.clear();
        owned.clear();
    }

    // ---- damage a fight deals -----------------------------------------------------------

    /** Hurts the player for exactly this much, with the mob as the attacker when it still stands. */
    void strike(Player victim, double amount, @Nullable LivingEntity source) {
        strike(victim, amount, source, false);
    }

    /** As above; {@code piercing} damage is a sonic boom, which armour does not lessen. */
    void strike(Player victim, double amount, @Nullable LivingEntity source, boolean piercing) {
        double before = direct;
        direct = amount;
        try {
            if (source != null && source.isValid() && piercing) {
                victim.damage(amount, DamageSource.builder(DamageType.SONIC_BOOM).withDirectEntity(source)
                        .withCausingEntity(source).build());
            } else if (source != null && source.isValid()) {
                victim.damage(amount, source);
            } else {
                victim.damage(amount);
            }
        } finally {
            direct = before;
        }
    }

    /** The fight behind a hit on a player: the damager's, or its shooter's. */
    private @Nullable BossFight fightOf(Entity damager) {
        BossFight fight = owned.get(damager.getUniqueId());
        if (fight == null && damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            fight = owned.get(shooter.getUniqueId());
        }
        return fight;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBossDeals(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Entity damager = event.getDamager();
        // What touched the player decides, not who stands behind it: evoker fangs of a fight are only for show.
        Entity touched = event.getDamageSource().getDirectEntity();
        if (touched != null && owned.containsKey(touched.getUniqueId())) {
            damager = touched;
        }
        BossFight fight = fightOf(damager);
        if (fight == null) {
            return;
        }
        if (direct >= 0) {
            event.setDamage(direct);
            return;
        }
        if (damager instanceof AbstractCubeMob && !fight.touchReady(damager, (Player) event.getEntity())) {
            event.setCancelled(true);
            return;
        }
        Double factor = damager.getPersistentDataContainer().get(DAMAGE, PersistentDataType.DOUBLE);
        if (factor == null && damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            factor = shooter.getPersistentDataContainer().get(DAMAGE, PersistentDataType.DOUBLE);
        }
        if (factor != null && factor <= 0) {
            event.setCancelled(true);
            return;
        }
        event.setDamage(fight.attack() * (factor == null ? 1 : factor));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBossDealt(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim && event.getFinalDamage() > 0) {
            BossFight fight = fightOf(event.getDamager());
            if (fight != null) {
                fight.dealt(victim);
            }
        }
    }

    // ---- damage a fight takes -----------------------------------------------------------

    /** The fighter behind damage to a mob of the fight: a member on their feet, or one for whom an ally fights. */
    private @Nullable Player attacker(EntityDamageEvent event, BossFight fight) {
        Entity cause = event.getDamageSource().getCausingEntity();
        if (cause instanceof Player player) {
            return api.run(player) == fight.run && !api.isDown(player) ? player : null;
        }
        if (cause != null && cause.getPersistentDataContainer().has(DungeonKeys.ALLY)) {
            return fight.nearest(cause.getLocation());
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBossDamaged(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity victim)) {
            return;
        }
        BossFight fight = bodies.get(victim.getUniqueId());
        if (fight == null) {
            BossFight owner = owned.get(victim.getUniqueId());
            if (owner != null) {
                Entity cause = event.getDamageSource().getCausingEntity();
                if (cause != null && fightOf(cause) == owner) {
                    // A boss and its helpers never hurt each other.
                    event.setCancelled(true);
                    return;
                }
                owner.onSummonDamaged(victim, attacker(event, owner), event);
                if (owner.isFixture(victim)) {
                    event.setCancelled(true);
                }
            }
            return;
        }
        Player attacker = attacker(event, fight);
        if (attacker == null) {
            // Only players hurt a boss: no falls, fire, suffocation or other mobs.
            event.setCancelled(true);
            return;
        }
        boolean melee = !api.pluginDamage() && event instanceof EntityDamageByEntityEvent by && by.getDamager() == attacker
                && (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK);
        boolean open = !fight.invulnerable();
        if (fight.damage(attacker, victim, event.getFinalDamage(), melee)) {
            // The killing blow goes through, so the body dies of the player's hit like any other mob.
            event.setDamage(LETHAL);
            return;
        }
        event.setCancelled(true);
        if (open) {
            // No grace period: dungeon creatures take every hit, and the core holds back spammed melee clicks.
            fight.hurtFeedback(victim);
        }
    }

    /** A {@link BossFight#ghost} is there for whatever the server flies. A hidden entity would not be: arrows pass it. */
    @EventHandler
    public void onTrack(PlayerTrackEntityEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(DungeonKeys.GHOST)) {
            event.setCancelled(true);
        }
    }

    /** A swing at something no client knows as an entity: the fight finds out itself what it meets. */
    @EventHandler(ignoreCancelled = true)
    public void onSwing(PlayerAnimationEvent event) {
        Player player = event.getPlayer();
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING
                || WeaponSpec.of(player.getInventory().getItemInMainHand()) == null) {
            return;
        }
        for (BossFight fight : new ArrayList<>(fights.values())) {
            if (fight.valid(player)) {
                fight.onSwing(player);
            }
        }
    }

    /** A hit on a boss that cannot be hurt right now (intro, phase change) is worth nothing to hit effects either. */
    @Override
    public void onHit(Hit hit) {
        BossFight fight = bodies.get(hit.victim.getUniqueId());
        if (fight != null && fight.invulnerable()) {
            hit.damage = 0;
        }
    }

    /**
     * A boss or a summon that turns projectiles away in vanilla (a breeze) is hit by them here instead, so a
     * bow or a trident works on every boss and its helpers. The projectile's damage goes through the usual
     * damage event.
     */
    @EventHandler(ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        BossFight owner = owned.get(projectile.getUniqueId());
        if (owner != null) {
            String kind = projectile.getPersistentDataContainer().get(PROJECTILE, PersistentDataType.STRING);
            owner.onProjectileHit(projectile, kind == null ? "" : kind, event);
            return;
        }
        if (!(event.getHitEntity() instanceof LivingEntity hit) || !(projectile.getShooter() instanceof Player shooter)) {
            return;
        }
        BossFight fight = owned.get(hit.getUniqueId());
        boolean body = bodies.containsKey(hit.getUniqueId());
        if (fight == null || !(hit instanceof Breeze || body && fight.deflectsProjectiles())) {
            return;
        }
        event.setCancelled(true);
        if (projectile.getPersistentDataContainer().has(SPENT)) {
            return;
        }
        projectile.getPersistentDataContainer().set(SPENT, PersistentDataType.BOOLEAN, true);
        boolean trident = projectile instanceof Trident;
        double damage = trident ? 8 : projectile instanceof AbstractArrow arrow
                ? Math.ceil(arrow.getDamage() * projectile.getVelocity().length()) : 1;
        hit.damage(damage, DamageSource.builder(trident ? DamageType.TRIDENT : DamageType.ARROW)
                .withDirectEntity(projectile).withCausingEntity(shooter).build());
        Projectiles.spend(projectile);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSplit(SlimeSplitEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(DAMAGE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrops(EntityDeathEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(DAMAGE)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        LivingEntity mob = event.getEntity();
        BossFight fight = bodies.get(mob.getUniqueId());
        if (fight != null) {
            fight.bodyDied(mob);
            return;
        }
        BossFight owner = owned.remove(mob.getUniqueId());
        if (owner != null) {
            owner.summons.remove(mob);
        }
    }

    // ---- the reward altar ---------------------------------------------------------------

    // Not ignoreCancelled: the core may refuse entity clicks in the dungeon as a rule, and the altar is ours.
    @EventHandler
    public void onAltar(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Interaction altar)) {
            return;
        }
        String reward = altar.getPersistentDataContainer().get(ALTAR, PersistentDataType.STRING);
        if (reward == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || api.run(player) == null || api.isDown(player)) {
            return;
        }
        if (Services.powerUps != null && Services.powerUps.choosing(player)) {
            return;
        }
        if (Services.powerUps == null) {
            api.error(player, "지금은 보상을 고를 수 없어요.");
            return;
        }
        String[] parts = reward.split(":");
        boolean strong = parts.length > 1 && parts[1].equals("1");
        Services.powerUps.openPick(player, new Services.PickSpec("boss:" + parts[0], strong ? OPTIONS_STRONG : OPTIONS,
                1, 1, 0, false, true, true, null), altar.getLocation());
    }
}
