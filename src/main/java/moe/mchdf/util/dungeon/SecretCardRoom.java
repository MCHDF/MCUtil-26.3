package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 운명의 카드: three pedestals, and above them three face-down cards for every player, seen by that player
 * only. Each player turns one; the card is rolled and applied at the click, the turning is only shown.
 */
final class SecretCardRoom extends SecretRoom {

    /** Where the pedestals stand, in steps to the side of the room's centre. */
    private static final int[] SIDES = {-3, 0, 3};
    private static final double CARD_HEIGHT = 2.9;
    private static final float CARD_SCALE = 0.9f;
    /** Shown under the drawn card instead of the shared "used" line. */
    private static final Component DRAWN = Component.text("이미 뽑은 카드예요", NamedTextColor.DARK_RED);
    /** The turn: half a circle around the upright axis. */
    private static final int FLIP_TICKS = 10;

    /** One player's cards in this room. */
    private static final class Seat {
        final ItemDisplay[] cards = new ItemDisplay[SIDES.length];
        /** The pedestal whose card was turned, or -1. */
        int picked = -1;
        FateCard card;
        double scale;
        /** The turn has been shown; the card now lies face up with its name. */
        boolean revealed;
        TextDisplay name;
    }

    private final Map<UUID, Seat> seats = new HashMap<>();

    SecretCardRoom(SecretModule module, DungeonRun run, Room room) {
        super(module, run, room, SecretKind.FATE_CARDS);
    }

    @Override
    void placeBlocks() {
        for (int side : SIDES) {
            block(side, 0, 1).setType(Material.CHISELED_DEEPSLATE, false);
        }
    }

    @Override
    void furnish() {
        label(spot(0, 0, 4.7), title(kind.label, "카드 한 장을 우클릭해서 뽑아요"));
        for (int i = 0; i < SIDES.length; i++) {
            clickBox(spot(SIDES[i], 0, 2), 1.2f, 1.8f, i);
        }
    }

    @Override
    void refresh() {
    }

    @Override
    void tick(List<Player> inside, int now) {
        for (Player player : inside) {
            deal(player);
        }
    }

    /** Makes sure the player's cards stand: three face down, or the one they turned. */
    private Seat deal(Player player) {
        Seat seat = seats.computeIfAbsent(player.getUniqueId(), id -> new Seat());
        if (seat.picked < 0) {
            for (int i = 0; i < SIDES.length; i++) {
                if (seat.cards[i] == null || !seat.cards[i].isValid()) {
                    seat.cards[i] = card(player, i, new ItemStack(Material.PAPER));
                }
            }
        } else if (seat.revealed) {
            if (seat.cards[seat.picked] == null || !seat.cards[seat.picked].isValid()) {
                seat.cards[seat.picked] = card(player, seat.picked, new ItemStack(seat.card.icon));
            }
            if (seat.name == null || !seat.name.isValid()) {
                seat.name = personalText(player, spot(SIDES[seat.picked], 0, CARD_HEIGHT + 0.7),
                        Component.text(seat.card.label, seat.card.category.color).append(Component.newline())
                                .append(Component.text(seat.card.describe(seat.scale), NamedTextColor.GRAY))
                                .append(Component.newline()).append(DRAWN));
            }
        }
        return seat;
    }

    private ItemDisplay card(Player player, int index, ItemStack face) {
        ItemDisplay display = api.track(room, itemDisplay(spot(SIDES[index], 0, CARD_HEIGHT), face, CARD_SCALE, false,
                Display.Billboard.FIXED));
        player.showEntity(api.plugin(), display);
        return display;
    }

    @Override
    void click(Player player, int object) {
        Seat seat = deal(player);
        if (seat.picked >= 0) {
            module.deny(player, "이미 카드를 뽑았어요. 카드는 한 사람당 한 장만 뽑을 수 있어요.");
            return;
        }
        FateCards.Drawn drawn = module.fate.draw(run, player);
        if (drawn == null) {
            module.deny(player, "더 뽑을 카드가 없어요.");
            return;
        }
        seat.picked = object;
        seat.card = drawn.card();
        seat.scale = drawn.scale();
        for (int i = 0; i < SIDES.length; i++) {
            if (i != object && seat.cards[i] != null) {
                seat.cards[i].remove();
                seat.cards[i] = null;
            }
        }
        log(player, "card " + (object + 1), drawn.card().id + " x" + drawn.scale(), drawn.consolation());

        ItemDisplay card = seat.cards[object];
        card.setInterpolationDelay(0);
        card.setInterpolationDuration(FLIP_TICKS);
        card.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f((float) Math.PI, 0, 1, 0),
                new Vector3f(CARD_SCALE), new AxisAngle4f()));
        Location at = card.getLocation();
        player.playSound(at, Sound.ITEM_BOOK_PAGE_TURN, 1f, 0.8f);
        UUID id = player.getUniqueId();
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> {
            if (!gone && card.isValid()) {
                card.setItemStack(new ItemStack(drawn.card().icon));
            }
        }, FLIP_TICKS / 2);
        Bukkit.getScheduler().runTaskLater(api.plugin(), () -> reveal(id, seat, drawn), FLIP_TICKS);
    }

    /** The turn is over: the name goes up and the player is told what they drew (it has applied since the click). */
    private void reveal(UUID id, Seat seat, FateCards.Drawn drawn) {
        if (gone) {
            return;
        }
        seat.revealed = true;
        Player player = Bukkit.getPlayer(id);
        if (player == null || api.run(player) != run) {
            return;
        }
        FateCard card = drawn.card();
        if (room.contains(player.getLocation())) {
            deal(player);
        }
        Location at = spot(SIDES[seat.picked], 0, CARD_HEIGHT);
        switch (card.category) {
            case GOOD -> {
                player.playSound(at, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.4f);
                player.spawnParticle(Particle.HAPPY_VILLAGER, at, 12, 0.3, 0.3, 0.3, 0);
            }
            case EDGED -> {
                player.playSound(at, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 0.8f);
                player.spawnParticle(Particle.ENCHANT, at, 30, 0.3, 0.3, 0.3, 0.5);
            }
            case BAD -> {
                player.playSound(at, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1f, 0.5f);
                player.spawnParticle(Particle.SMOKE, at, 20, 0.3, 0.3, 0.3, 0.01);
            }
        }
        api.info(player, "운명 카드 '" + card.label + "' (" + card.category.label + "): " + card.describe(drawn.scale())
                + ". 던전을 나갈 때까지 이어져요.");
        if (drawn.consolation() > 0) {
            api.info(player, "위로금으로 은화 " + drawn.consolation() + "개를 받았어요.");
        }
    }

    @Override
    void cleanup() {
        seats.clear();
    }
}
