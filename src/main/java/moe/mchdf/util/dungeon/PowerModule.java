package moe.mchdf.util.dungeon;

import io.papermc.paper.event.player.PlayerArmSwingEvent;
import moe.mchdf.util.dungeon.Stats.Stat;
import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The power-ups of a dungeon entry: who holds what, the offers and the stage a pick is made on
 * ({@link PowerStage}), and the wiring of the effects into the core's hooks. Flat and percentage changes go into {@link PlayerState#stats} under sources
 * starting with {@code power:}; the fight effects are in {@link PowerEffects}, the texts in {@link PowerDisplay}.
 */
final class PowerModule implements DungeonModule, Listener, Services.PowerUps {

    /** Whether a new run (회차) starts with a 귀함-or-better pick. */
    static final boolean RUN_BONUS_PICK = true;
    /** The new run's pick: this many options, this many taken (it stands for the new floor's pick too). */
    static final int RUN_BONUS_OPTIONS = 4;
    static final int RUN_BONUS_PICKS = 2;
    /** Whether every new floor after the entry's first starts with a pick of the current zone. */
    static final boolean FLOOR_BONUS_PICK = true;
    private static final int RUN_BONUS_DELAY_TICKS = 40;
    /** The reroll costs this much silver × 1.15^(D-1). */
    static final double REROLL_BASE = 30;
    /** Power-ups together never add more than this much max health. */
    static final double MAX_HEALTH_BONUS_CAP = 10;
    private static final int COMBO_BAR_DELAY_TICKS = 60;

    static final String SOURCE_MAX_HEALTH = "power:max_health";
    static final String SOURCE_WAR_CRY_AURA = "power:war_cry_aura";

    private final DungeonApi api;
    private final PowerEffects effects;
    private final PowerDisplay display;
    private final Map<UUID, PowerState> states = new HashMap<>();
    /** The pick each player is in the middle of. */
    private final Map<UUID, PowerStage> stages = new HashMap<>();
    /** Entries whose next floor is the first of a new run. */
    private final Set<DungeonRun> runBonusDue = new HashSet<>();
    /** Bonus picks left behind unfinished, by the click box of their pedestal. */
    private final Map<UUID, BonusPedestal> pedestals = new HashMap<>();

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

    /** A heal of this module. */
    double heal(Player player, PowerState ps, double amount) {
        return amount <= 0 ? 0 : api.heal(player, amount);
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
        stats.set(PowerType.QUICK_HANDS.source(), Stat.MELEE_ATTACK_SPEED,
                PowerType.QUICK_ATTACK_SPEED * ps.count(PowerType.QUICK_HANDS));
        stats.set(PowerType.LONG_REACH.source(), Stat.REACH, PowerType.REACH_BLOCKS * ps.count(PowerType.LONG_REACH));
        stats.set(PowerType.OVERCHARGE.source(), Stat.OVERCHARGE,
                PowerType.OVERCHARGE_DAMAGE * ps.count(PowerType.OVERCHARGE));
        stats.set(PowerType.SONIC_REACH.source(), Stat.RESONANCE_RANGE,
                PowerType.SONIC_REACH_BLOCKS * ps.count(PowerType.SONIC_REACH));
        stats.set(PowerType.BLOOD_PACT.source(), Stat.DAMAGE, ps.has(PowerType.BLOOD_PACT) ? PowerType.PACT_DAMAGE : 0);
        stats.set(PowerType.GLASS_CANNON.source(), Stat.DAMAGE, ps.has(PowerType.GLASS_CANNON) ? PowerType.GLASS_DAMAGE : 0);
        stats.set(PowerType.GLASS_CANNON.source(), Stat.TAKEN_MULT, ps.has(PowerType.GLASS_CANNON) ? PowerType.GLASS_TAKEN : 1);
        stats.set(PowerType.GREED.source(), Stat.SILVER, ps.has(PowerType.GREED) ? PowerType.GREED_SILVER : 0);
        stats.set(PowerType.GREED.source(), Stat.POTION_HEAL, ps.has(PowerType.GREED) ? PowerType.GREED_HEAL : 1);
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

    /**
     * Adds one stack and applies it (stats, combos, the heal of 단단한 피부), without any feedback. Returns the
     * combos this stack switched on, or null if the power-up is maxed or the player is not in an entry.
     */
    private @Nullable EnumSet<PowerCombo> add(Player player, PowerType type) {
        DungeonRun run = api.run(player);
        PlayerState state = api.state(player);
        PowerState ps = state(player);
        if (run == null || state == null || ps == null || ps.count(type) >= type.max) {
            return null;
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
        return fresh;
    }

    /** Tells the record site about one stack just added; origin is the pick's key or "shop". */
    private static void recordTaken(Player player, PowerType type, String origin, PowerState ps) {
        Services.Records records = Services.records;
        if (records != null) {
            records.powerTaken(player, type.id, origin,
                    ps.combos.stream().map(combo -> combo.name().toLowerCase(Locale.ROOT)).toList());
        }
    }

    /** Adds one stack with everything that follows at once: stats, combos, feedback, the indicator. False if maxed. */
    private boolean give(Player player, PowerType type) {
        EnumSet<PowerCombo> fresh = add(player, type);
        DungeonRun run = api.run(player);
        PowerState ps = state(player);
        if (fresh == null || run == null || ps == null) {
            return false;
        }
        // The only way in without a pick is the shop (and the practice room, which is never recorded).
        recordTaken(player, type, "shop", ps);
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
    public void openPick(Player player, Services.PickSpec spec, @Nullable Location site) {
        DungeonRun run = api.run(player);
        PowerState ps = state(player);
        if (run == null || ps == null) {
            return;
        }
        if (api.isDown(player)) {
            api.error(player, "쓰러져 있는 동안에는 고를 수 없어요.");
            return;
        }
        if (stages.containsKey(player.getUniqueId())) {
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
        Room room = api.room(player);
        List<Block> lamps = room == null || room.origin == null ? List.of()
                : PowerStageFx.lamps(room.origin, Room.SIZE, Room.HEIGHT, Room.SIZE);
        PowerStageFrame frame = site == null ? PowerStageFrame.ahead(player) : PowerStageFrame.of(site, player);
        PowerState.Pick staged = pick;
        Location where = site == null ? null : site.clone();
        stages.put(player.getUniqueId(), new PowerStage(api.plugin(), player, frame, lamps, offer(run, player, ps, pick),
                new StageGame(run, ps, pick), stage -> stageClosed(stage, ps, staged, where)));
    }

    @Override
    public boolean choosing(Player player) {
        return stages.containsKey(player.getUniqueId());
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

        @Override
        public Wire.Supply supply(Player player) {
            return module.display.supply(player, type);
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
    public List<String> powerIds() {
        List<String> ids = new ArrayList<>();
        for (PowerType type : PowerType.values()) {
            ids.add(type.id);
        }
        return ids;
    }

    @Override
    public ItemStack powerIcon(Player player, String id) {
        PowerType type = byId(id);
        return type == null ? new ItemStack(org.bukkit.Material.BARRIER)
                : display.optionIcon(player, type, "클릭: +1 · Shift+클릭: 최대까지");
    }

    @Override
    public boolean grant(Player player, String id) {
        PowerType type = byId(id);
        return type != null && give(player, type);
    }

    @Override
    public void clear(Player player) {
        DungeonRun run = api.run(player);
        PlayerState state = api.state(player);
        PowerState ps = state(player);
        if (run == null || state == null || ps == null) {
            return;
        }
        effects.removeShield(player, ps);
        ps.counts.clear();
        ps.combos = EnumSet.noneOf(PowerCombo.class);
        ps.berserkLevel = 0;
        state.stats.clearPrefix("power:");
        applyStats(run, player, ps, state);
        if (player.getHealth() > api.maxHealth(player)) {
            player.setHealth(api.maxHealth(player));
        }
        api.refreshIndicator(player);
    }

    private static @Nullable PowerType byId(String id) {
        for (PowerType type : PowerType.values()) {
            if (type.id.equals(id)) {
                return type;
            }
        }
        return null;
    }

    // ---- bonus pedestals --------------------------------------------------------------------------------

    /**
     * Leaves an unfinished bonus as a pedestal where its stage stood, so it can be opened again with a right
     * click. When that room is gone with the floor (the party moved on), the bonus is gone too.
     */
    private void leaveBonus(Player player, PowerState ps, Services.PickSpec spec, Location origin) {
        DungeonRun run = api.run(player);
        if (run == null || state(player) != ps || ps.picked.contains(spec.key()) || hasPedestal(player, spec.key())) {
            return;
        }
        Room room = roomAt(run, origin);
        if (room == null) {
            api.info(player, "지난 층에서 고르지 않은 보너스는 사라졌어요.");
            return;
        }
        spawnPedestal(player, spec, room, origin);
        api.info(player, "보너스를 고르지 않고 떠났어요. 그 자리의 빛나는 별을 우클릭하면 다시 고를 수 있어요.");
    }

    private void reopenBonus(Player player, BonusPedestal pedestal) {
        PowerState ps = state(player);
        if (ps == null || ps.picked.contains(pedestal.spec().key())) {
            removePedestal(pedestal);
            return;
        }
        openPick(player, pedestal.spec(), pedestal.floor());
        // The stage takes the pedestal's place; it comes back if the stage closes without a pick again.
        if (stages.containsKey(player.getUniqueId())) {
            removePedestal(pedestal);
        }
    }

    private void spawnPedestal(Player player, Services.PickSpec spec, Room room, Location floor) {
        BonusPedestal pedestal = BonusPedestal.spawn(api, player, spec, room, floor);
        pedestals.put(pedestal.hit().getUniqueId(), pedestal);
    }

    private boolean hasPedestal(Player player, String key) {
        for (BonusPedestal pedestal : pedestals.values()) {
            if (pedestal.owner().equals(player.getUniqueId()) && pedestal.spec().key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    private void removePedestal(BonusPedestal pedestal) {
        pedestals.remove(pedestal.hit().getUniqueId());
        pedestal.remove();
    }

    private void removePedestals(UUID owner) {
        for (BonusPedestal pedestal : List.copyOf(pedestals.values())) {
            if (pedestal.owner().equals(owner)) {
                removePedestal(pedestal);
            }
        }
    }

    private static @Nullable Room roomAt(DungeonRun run, Location at) {
        for (Room room : run.rooms) {
            if (room.contains(at)) {
                return room;
            }
        }
        return null;
    }

    @Override
    public void showList(Player player) {
        display.showList(player);
    }

    // ---- the pick stage ---------------------------------------------------------------------------------

    private int rerollCost(DungeonRun run) {
        return Depth.silver(REROLL_BASE, run.depth);
    }

    /** The same options for the same player, key and roll, whenever they are asked for. */
    private static Random seeded(DungeonRun run, Player player, String key, int roll) {
        UUID id = player.getUniqueId();
        return new Random(run.seed ^ (key.hashCode() * 0x9E3779B97F4A7C15L) ^ id.getMostSignificantBits()
                ^ Long.rotateLeft(id.getLeastSignificantBits(), 17) ^ (roll * 0xD1B54A32D192ED03L));
    }

    /** What the stage shows of a pick: the options not taken yet, each in its place. */
    private PowerStageOffer offer(DungeonRun run, Player player, PowerState ps, PowerState.Pick pick) {
        List<PowerStageOffer.Candidate> candidates = new ArrayList<>();
        for (int index = 0; index < pick.options.size(); index++) {
            PowerType type = pick.options.get(index);
            if (type == null) {
                continue;
            }
            ItemStack icon = new ItemStack(type.icon());
            if (type.rarity == PowerType.Rarity.MYSTIC) {
                icon.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
            }
            candidates.add(new PowerStageOffer.Candidate(index, type.label, PowerStageLook.of(type.rarity), icon,
                    PowerStageCard.of(ps, type)));
        }
        return new PowerStageOffer(candidates, pick.options.size(), pick.spec.reroll() && !pick.rerolled,
                rerollCost(run), api.silver(player), pick.revealed);
    }

    /** What a {@link PowerStage} asks of the game for one pick. */
    private final class StageGame implements PowerStageOffer.Game {
        private final DungeonRun run;
        private final PowerState ps;
        private final PowerState.Pick pick;
        /** What the player took last, for the party's chat line. */
        private @Nullable PowerType taken;

        StageGame(DungeonRun run, PowerState ps, PowerState.Pick pick) {
            this.run = run;
            this.ps = ps;
            this.pick = pick;
        }

        @Override
        public PowerStageOffer.@Nullable PickResult pick(Player player, PowerStageOffer.Candidate candidate) {
            int index = candidate.index();
            PowerType type = index < pick.options.size() ? pick.options.get(index) : null;
            if (type == null || state(player) != ps || api.isDown(player)) {
                return null;
            }
            if (ps.count(type) >= type.max) {
                api.error(player, type.label + PowerDisplay.objectParticle(type.label) + " 이미 최대로 가지고 있어요.");
                return null;
            }
            EnumSet<PowerCombo> fresh = add(player, type);
            if (fresh == null) {
                return null;
            }
            recordTaken(player, type, pick.spec.key(), ps);
            taken = type;
            pick.options.set(index, null);
            pick.picksLeft--;
            if (pick.picksLeft <= 0 || !pick.hasOptions()) {
                String key = pick.spec.key();
                ps.picked.add(key);
                ps.offers.remove(key);
                Runnable done = pick.spec.onDone();
                if (done != null) {
                    done.run();
                }
            }
            PowerStageOffer.Combo combo = null;
            for (PowerCombo first : fresh) {
                combo = new PowerStageOffer.Combo(first.label, first.text);
                break;
            }
            return new PowerStageOffer.PickResult(display.pickedBar(ps, type), combo);
        }

        @Override
        public @Nullable PowerStageOffer reroll(Player player) {
            if (!pick.spec.reroll() || pick.rerolled || state(player) != ps) {
                return null;
            }
            int cost = rerollCost(run);
            if (!api.spendSilver(player, cost)) {
                player.sendActionBar(PowerDisplay.line("은화가 모자라요 (" + api.silver(player) + "/" + cost + ")",
                        NamedTextColor.RED));
                return null;
            }
            pick.rerolled = true;
            pick.revealed = false;
            int open = 0;
            for (PowerType option : pick.options) {
                if (option != null) {
                    open++;
                }
            }
            List<PowerType> rolled = PowerRoller.rollOptions(seeded(run, player, pick.spec.key(), 1), ps, family(player),
                    partyActive(run), pick.zone, open, pick.spec.minRarity(), pick.spec.highSlot(), pick.spec.allowTrade());
            pick.options.clear();
            pick.options.addAll(rolled);
            if (!pick.hasOptions()) {
                api.info(player, "지금은 더 고를 수 있는 파워업이 없어요.");
            }
            return offer(run, player, ps, pick);
        }

        @Override
        public void revealed() {
            pick.revealed = true;
        }

        @Override
        public void refreshHotbar(Player player) {
            if (state(player) == ps) {
                api.refreshIndicator(player);
            }
        }

        @Override
        public void announce(Player player, PowerStageOffer.Candidate candidate) {
            if (taken != null) {
                display.announce(run, player, taken);
            }
        }
    }

    /** A stage is over. When it gave one of several picks, the rest is staged again on the next tick. */
    private void stageClosed(PowerStage stage, PowerState ps, PowerState.Pick pick, @Nullable Location site) {
        Player player = stage.player();
        stages.remove(player.getUniqueId(), stage);
        if (pick.picksLeft <= 0 || !pick.hasOptions() || !api.plugin().isEnabled()) {
            return;
        }
        if (!stage.finished()) {
            // A bonus walked away from (or cut short) stays where it was offered, to be picked up again.
            if (BonusPedestal.isBonus(pick.spec.key())) {
                leaveBonus(player, ps, pick.spec, stage.origin());
            }
            return;
        }
        Bukkit.getScheduler().runTask(api.plugin(), () -> {
            if (player.isOnline() && state(player) == ps && ps.offers.get(pick.spec.key()) == pick) {
                openPick(player, pick.spec, site);
            }

        });
    }

    private void closeStage(Player player) {
        PowerStage stage = stages.get(player.getUniqueId());
        if (stage != null) {
            stage.close();
        }
    }

    /**
     * While a pick is staged every right click of the player is the stage's, and nothing else happens: no bow
     * is drawn, no potion drunk, nothing in the room is used. Air clicks arrive cancelled, so this does not
     * ignore cancelled events.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onStageClick(PlayerInteractEvent event) {
        PowerStage stage = stages.get(event.getPlayer().getUniqueId());
        if (stage == null || !event.getAction().isRightClick()) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            stage.click();
        }
    }

    /** The click boxes of the stage, and whatever else of the room the player's click lands on meanwhile. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onStageEntityClick(PlayerInteractEntityEvent event) {
        PowerStage stage = stages.get(event.getPlayer().getUniqueId());
        if (stage == null) {
            BonusPedestal pedestal = pedestals.get(event.getRightClicked().getUniqueId());
            if (pedestal != null) {
                event.setCancelled(true);
                if (event.getHand() == EquipmentSlot.HAND && pedestal.owner().equals(event.getPlayer().getUniqueId())) {
                    reopenBonus(event.getPlayer(), pedestal);
                }
            }
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            stage.click();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        closeStage(event.getPlayer());
    }

    @Override
    public void gear(DungeonRun run, Player player, PlayerState state, GearSheet sheet) {
        display.gear(player, run, sheet);
    }

    // ---- lifecycle --------------------------------------------------------------------------------------

    @Override
    public void onEnter(DungeonRun run, Player player, PlayerState state) {
        states.put(player.getUniqueId(), new PowerState());
        effects.removeShield(player, null);
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        closeStage(player);
        removePedestals(player.getUniqueId());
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
        for (BonusPedestal pedestal : List.copyOf(pedestals.values())) {
            Player owner = Bukkit.getPlayer(pedestal.owner());
            if (owner != null && api.run(owner) == run && !run.rooms.contains(pedestal.room())) {
                // A bonus not picked on its own floor is gone.
                removePedestal(pedestal);
                api.info(owner, "지난 층에서 고르지 않은 보너스는 사라졌어요.");
            }
        }
        // Every floor after the first gives a pick; the first floor of a new run gives two of four, 귀함 or better.
        boolean newRun = RUN_BONUS_PICK && runBonusDue.remove(run);
        if (!newRun && (!FLOOR_BONUS_PICK || run.depth <= 1)) {
            return;
        }
        Services.PickSpec spec = newRun
                ? new Services.PickSpec("power:run:" + run.run, RUN_BONUS_OPTIONS, RUN_BONUS_PICKS, 0, 1, false, false, false, null)
                : new Services.PickSpec("power:floor:" + run.depth, 3, 1, 0, 0, false, false, false, null);
        String text = newRun
                ? run.run + "회차 보너스: 귀함 이상 파워업 " + RUN_BONUS_OPTIONS + "개 중 " + RUN_BONUS_PICKS + "개를 골라요."
                : "새 층 보너스: 파워업 하나를 골라요.";
        for (Player player : api.alive(run)) {
            Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
                if (player.isOnline() && api.run(player) == run && !api.isDown(player)) {
                    // A stage left over from the floor before would make the bonus quietly skip.
                    closeStage(player);
                    api.info(player, text);
                    openPick(player, spec);
                }
            }, RUN_BONUS_DELAY_TICKS);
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
        List.copyOf(stages.values()).forEach(PowerStage::close);
        stages.clear();
        for (UUID id : states.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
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
        closeStage(player);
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
            effects.shoot(player, run, ps, arrow);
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
