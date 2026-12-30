package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Treasure rooms and the dungeon's own rewards: the 14 consumables, the 16 relics, the 5 boons, discount
 * tokens and the curses of the cursed treasure. This class wires them into the dungeon (services, the room
 * handler, the module hooks, Bukkit events); the lists are in {@link ConsumableType}, {@link RelicType},
 * {@link BoonType}, {@link TreasureCurse} and {@link TreasureKind}, the behaviour in {@link ConsumableUse},
 * {@link RelicUse} and {@link TreasureRooms}.
 */
final class TreasureModule implements DungeonModule, Listener, Services.Treasures {

    static final int MAX_TOKENS = 2;
    /** A click on a pedestal within this many ticks before a right click keeps the item in hand unused. */
    private static final int PEDESTAL_GUARD_TICKS = 3;

    private final DungeonApi api;
    final ConsumableItems items = new ConsumableItems();
    final ConsumableUse consumables;
    private final RelicHold hold;
    final RelicUse relics;
    private final RelicSkills skills;
    final TreasureRooms rooms;
    private final Map<UUID, TreasurePlayer> players = new HashMap<>();

    TreasureModule(DungeonApi api) {
        this.api = api;
        this.consumables = new ConsumableUse(api, this);
        this.hold = new RelicHold();
        this.relics = new RelicUse(api, this, hold);
        this.skills = new RelicSkills(api, this, hold);
        this.rooms = new TreasureRooms(api, this);
        Services.consumables = items;
        Services.treasures = this;
        Services.handlers.put(RoomType.TREASURE, rooms);
    }

    // ---- shared helpers -----------------------------------------------------------------

    TreasurePlayer profile(Player player) {
        return players.computeIfAbsent(player.getUniqueId(), id -> new TreasurePlayer());
    }

    /** Living dungeon mobs (never allies or players) within {@code radius} of the location. */
    List<LivingEntity> mobsNear(Location at, double radius) {
        List<LivingEntity> mobs = new ArrayList<>();
        double limit = radius * radius;
        for (Entity entity : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (entity instanceof LivingEntity mob && !(entity instanceof Player) && mob.isValid() && !mob.isDead()
                    && api.isDungeonMob(mob) && mob.getLocation().distanceSquared(at) <= limit) {
                mobs.add(mob);
            }
        }
        return mobs;
    }

    /** Why the player cannot be given this consumable, or null when it fits. */
    @Nullable String consumableRefusal(Player player, ConsumableType type, int amount) {
        if (type == ConsumableType.REVIVE_LANTERN && items.count(player, type.id) > 0) {
            return "되살림 등불은 1개까지만 가질 수 있어요.";
        }
        return api.canFit(player, type.item(amount)) ? null : "소모품 칸(" + DungeonItems.consumableKeys(player)
                + ")에 넣을 자리가 없어요. 칸을 비우고" + (ModLink.has(player) ? "(버리기 키 + 칸 번호)" : "") + " 다시 골라요.";
    }

    /** Adds treasure silver to one wallet, through the player's own silver bonus and penalty. Returns what was added. */
    int grantSilver(Player player, int amount) {
        PlayerState state = api.state(player);
        double factor = state == null ? 1 : Math.max(0, 1 + state.stats.raw(Stats.Stat.SILVER));
        int total = (int) Math.round(amount * factor);
        api.addSilver(player, total);
        return total;
    }

    void grantBoon(Player player, BoonType boon) {
        PlayerState state = api.state(player);
        if (state == null) {
            return;
        }
        TreasurePlayer profile = profile(player);
        profile.boon = boon;
        profile.boonRooms = BoonType.ROOMS;
        boon.apply(state.stats);
        api.refreshStats(player);
        api.info(player, josa(boon.label, "을", "를") + " 받았어요: " + boon.description);
    }

    void applyCurse(Player player, TreasureCurse curse) {
        PlayerState state = api.state(player);
        if (state == null) {
            return;
        }
        TreasurePlayer profile = profile(player);
        state.stats.clearPrefix(TreasureCurse.PREFIX);
        profile.curse = curse;
        profile.curseRooms = curse == TreasureCurse.RESTLESS ? TreasureCurse.RESTLESS_ROOMS : 0;
        curse.apply(state.stats);
        api.refreshStats(player);
    }

    private void liftCurse(Player player, PlayerState state, boolean tell) {
        TreasurePlayer profile = players.get(player.getUniqueId());
        if (profile == null || profile.curse == null) {
            return;
        }
        profile.curse = null;
        profile.curseRooms = 0;
        state.stats.clearPrefix(TreasureCurse.PREFIX);
        api.refreshStats(player);
        if (tell) {
            api.info(player, "저주가 풀렸어요.");
        }
    }

    /** {@code word} with the particle that fits its last syllable ("검을", "도끼를"). */
    static String josa(String word, String withBatchim, String without) {
        if (word.isEmpty()) {
            return word;
        }
        char last = word.charAt(word.length() - 1);
        if (last < 0xAC00 || last > 0xD7A3) {
            return word + without;
        }
        int batchim = (last - 0xAC00) % 28;
        // "(으)로" takes "로" after ㄹ as well.
        boolean plain = batchim == 0 || (batchim == 8 && withBatchim.equals("으로"));
        return word + (plain ? without : withBatchim);
    }

    private static boolean tagged(@Nullable ItemStack item, String tag) {
        return item != null && !item.isEmpty()
                && tag.equals(item.getPersistentDataContainer().get(DungeonItems.TAG, PersistentDataType.STRING));
    }

    private static void takeOne(Player player, EquipmentSlot hand) {
        ItemStack item = player.getInventory().getItem(hand);
        if (item.isEmpty()) {
            return;
        }
        if (item.getAmount() <= 1) {
            player.getInventory().setItem(hand, null);
        } else {
            ItemStack rest = item.clone();
            rest.setAmount(item.getAmount() - 1);
            player.getInventory().setItem(hand, rest);
        }
    }

    // ---- discount tokens ----------------------------------------------------------------

    @Override
    public List<String> relicIds() {
        List<String> ids = new ArrayList<>();
        for (RelicType type : RelicType.values()) {
            ids.add(type.id);
        }
        return ids;
    }

    @Override
    public ItemStack relicIcon(Player player, String id) {
        RelicType type = relic(id);
        return type == null ? new ItemStack(org.bukkit.Material.BARRIER) : type.item(ModLink.has(player));
    }

    @Override
    public boolean equipRelic(Player player, String id) {
        RelicType type = relic(id);
        if (type == null || api.state(player) == null) {
            return false;
        }
        if (type.isTooNewFor(player)) {
            api.error(player, josa(type.label, "은", "는") + " MCUtil 모드 " + type.since
                    + "부터 쓸 수 있어요. 모드를 업데이트해 주세요.");
            return false;
        }
        relics.equip(player, type);
        api.refreshStats(player);
        return true;
    }

    @Override
    public Services.@Nullable RelicStatus relicStatus(Player player) {
        RelicType type = RelicUse.held(player);
        if (type == null) {
            return null;
        }
        TreasurePlayer profile = profile(player);
        RelicSkill skill = skills.skill(player);
        return new Services.RelicStatus(type.id, type.label, profile.relicReady.getOrDefault(type, 0), type.cooldown * 20,
                type == RelicType.GREED_IDOL && profile.idolRooms.contains(api.room(player)),
                skill == null ? 0 : skill.charge(), skill == null ? 0 : skill.chargeOf());
    }

    @Override
    public int nextConsumable(Player player) {
        return profile(player).nextUse;
    }

    @Override
    public void useConsumable(Player player, int slot) {
        ConsumableType type = ConsumableType.of(player.getInventory().getItem(slot));
        DungeonRun run = api.run(player);
        PlayerState state = api.state(player);
        if (type == null || run == null || state == null || api.isDown(player)
                || Services.powerUps != null && Services.powerUps.choosing(player)) {
            return;
        }
        TreasurePlayer profile = profile(player);
        int now = Bukkit.getCurrentTick();
        if (now < profile.nextUse) {
            return;
        }
        profile.nextUse = now + ConsumableType.COOLDOWN_TICKS;
        if (type.use == ConsumableType.Use.DRINK) {
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 0.6f, 1f);
            consumables.drink(player, state, profile, type, now);
        } else if (!consumables.use(player, run, type, now)) {
            return;
        }
        if (type.use == ConsumableType.Use.THROW) {
            player.swingMainHand();
        }
        // The lantern may have been moved by a revive; take from wherever the stack is now.
        ItemStack stack = player.getInventory().getItem(slot);
        if (ConsumableType.of(stack) == type) {
            player.getInventory().setItem(slot, stack.getAmount() <= 1 ? null : stack.asQuantity(stack.getAmount() - 1));
        } else {
            items.take(player, type.id);
        }
        player.setCooldown(ConsumableType.COOLDOWN_GROUP, ConsumableType.COOLDOWN_TICKS);
    }

    private static @Nullable RelicType relic(String id) {
        for (RelicType type : RelicType.values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return null;
    }

    @Override
    public int discountTokens(Player player) {
        TreasurePlayer profile = players.get(player.getUniqueId());
        return profile == null ? 0 : profile.tokens;
    }

    @Override
    public @Nullable String boon(Player player) {
        TreasurePlayer profile = players.get(player.getUniqueId());
        return profile == null || profile.boon == null ? null : profile.boon.label + " · 방 " + profile.boonRooms + "개";
    }

    @Override
    public @Nullable String curse(Player player) {
        TreasurePlayer profile = players.get(player.getUniqueId());
        if (profile == null || profile.curse == null) {
            return null;
        }
        return profile.curse == TreasureCurse.RESTLESS ? "웨이브 +1 · 방 " + profile.curseRooms + "개" : profile.curse.description;
    }

    @Override
    public boolean useDiscountToken(Player player) {
        TreasurePlayer profile = players.get(player.getUniqueId());
        if (profile == null || profile.tokens <= 0) {
            return false;
        }
        profile.tokens--;
        return true;
    }

    // ---- module hooks -------------------------------------------------------------------

    @Override
    public void onEnter(DungeonRun run, Player player, PlayerState state) {
        players.put(player.getUniqueId(), new TreasurePlayer());
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        skills.leave(player);
        players.remove(player.getUniqueId());
        consumables.removeWolves(player.getUniqueId());
        player.setCooldown(ConsumableType.COOLDOWN_GROUP, 0);
        for (RelicType type : RelicType.values()) {
            player.setCooldown(type.group, 0);
        }
    }

    @Override
    public void onRunEnd(DungeonRun run) {
        consumables.removeWolves(run);
        rooms.runEnded(run);
    }

    @Override
    public void onFloorStart(DungeonRun run) {
        for (Player player : api.players(run)) {
            PlayerState state = api.state(player);
            if (state != null) {
                // A curse never outlives its floor, even if the boss's death was missed.
                liftCurse(player, state, false);
            }
            profile(player).idolRooms.clear();
        }
    }

    @Override
    public void tick(DungeonRun run, int now) {
        int tick = Bukkit.getCurrentTick();
        for (Player player : api.players(run)) {
            PlayerState state = api.state(player);
            if (state != null) {
                TreasurePlayer profile = profile(player);
                consumables.tickPlayer(player, state, profile, tick);
                relics.tickPlayer(player, state, profile);
            }
        }
        consumables.tick(run, tick);
    }

    @Override
    public void onRoomCleared(DungeonRun run, Room room, List<Player> fighters) {
        for (Player player : fighters) {
            PlayerState state = api.state(player);
            TreasurePlayer profile = players.get(player.getUniqueId());
            if (state == null || profile == null) {
                continue;
            }
            if (profile.boon != null && --profile.boonRooms <= 0) {
                api.info(player, josa(profile.boon.label, "이", "가") + " 끝났어요.");
                profile.boon = null;
                state.stats.clear(BoonType.SOURCE);
                api.refreshStats(player);
            }
            if (profile.curse == TreasureCurse.RESTLESS && room.type == RoomType.COMBAT && profile.curseRooms > 0
                    && --profile.curseRooms <= 0) {
                // The two rooms are done; nothing is left of this curse.
                liftCurse(player, state, true);
            }
        }
    }

    @Override
    public void onBossDefeated(DungeonRun run, Room room, List<Player> fighters) {
        for (Player player : api.players(run)) {
            PlayerState state = api.state(player);
            if (state != null) {
                liftCurse(player, state, true);
            }
        }
    }

    @Override
    public void onFightStart(DungeonRun run, Room room, List<Player> fighters) {
        skills.onFight(fighters);
    }

    @Override
    public void onHit(Hit hit) {
        skills.onHit(hit);
    }

    @Override
    public void afterHit(Hit hit) {
        skills.afterHit(hit);
        TreasurePlayer profile = players.get(hit.attacker.getUniqueId());
        if (profile != null) {
            relics.afterHit(hit, profile, Bukkit.getCurrentTick());
        }
    }

    @Override
    public void onHurt(Hurt hurt) {
        skills.onHurt(hurt);
        TreasurePlayer profile = players.get(hurt.victim.getUniqueId());
        if (profile != null) {
            relics.onHurt(hurt, profile, Bukkit.getCurrentTick());
        }
    }

    @Override
    public boolean onLethal(DungeonRun run, Player player, PlayerState state) {
        return consumables.reviveSelf(player);
    }

    @Override
    public void onKill(Kill kill) {
        TreasurePlayer profile = players.get(kill.killer().getUniqueId());
        if (profile != null && profile.boon == BoonType.BLOOD && !kill.state().down
                && !kill.mob().getPersistentDataContainer().has(DungeonKeys.NO_REWARD)) {
            api.heal(kill.killer(), BoonType.BLOOD_HEAL);
        }
    }

    @Override
    public void onDown(DungeonRun run, Player player, PlayerState state) {
        consumables.removeWolves(player.getUniqueId());
    }

    @Override
    public void sidebar(DungeonRun run, Player player, PlayerState state, List<Component> lines) {
        TreasurePlayer profile = players.get(player.getUniqueId());
        if (profile == null) {
            return;
        }
        if (profile.boon != null) {
            lines.add(Component.text("가호: ", NamedTextColor.GRAY).append(Component.text(
                    profile.boon.label + " (남은 방 " + profile.boonRooms + ")", NamedTextColor.GREEN)));
        }
        if (profile.tokens > 0) {
            lines.add(Component.text("할인 증표: ", NamedTextColor.GRAY)
                    .append(Component.text(profile.tokens + "장", NamedTextColor.YELLOW)));
        }
        if (profile.curse != null) {
            String rooms = profile.curse == TreasureCurse.RESTLESS ? " (남은 방 " + profile.curseRooms + ")" : "";
            lines.add(Component.text("저주: ", NamedTextColor.GRAY)
                    .append(Component.text(profile.curse.description + rooms, NamedTextColor.RED)));
        }
    }

    @Override
    public void gear(DungeonRun run, Player player, PlayerState state, GearSheet sheet) {
        RelicType relic = RelicUse.held(player);
        if (relic != null) {
            sheet.relic = relic.gear();
        }
        TreasurePlayer profile = players.get(player.getUniqueId());
        if (profile != null && (profile.boon != null || profile.curse != null)) {
            sheet.boon = profile.gear();
        }
    }

    @Override
    public void shutdown() {
        consumables.shutdown();
        skills.shutdown();
        hold.shutdown();
        rooms.shutdown();
        players.clear();
    }

    // ---- events -------------------------------------------------------------------------

    /**
     * Right click with a consumable: drinks start drinking (vanilla), everything else fires at once. Right
     * click with a relic does nothing, whatever the vanilla item would do. Cancelled events are handled too:
     * a right click in the air always counts as cancelled.
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (Services.powerUps != null && Services.powerUps.choosing(event.getPlayer())) {
            return;
        }
        ItemStack item = event.getItem();
        if (tagged(item, RelicType.TAG)) {
            event.setUseItemInHand(Event.Result.DENY);
            return;
        }
        ConsumableType type = ConsumableType.of(item);
        if (type == null) {
            return;
        }
        Player player = event.getPlayer();
        DungeonRun run = api.run(player);
        if (run == null || api.isDown(player) || event.getHand() != EquipmentSlot.HAND
                || event.useItemInHand() == Event.Result.DENY) {
            event.setUseItemInHand(Event.Result.DENY);
            return;
        }
        TreasurePlayer profile = profile(player);
        int now = Bukkit.getCurrentTick();
        boolean blocked = now < profile.nextUse || now - profile.lastPedestalClick < PEDESTAL_GUARD_TICKS;
        if (type.use == ConsumableType.Use.DRINK) {
            if (blocked) {
                event.setUseItemInHand(Event.Result.DENY);
            }
            return;
        }
        event.setCancelled(true);
        if (blocked) {
            return;
        }
        profile.nextUse = now + ConsumableType.COOLDOWN_TICKS;
        if (consumables.use(player, run, type, now)) {
            // The lantern may have been moved by a revive; take from wherever the stack is now.
            if (ConsumableType.of(player.getInventory().getItemInMainHand()) == type) {
                takeOne(player, EquipmentSlot.HAND);
            } else {
                items.take(player, type.id);
            }
            player.setCooldown(ConsumableType.COOLDOWN_GROUP, ConsumableType.COOLDOWN_TICKS);
        }
    }

    /** A drink is finished: the plugin applies the effect and takes the item, so no bottle or bucket is left. */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onConsume(PlayerItemConsumeEvent event) {
        ConsumableType type = ConsumableType.of(event.getItem());
        if (type == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        PlayerState state = api.state(player);
        if (type.use != ConsumableType.Use.DRINK || state == null || api.isDown(player)) {
            return;
        }
        TreasurePlayer profile = profile(player);
        int now = Bukkit.getCurrentTick();
        if (now < profile.nextUse || ConsumableType.of(player.getInventory().getItem(event.getHand())) != type) {
            return;
        }
        profile.nextUse = now + ConsumableType.COOLDOWN_TICKS;
        consumables.drink(player, state, profile, type, now);
        takeOne(player, event.getHand());
        player.setCooldown(ConsumableType.COOLDOWN_GROUP, ConsumableType.COOLDOWN_TICKS);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onProjectileHit(ProjectileHitEvent event) {
        consumables.hit(event);
    }

    /** A right click on a pedestal's click box. */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!rooms.isPedestal(event.getRightClicked())) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND
                && (Services.powerUps == null || !Services.powerUps.choosing(event.getPlayer()))) {
            rooms.click(event.getPlayer(), event.getRightClicked());
        }
    }

    /**
     * The swap-hands key uses the relic in the off hand, except for players with the mod: their client says what
     * the relic is to do ({@link RelicSkills}). The core cancels the swap itself.
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        RelicType type = RelicUse.held(player);
        if (type == null) {
            return;
        }
        DungeonRun run = api.run(player);
        PlayerState state = api.state(player);
        if (run == null || state == null) {
            return;
        }
        event.setCancelled(true);
        if (!api.isDown(player) && !ModLink.has(player)) {
            relics.activate(player, run, profile(player), type, Bukkit.getCurrentTick());
        }
    }

    /** A weapon hit on a mob that a 멈춘 시계 has stopped is kept until time goes on, after the damage is final. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStoppedHit(EntityDamageByEntityEvent event) {
        Entity direct = event.getDamager();
        Entity source = direct instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter
                ? shooter : direct;
        if (api.pluginDamage() || !(source instanceof Player attacker) || !(event.getEntity() instanceof LivingEntity mob)
                || !skills.keepHit(attacker, mob, event.getDamage())) {
            return;
        }
        event.setCancelled(true);
        // It would bounce off and lie there; a trident still has to fly back.
        if (direct instanceof AbstractArrow && !(direct instanceof Trident)) {
            direct.remove();
        }
    }

    /** 정화 우유 keeps new harmful effects off for a few seconds. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPotionEffect(EntityPotionEffectEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        PotionEffect effect = event.getNewEffect();
        TreasurePlayer profile = players.get(player.getUniqueId());
        if (profile != null && effect != null && Bukkit.getCurrentTick() < profile.purifyUntil
                && effect.getType().getEffectCategory() == PotionEffectType.Category.HARMFUL) {
            event.setCancelled(true);
        }
    }

    /** Mobs in a player's smoke cannot pick that player; allied wolves never pick a player. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        LivingEntity target = event.getTarget();
        if (!(target instanceof Player)) {
            return;
        }
        if (isAlly(event.getEntity()) || consumables.blinded(event.getEntity(), target, Bukkit.getCurrentTick())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPuppetDamage(EntityDamageEvent event) {
        if (skills.isPuppet(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** Allied wolves and players do not hurt each other. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAllyDamage(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            damager = shooter;
        }
        Entity victim = event.getEntity();
        if ((isAlly(victim) && (damager instanceof Player || isAlly(damager))) || (victim instanceof Player && isAlly(damager))) {
            event.setCancelled(true);
        }
    }

    private static boolean isAlly(Entity entity) {
        return entity.getPersistentDataContainer().has(DungeonKeys.ALLY);
    }
}
