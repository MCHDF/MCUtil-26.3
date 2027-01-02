package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The fate cards each player holds in their entry and what the cards do. Numbers go into
 * {@link PlayerState#stats} under {@code card:<id>}; the rest (heals, the one-time save, the berserker's
 * rage) is driven by the module hooks {@link SecretModule} passes on.
 */
final class FateCards {

    /** Ticks of invulnerability after 두 번째 숨 saved its player, so the same burst can't finish them. */
    private static final int BREATH_INVULNERABLE_TICKS = 20;
    /** The berserker's conditional damage, kept apart from the card's own source so it can come and go. */
    private static final String RAGE_SOURCE = FateCard.BERSERKER.source() + "_rage";

    /** One player's cards with the scale each was drawn at, in drawing order. */
    private static final class Hand {
        final Map<FateCard, Double> cards = new LinkedHashMap<>();
        boolean breathUsed;
        boolean raging;
    }

    /**
     * A card just drawn.
     *
     * @param consolation silver already paid with a bad card, 0 otherwise
     */
    record Drawn(FateCard card, double scale, int consolation) {
    }

    private final DungeonApi api;
    private final Map<UUID, Hand> hands = new HashMap<>();

    FateCards(DungeonApi api) {
        this.api = api;
    }

    /**
     * Rolls a card the player does not hold yet, applies it and pays the consolation of a bad one. Null when
     * the player is not in an entry or holds every card.
     */
    @Nullable Drawn draw(DungeonRun run, Player player) {
        PlayerState state = api.state(player);
        if (state == null) {
            return null;
        }
        Hand hand = hands.computeIfAbsent(player.getUniqueId(), id -> new Hand());
        Depth.Zone zone = Depth.zone(run.depth);
        FateCard card = roll(hand, zone, api.random());
        if (card == null) {
            return null;
        }
        double scale = FateCard.scale(zone);
        hand.cards.put(card, scale);
        apply(card, scale, state.stats);
        api.refreshStats(player);
        int consolation = 0;
        if (card.category == FateCard.Category.BAD) {
            consolation = Depth.price(FateCard.CONSOLATION, run.depth);
            api.addSilver(player, consolation);
        }
        api.refreshIndicator(player);
        return new Drawn(card, scale, consolation);
    }

    /** The category by the zone's chances among those with a card left, then any card left in it. */
    private static @Nullable FateCard roll(Hand hand, Depth.Zone zone, Random random) {
        Map<FateCard.Category, List<FateCard>> left = new LinkedHashMap<>();
        int total = 0;
        for (FateCard card : FateCard.values()) {
            if (!hand.cards.containsKey(card)) {
                if (!left.containsKey(card.category)) {
                    total += card.category.chance(zone);
                }
                left.computeIfAbsent(card.category, category -> new ArrayList<>()).add(card);
            }
        }
        if (left.isEmpty()) {
            return null;
        }
        int roll = random.nextInt(total);
        List<FateCard> pool = null;
        for (Map.Entry<FateCard.Category, List<FateCard>> entry : left.entrySet()) {
            pool = entry.getValue();
            roll -= entry.getKey().chance(zone);
            if (roll < 0) {
                break;
            }
        }
        return pool.get(random.nextInt(pool.size()));
    }

    private static void apply(FateCard card, double scale, Stats stats) {
        String source = card.source();
        double a = card.a * scale;
        double b = card.b * scale;
        switch (card) {
            case WIND_FOOT -> stats.set(source, Stats.Stat.SPEED, a);
            case SHARP_WILL -> stats.set(source, Stats.Stat.DAMAGE, a);
            case THICK_HIDE -> stats.set(source, Stats.Stat.TAKEN_REDUCTION, a);
            case SILVER_HAND -> stats.set(source, Stats.Stat.SILVER, a);
            case LUCKY_EYE -> stats.set(source, Stats.Stat.DROP_BONUS, a);
            case QUICK_HANDS -> stats.set(source, Stats.Stat.ATTACK_SPEED, a);
            case GLASS_BLADE -> {
                stats.set(source, Stats.Stat.DAMAGE, a);
                stats.set(source, Stats.Stat.TAKEN_MULT, 1 + b);
            }
            case GREEDY_HAND -> {
                stats.set(source, Stats.Stat.SILVER, a);
                stats.set(source, Stats.Stat.MAX_HEALTH, -b);
            }
            case BERSERKER -> stats.set(source, Stats.Stat.HEAL, 1 - b);
            case HEAVY_FOOT -> stats.set(source, Stats.Stat.SPEED, -a);
            case RUSTY_BLADE -> stats.set(source, Stats.Stat.DAMAGE, -a);
            // Driven by the hooks below.
            case BLOOD_THIRST, SECOND_BREATH, ROOM_SWEEPER -> {
            }
        }
    }

    private @Nullable Double scaleOf(Player player, FateCard card) {
        Hand hand = hands.get(player.getUniqueId());
        return hand == null ? null : hand.cards.get(card);
    }

    /** 빠른 손: daggers and the resonance cannon, which hit through an unseen arrow, hit harder. Thrown tridents do not. */
    void onHit(DungeonModule.Hit hit) {
        if (hit.projectile instanceof AbstractArrow && !(hit.projectile instanceof Trident)) {
            Double scale = scaleOf(hit.attacker, FateCard.QUICK_HANDS);
            if (scale != null) {
                hit.damage *= 1 + FateCard.QUICK_HANDS.b * scale;
            }
        }
    }

    /** 피의 갈증: a kill heals. Summons and copies give nothing. */
    void onKill(DungeonModule.Kill kill) {
        Double scale = scaleOf(kill.killer(), FateCard.BLOOD_THIRST);
        if (scale == null || api.isDown(kill.killer())
                || kill.mob().getPersistentDataContainer().has(DungeonKeys.NO_REWARD, PersistentDataType.BOOLEAN)) {
            return;
        }
        api.heal(kill.killer(), FateCard.BLOOD_THIRST.a * scale);
    }

    /** 방 정리꾼: a cleared room heals. */
    void onRoomCleared(List<Player> players) {
        for (Player player : players) {
            Double scale = scaleOf(player, FateCard.ROOM_SWEEPER);
            if (scale != null && !api.isDown(player)) {
                api.heal(player, FateCard.ROOM_SWEEPER.a * scale);
            }
        }
    }

    /** 두 번째 숨: takes one lethal hit per entry. */
    boolean onLethal(Player player) {
        Hand hand = hands.get(player.getUniqueId());
        Double scale = hand == null ? null : hand.cards.get(FateCard.SECOND_BREATH);
        if (scale == null || hand.breathUsed) {
            return false;
        }
        hand.breathUsed = true;
        player.setHealth(Math.clamp(FateCard.SECOND_BREATH.a * scale, 1, api.maxHealth(player)));
        api.invulnerable(player, BREATH_INVULNERABLE_TICKS);
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1f, 1.2f);
        player.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, player.getLocation().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.3);
        api.info(player, "운명 카드 '두 번째 숨'이 죽을 피해를 한 번 막아 줬어요.");
        api.refreshIndicator(player);
        return true;
    }

    /** 광전사: the damage bonus holds only while the player is at half health or less. */
    void tick(DungeonRun run) {
        for (Player player : api.alive(run)) {
            Hand hand = hands.get(player.getUniqueId());
            Double scale = hand == null ? null : hand.cards.get(FateCard.BERSERKER);
            PlayerState state = api.state(player);
            if (scale == null || state == null) {
                continue;
            }
            boolean raging = player.getHealth() <= api.maxHealth(player) / 2;
            if (raging != hand.raging) {
                hand.raging = raging;
                state.stats.set(RAGE_SOURCE, Stats.Stat.DAMAGE, raging ? FateCard.BERSERKER.a * scale : 0);
            }
        }
    }

    /** The "운명 카드" block of the hotbar-7 indicator: one line per card held. */
    /** The player's cards as lines of the equipment window. */
    void gear(Player player, List<Wire.GearRow> rows) {
        Hand hand = hands.get(player.getUniqueId());
        if (hand == null || hand.cards.isEmpty()) {
            return;
        }
        rows.add(GearSheet.heading("운명 카드"));
        hand.cards.forEach((card, scale) -> {
            String tone = switch (card.category) {
                case GOOD -> "GREEN";
                case EDGED -> "GOLD";
                case BAD -> "RED";
            };
            String spent = card == FateCard.SECOND_BREATH && hand.breathUsed ? "사용함" : null;
            rows.add(new Wire.GearRow(card.label, spent, tone, List.of(GearSheet.note(card.describe(scale)))));
        });
    }

    void indicatorLore(Player player, List<Component> lore) {
        Hand hand = hands.get(player.getUniqueId());
        if (hand == null || hand.cards.isEmpty()) {
            return;
        }
        lore.add(Component.text("운명 카드", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        for (Map.Entry<FateCard, Double> entry : hand.cards.entrySet()) {
            FateCard card = entry.getKey();
            String spent = card == FateCard.SECOND_BREATH && hand.breathUsed ? " (사용함)" : "";
            lore.add(Component.text(" · " + card.label + spent, card.category.color).decoration(TextDecoration.ITALIC, false)
                    .append(Component.text(": " + card.describe(entry.getValue()), NamedTextColor.GRAY)));
        }
    }

    /** The player left the dungeon: the cards go, and with them their numbers. */
    void forget(Player player, PlayerState state) {
        hands.remove(player.getUniqueId());
        state.stats.clearPrefix("card:");
    }

    void clear() {
        hands.clear();
    }
}
