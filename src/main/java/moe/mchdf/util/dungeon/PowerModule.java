package moe.mchdf.util.dungeon;

import io.papermc.paper.event.player.PlayerArmSwingEvent;
import moe.mchdf.util.dungeon.Stats.Stat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The power-ups of a dungeon entry: who holds what, the offers and the pick window, and the wiring of the
 * effects into the core's hooks. Flat and percentage changes go into {@link PlayerState#stats} under sources
 * starting with {@code power:}; the fight effects are in {@link PowerEffects}, the texts in {@link PowerDisplay}.
 */
final class PowerModule implements DungeonModule, Listener, Services.PowerUps {

    /** Whether a new run (회차) starts with a 귀함-or-better pick. Off by decision; the path is kept. */
    static final boolean RUN_BONUS_PICK = false;
    private static final int RUN_BONUS_DELAY_TICKS = 40;
    /** The reroll costs this much silver × 1.15^(D-1). */
    static final double REROLL_BASE = 30;
    /** Power-ups together never add more than this much max health. */
    static final double MAX_HEALTH_BONUS_CAP = 10;
    private static final int COMBO_BAR_DELAY_TICKS = 60;

    private static final String SOURCE_MAX_HEALTH = "power:max_health";
    private static final String SOURCE_WAR_CRY_AURA = "power:war_cry_aura";

    private final DungeonApi api;
    private final PowerEffects effects;
    private final PowerDisplay display;
    private final Map<UUID, PowerState> states = new HashMap<>();
    /** Entries whose next floor is the first of a new run. */
    private final Set<DungeonRun> runBonusDue = new HashSet<>();

    PowerModule(DungeonApi api) {
        this.api = api;
        this.effects = new PowerEffects(this, api);
        this.display = new PowerDisplay(this, api);
        Services.powerUps = this;
    }

    // ---- what the other classes of the module ask -------------------------------------------------

    /** The player's power-up record, or null outside the dungeon. */
    @Nullable PowerState state(Player player) {
        return states.get(player.getUniqueId());
    }

    /** The record of a player who is in an entry and on their feet, or null. */
    private @Nullable PowerState fighter(Player player) {
        PowerState ps = states.get(player.getUniqueId());
        return ps == null || api.run(player) == null || api.isDown(player) ? null : ps;
    }

    /** The current weapon's family, or an empty string when it is not known. */
    String family(Player player) {
        if (Services.weapons == null) {
            return "";
        }
        String family = Services.weapons.family(player);
        return family == null ? "" : family;
    }

    /** Whether party-only power-ups are on: two or more players on their feet. */
    boolean partyActive(DungeonRun run) {
        return api.alive(run).size() >= 2;
    }

    /** What the power-ups change of max health, after the cap. */
    static double healthBonus(PowerState ps) {
        return Math.min(MAX_HEALTH_BONUS_CAP, PowerType.SKIN_HEALTH * ps.count(PowerType.THICK_SKIN)
                + (ps.has(PowerType.BLOOD_PACT) ? PowerType.PACT_HEALTH : 0)
                + (ps.has(PowerType.SLOW_HEART) ? PowerType.HEART_HEALTH : 0));
    }

    /** A heal of this module: 탐욕의 대가 halves potions, not these. */
    double heal(Player player, PowerState ps, double amount) {
        if (amount <= 0) {
            return 0;
        }
        return api.heal(player, ps.has(PowerType.GREED) ? amount / PowerType.GREED_HEAL : amount);
    }

    /** A heal from lifesteal or soul harvest: together at most {@link PowerEffects#HEAL_PER_SECOND} a second. */
    void limitedHeal(Player player, PowerState ps, double amount) {
        int now = Bukkit.getCurrentTick();
        if (now - ps.healWindowStart >= 20 || now < ps.healWindowStart) {
            ps.healWindowStart = now;
            ps.healWindowUsed = 0;
        }
        double give = Math.min(amount, PowerEffects.HEAL_PER_SECOND - ps.healWindowUsed);
        if (give > 0) {
            ps.healWindowUsed += give;
            heal(player, ps, give);
        }
    }

    // ---- stats ------------------------------------------------------------------------------------

    /** Writes everything the held power-ups change permanently into the player's stats. */
    private void applyStats(DungeonRun run, Player player, PowerState ps, PlayerState state) {
        Stats stats = state.stats;
        stats.set(PowerType.SHARP_BLADE.source(), Stat.DAMAGE, PowerType.BLADE_DAMAGE * ps.count(PowerType.SHARP_BLADE));
        stats.set(PowerType.IRON_CLAD.source(), Stat.TAKEN_REDUCTION,
                PowerType.IRON_REDUCTION * ps.count(PowerType.IRON_CLAD));
        stats.set(PowerType.LIGHT_FOOT.source(), Stat.SPEED, PowerType.FOOT_SPEED * ps.count(PowerType.LIGHT_FOOT));
        stats.set(PowerType.BLOOD_PACT.source(), Stat.DAMAGE, ps.has(PowerType.BLOOD_PACT) ? PowerType.PACT_DAMAGE : 0);
        stats.set(PowerType.GLASS_CANNON.source(), Stat.DAMAGE, ps.has(PowerType.GLASS_CANNON) ? PowerType.GLASS_DAMAGE : 0);
        stats.set(PowerType.GLASS_CANNON.source(), Stat.TAKEN_MULT, ps.has(PowerType.GLASS_CANNON) ? PowerType.GLASS_TAKEN : 1);
        stats.set(PowerType.GREED.source(), Stat.SILVER, ps.has(PowerType.GREED) ? PowerType.GREED_SILVER : 0);
        stats.set(PowerType.GREED.source(), Stat.HEAL, ps.has(PowerType.GREED) ? PowerType.GREED_HEAL : 1);
        stats.set(PowerType.SLOW_HEART.source(), Stat.SPEED, ps.has(PowerType.SLOW_HEART) ? PowerType.HEART_SPEED : 0);
        stats.set(SOURCE_MAX_HEALTH, Stat.MAX_HEALTH, healthBonus(ps));
        updateConditional(run, player, ps, state, partyActive(run));
        api.refreshStats(player);
    }

    /**
     * The shares that come and go: the guardian's reduction with the party, 광전사 with the player's health.
     * Also rebuilds the indicator when a power-up switched on or off (the party, the weapon).
     */
    private void updateConditional(DungeonRun run, Player player, PowerState ps, PlayerState state, boolean party) {
        state.stats.set(PowerType.GUARDIAN_BOND.source(), Stat.TAKEN_REDUCTION,
                party && ps.has(PowerType.GUARDIAN_BOND) ? PowerType.BOND_REDUCTION : 0);
        int level = 0;
        if (ps.has(PowerType.BERSERK) && player.getHealth() <= api.maxHealth(player) / 2) {
            level = ps.combos.contains(PowerCombo.CLIFF_EDGE) && Bukkit.getCurrentTick() < ps.edgeUntil ? 2 : 1;
        }
        if (level != ps.berserkLevel) {
            ps.berserkLevel = level;
            state.stats.set(PowerType.BERSERK.source(), Stat.DAMAGE, PowerType.BERSERK_DAMAGE * level);
            state.stats.set(PowerType.BERSERK.source(), Stat.ATTACK_SPEED, PowerType.BERSERK_ATTACK_SPEED * level);
            api.refreshStats(player);
        }
        String family = family(player);
        if (party != ps.partyActive || !family.equals(ps.family)) {
            ps.partyActive = party;
            ps.family = family;
            if (ps.total() > 0) {
                api.refreshIndicator(player);
            }
        }
    }

    // ---- giving -------------------------------------------------------------------------------------

    /** Adds one stack with everything that follows: stats, combos, feedback, the indicator. False if maxed. */
    private boolean give(Player player, PowerType type) {
        DungeonRun run = api.run(player);
        PlayerState state = api.state(player);
        PowerState ps = state(player);
        if (run == null || state == null || ps == null || ps.count(type) >= type.max) {
            return false;
        }
        double healthBefore = healthBonus(ps);
        ps.counts.merge(type, 1, Integer::sum);
        EnumSet<PowerCombo> combos = PowerCombo.of(ps::count);
        EnumSet<PowerCombo> fresh = EnumSet.copyOf(combos);
        fresh.removeAll(ps.combos);
        ps.combos = combos;
        applyStats(run, player, ps, state);
        if (type == PowerType.THICK_SKIN) {
            heal(player, ps, healthBonus(ps) - healthBefore);
        }
        display.picked(run, player, ps, type);
        if (!fresh.isEmpty()) {
            // After the pick's own action bar has had its time.
            Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
                if (player.isOnline() && state(player) == ps) {
                    for (PowerCombo combo : fresh) {
                        if (ps.combos.contains(combo)) {
                            display.comboCompleted(player, combo);
                        }
                    }
                }
            }, COMBO_BAR_DELAY_TICKS);
        }
        api.refreshIndicator(player);
        return true;
    }

    // ---- Services.PowerUps ------------------------------------------------------------------------------

    @Override
    public void openPick(Player player, Services.PickSpec spec) {
        DungeonRun run = api.run(player);
        PowerState ps = state(player);
        if (run == null || ps == null) {
            return;
        }
        if (api.isDown(player)) {
            api.error(player, "쓰러져 있는 동안에는 고를 수 없어요.");
            return;
        }
        if (ps.picked.contains(spec.key())) {
            api.error(player, "여기서는 이미 골랐어요.");
            return;
        }
        PowerState.Pick pick = ps.offers.get(spec.key());
        if (pick == null) {
            Depth.Zone zone = Depth.zone(run.depth);
            for (int i = 0; i < spec.zoneShift(); i++) {
                zone = zone.deeper();
            }
            pick = new PowerState.Pick(spec, zone);
            pick.options.addAll(PowerRoller.rollOptions(seeded(run, player, spec.key(), 0), ps, family(player),
                    partyActive(run), zone, spec.options(), spec.minRarity(), spec.highSlot(), spec.allowTrade()));
            ps.offers.put(spec.key(), pick);
        }
        pick.spec = spec;
        if (!pick.hasOptions()) {
            api.info(player, "지금은 더 고를 수 있는 파워업이 없어요.");
            return;
        }
        PowerMenu menu = new PowerMenu(player, spec.key(), pick.picksLeft);
        menu.render(display, player, pick, run.depth, rerollCost(run), api.silver(player));
        player.openInventory(menu.getInventory());
    }

    @Override
    public boolean picked(Player player, String key) {
        PowerState ps = state(player);
        return ps != null && ps.picked.contains(key);
    }

    /** A power-up as the shop sells it. */
    private record Offer(PowerModule module, PowerType type) implements Services.PowerOffer {
        @Override
        public ItemStack icon(Player player) {
            return module.display.optionIcon(player, type, null);
        }

        @Override
        public String name() {
            return type.label;
        }

        @Override
        public int rarityStep() {
            return switch (type.rarity) {
                case COMMON -> 0;
                case RARE, TRADE -> 1;
                case MYSTIC -> 2;
            };
        }
    }

    @Override
    public Services.@Nullable PowerOffer rollOffer(Player player, Random random, int depth) {
        DungeonRun run = api.run(player);
        PowerState ps = state(player);
        if (run == null || ps == null) {
            return null;
        }
        PowerType type = PowerRoller.rollOne(random, ps, family(player), partyActive(run), Depth.zone(depth));
        return type == null ? null : new Offer(this, type);
    }

    @Override
    public boolean grant(Player player, Services.PowerOffer offer) {
        return offer instanceof Offer(PowerModule ignored, PowerType type) && give(player, type);
    }

    @Override
    public ItemStack indicator(Player player) {
        return display.indicator(player);
    }

    @Override
    public void showList(Player player) {
        display.showList(player);
    }

    // ---- the pick window --------------------------------------------------------------------------------

    private int rerollCost(DungeonRun run) {
        return Depth.silver(REROLL_BASE, run.depth);
    }

    /** The same options for the same player, key and roll, whenever they are asked for. */
    private static Random seeded(DungeonRun run, Player player, String key, int roll) {
        UUID id = player.getUniqueId();
        return new Random(run.seed ^ (key.hashCode() * 0x9E3779B97F4A7C15L) ^ id.getMostSignificantBits()
                ^ Long.rotateLeft(id.getLeastSignificantBits(), 17) ^ (roll * 0xD1B54A32D192ED03L));
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof PowerMenu menu)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }
        DungeonRun run = api.run(player);
        PowerState ps = state(player);
        PowerState.Pick pick = ps == null ? null : ps.offers.get(menu.key);
        if (run == null || pick == null || !player.getUniqueId().equals(menu.owner) || api.isDown(player)) {
            closeLater(player);
            return;
        }
        int slot = event.getSlot();
        if (slot == PowerMenu.CLOSE_SLOT) {
            closeLater(player);
        } else if (slot == PowerMenu.REROLL_SLOT) {
            reroll(run, player, ps, pick, menu);
        } else {
            int index = menu.optionAt(slot);
            if (index >= 0 && index < pick.options.size()) {
                choose(run, player, ps, pick, menu, index);
            }
        }
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof PowerMenu) {
            event.setCancelled(true);
        }
    }

    private void choose(DungeonRun run, Player player, PowerState ps, PowerState.Pick pick, PowerMenu menu, int index) {
        PowerType type = pick.options.get(index);
        if (type == null) {
            return;
        }
        if (ps.count(type) >= type.max) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
            api.error(player, type.label + objectParticleOf(type) + " 이미 최대로 가지고 있어요.");
            return;
        }
        if (!give(player, type)) {
            return;
        }
        pick.options.set(index, null);
        pick.picksLeft--;
        if (pick.picksLeft > 0 && pick.hasOptions()) {
            menu.render(display, player, pick, run.depth, rerollCost(run), api.silver(player));
            return;
        }
        ps.picked.add(menu.key);
        ps.offers.remove(menu.key);
        closeLater(player);
        Runnable done = pick.spec.onDone();
        if (done != null) {
            done.run();
        }
    }

    private static String objectParticleOf(PowerType type) {
        return PowerDisplay.objectParticle(type.label);
    }

    private void reroll(DungeonRun run, Player player, PowerState ps, PowerState.Pick pick, PowerMenu menu) {
        if (!pick.spec.reroll() || pick.rerolled) {
            return;
        }
        int cost = rerollCost(run);
        if (!api.spendSilver(player, cost)) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
            api.error(player, "은화가 부족해요. 다시 굴리려면 " + cost + "은화가 필요해요.");
            return;
        }
        pick.rerolled = true;
        int open = 0;
        for (PowerType option : pick.options) {
            if (option != null) {
                open++;
            }
        }
        List<PowerType> rolled = PowerRoller.rollOptions(seeded(run, player, menu.key, 1), ps, family(player),
                partyActive(run), pick.zone, open, pick.spec.minRarity(), pick.spec.highSlot(), pick.spec.allowTrade());
        pick.options.clear();
        pick.options.addAll(rolled);
        player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.8f, 1.2f);
        if (!pick.hasOptions()) {
            closeLater(player);
            return;
        }
        menu.render(display, player, pick, run.depth, cost, api.silver(player));
    }

    /** Closes the player's pick window on the next tick (never inside the click that asked for it). */
    private void closeLater(Player player) {
        Bukkit.getScheduler().runTask(api.plugin(), () -> closeMenu(player));
    }

    private static void closeMenu(Player player) {
        if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() instanceof PowerMenu) {
            player.closeInventory();
        }
    }

    // ---- lifecycle --------------------------------------------------------------------------------------

    @Override
    public void onEnter(DungeonRun run, Player player, PlayerState state) {
        states.put(player.getUniqueId(), new PowerState());
        effects.removeShield(player, null);
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        closeMenu(player);
        effects.removeShield(player, null);
        state.stats.clearPrefix("power:");
        states.remove(player.getUniqueId());
    }

    @Override
    public void onRunEnd(DungeonRun run) {
        runBonusDue.remove(run);
    }

    @Override
    public void onRunStart(DungeonRun run) {
        if (RUN_BONUS_PICK && run.run > 1) {
            runBonusDue.add(run);
        }
    }

    @Override
    public void onFloorStart(DungeonRun run) {
        for (Player player : api.players(run)) {
            PowerState ps = state(player);
            if (ps == null) {
                continue;
            }
            boolean used = ps.secondWindUsed || ps.oathUsed;
            ps.secondWindUsed = false;
            ps.oathUsed = false;
            effects.removeShield(player, ps);
            if (used) {
                api.refreshIndicator(player);
            }
        }
        if (RUN_BONUS_PICK && runBonusDue.remove(run)) {
            String key = "power:run:" + run.run;
            for (Player player : api.alive(run)) {
                Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
                    if (player.isOnline() && api.run(player) == run && !api.isDown(player)) {
                        openPick(player, new Services.PickSpec(key, 3, 1, 0, 1, false, false, false, null));
                    }
                }, RUN_BONUS_DELAY_TICKS);
            }
        }
    }

    @Override
    public void tick(DungeonRun run, int now) {
        List<Player> alive = api.alive(run);
        boolean party = alive.size() >= 2;
        for (Player player : alive) {
            PowerState ps = state(player);
            PlayerState state = api.state(player);
            if (ps == null || state == null) {
                continue;
            }
            // 전투 함성: the strongest one in reach, the player's own included.
            double cry = 0;
            if (party) {
                for (Player other : alive) {
                    PowerState os = state(other);
                    if (os != null && os.has(PowerType.WAR_CRY) && other.getWorld().equals(player.getWorld())
                            && other.getLocation().distanceSquared(player.getLocation())
                            <= PowerType.WAR_CRY_RANGE * PowerType.WAR_CRY_RANGE) {
                        cry = Math.max(cry, PowerType.WAR_CRY_DAMAGE * os.count(PowerType.WAR_CRY));
                    }
                }
            }
            if (cry != ps.warCry) {
                ps.warCry = cry;
                state.stats.set(SOURCE_WAR_CRY_AURA, Stat.DAMAGE, cry);
            }
            updateConditional(run, player, ps, state, party);
        }
    }

    @Override
    public void shutdown() {
        effects.shutdown();
        for (UUID id : states.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                closeMenu(player);
                effects.removeShield(player, null);
            }
        }
        states.clear();
        runBonusDue.clear();
    }

    // ---- rooms ------------------------------------------------------------------------------------------

    @Override
    public void onFightStart(DungeonRun run, Room room, List<Player> players) {
        for (Player player : players) {
            PowerState ps = state(player);
            if (ps != null && ps.has(PowerType.SHIELD)) {
                effects.giveShield(player, ps);
            }
        }
    }

    @Override
    public void onRoomCleared(DungeonRun run, Room room, List<Player> players) {
        for (Player player : api.players(run)) {
            PowerState ps = state(player);
            if (ps != null && ps.shielded) {
                effects.removeShield(player, ps);
            }
        }
    }

    // ---- combat -----------------------------------------------------------------------------------------

    @Override
    public void onHit(Hit hit) {
        PowerState ps = state(hit.attacker);
        if (ps != null) {
            effects.onHit(hit, ps);
        }
    }

    @Override
    public void afterHit(Hit hit) {
        PowerState ps = state(hit.attacker);
        if (ps != null) {
            effects.afterHit(hit, ps);
        }
    }

    @Override
    public void onHurt(Hurt hurt) {
        effects.onHurt(hurt, state(hurt.victim));
    }

    @Override
    public boolean onLethal(DungeonRun run, Player player, PlayerState state) {
        return effects.onLethal(run, player, state(player));
    }

    @Override
    public void onKill(Kill kill) {
        PowerState ps = state(kill.killer());
        if (ps != null) {
            effects.onKill(kill, ps);
        }
    }

    @Override
    public void onDown(DungeonRun run, Player player, PlayerState state) {
        closeMenu(player);
        effects.removeShield(player, state(player));
    }

    // ---- events of the moves ----------------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) {
            return;
        }
        Player player = event.getPlayer();
        PowerState ps = fighter(player);
        DungeonRun run = api.run(player);
        if (ps != null && run != null) {
            effects.sneak(player, run, ps);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwing(PlayerArmSwingEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        PowerState ps = fighter(player);
        DungeonRun run = api.run(player);
        if (ps != null && run != null) {
            effects.swing(player, run, ps);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player) || !(event.getProjectile() instanceof AbstractArrow arrow)
                || arrow instanceof Trident) {
            return;
        }
        PowerState ps = fighter(player);
        DungeonRun run = api.run(player);
        if (ps != null && run != null) {
            effects.shoot(player, run, ps, arrow, arrow.isShotFromCrossbow());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTridentHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Trident trident) || !(trident.getShooter() instanceof Player player)) {
            return;
        }
        PowerState ps = fighter(player);
        DungeonRun run = api.run(player);
        if (ps != null && run != null) {
            Location at = event.getHitEntity() != null ? event.getHitEntity().getLocation() : trident.getLocation();
            effects.tridentHit(player, run, ps, at);
        }
    }
}
