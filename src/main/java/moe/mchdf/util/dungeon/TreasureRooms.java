package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The treasure rooms: which of the eight kinds a room is, its pedestals and what clicking one gives.
 *
 * Pedestals are per player. The blocks (a slab per pedestal) are shared, but what floats above them is a set
 * of display and interaction entities that only their owner is shown, made the first time that player walks
 * in and kept in {@link Room#data}, so leaving and coming back never changes the offer. A reward is taken with
 * two clicks within three seconds.
 */
final class TreasureRooms implements RoomHandler {

    static final double PILE_SILVER = 8;
    static final double ALTAR_SILVER = 30;
    static final int ALTAR_CONSUMABLES = 2;
    static final int STORAGE_PICKS = 2;
    static final int STORAGE_COMMON_AMOUNT = 2;
    static final double VAULT_SMALL = 25;
    static final double VAULT_BIG_WIN = 50;
    static final double VAULT_BIG_LOSS = 10;
    static final double VAULT_INTEREST = 0.15;
    static final double VAULT_INTEREST_MIN = 10;
    static final double VAULT_INTEREST_MAX = 60;
    static final double CURSED_SILVER = 20;
    static final double KEY_CHEST_COST = 20;
    /** Floors in a row without a power-up room after which the next first treasure room is the basic one. */
    static final int DRY_FLOORS = 2;
    /** Ticks the second click has to follow the first within. */
    static final int CONFIRM_TICKS = 60;
    /** Clicks closer together than this are one click (a held button repeats every 4 ticks). */
    static final int CLICK_GAP = 6;
    static final float ITEM_SCALE = 0.8f;
    static final float SPIN_STEP = 0.4f;
    /** Looking within this cosine of a pedestal, and this close, shows its full description. */
    static final double FOCUS_COS = 0.94;
    static final double FOCUS_RANGE = 7;

    private static final String STATE = "treasure:state";
    /** Row of the pedestals inside a room (room coordinates). */
    static final int ROW_Z = 10;
    /** Where the silver drops, in front of the row. */
    static final int SILVER_Z = 13;

    enum OfferType {
        /** Opens the power-up window; needs no confirmation and stays until the pick is made. */
        POWER_PICK,
        /** The altar's power-up: choosing it turns the pedestal into a {@link #POWER_PICK}. */
        POWER, RELIC, CONSUMABLE, BOON, SILVER, TOKEN, VAULT_SMALL, VAULT_BIG, VAULT_INTEREST, WEAPON, CURSED, KEY_CHEST
    }

    /** What one pedestal holds. Only the fields of its type are set. */
    static final class Offer {
        final OfferType type;
        final ItemStack icon;
        final String title;
        final TextColor color;
        Services.PickSpec spec;
        RelicType relic;
        ConsumableType consumable;
        /** A second choice for when the first cannot be carried twice (the lantern). */
        ConsumableType alternative;
        int amount;
        BoonType boon;
        Services.WeaponOffer weapon;
        TreasureCurse curse;
        boolean bigWin;

        Offer(OfferType type, ItemStack icon, String title, TextColor color) {
            this.type = type;
            this.icon = icon;
            this.title = title;
            this.color = color;
        }
    }

    static final class Pedestal {
        final View view;
        Offer offer;
        ItemDisplay item;
        TextDisplay text;
        Interaction hit;
        /** The first click was made and the second counts until this tick; 0 when not armed. */
        int armedUntil;
        boolean focused;
        boolean dirty;
        float angle;

        Pedestal(View view, Offer offer) {
            this.view = view;
            this.offer = offer;
        }
    }

    /** One player's pedestals in one room. */
    static final class View {
        final UUID owner;
        final TreasureKind kind;
        final int depth;
        final String key;
        final List<Pedestal> pedestals = new ArrayList<>();
        int picksLeft = 1;
        /** A weapon or relic was swapped: the pedestals go when the player leaves the room. */
        boolean swapped;

        View(UUID owner, TreasureKind kind, int depth, String key) {
            this.owner = owner;
            this.kind = kind;
            this.depth = depth;
            this.key = key;
        }
    }

    private static final class RoomState {
        boolean pile;
        final Map<UUID, View> views = new HashMap<>();
    }

    /** What has been planned for an entry's floors so far. */
    private static final class Plan {
        long floor = Long.MIN_VALUE;
        final List<TreasureKind> kinds = new ArrayList<>();
        /** Floors in a row whose treasure rooms held no power-up. */
        int dry;
    }

    private final DungeonApi api;
    private final TreasureModule module;
    private final Map<DungeonRun, Plan> plans = new HashMap<>();
    private final Map<UUID, Pedestal> byHit = new HashMap<>();

    TreasureRooms(DungeonApi api, TreasureModule module) {
        this.api = api;
        this.module = module;
    }

    // ---- planning and furnishing --------------------------------------------------------

    @Override
    public void plan(DungeonRun run, Room room) {
        Plan plan = plans.computeIfAbsent(run, key -> new Plan());
        // Both counters go up once per floor, so together they tell the floors apart whenever this is called.
        long floor = ((long) run.floorsBuilt << 32) | (run.depth & 0xFFFFFFFFL);
        if (plan.floor != floor) {
            if (!plan.kinds.isEmpty()) {
                plan.dry = plan.kinds.stream().anyMatch(kind -> kind.power) ? 0 : plan.dry + 1;
            }
            plan.kinds.clear();
            plan.floor = floor;
        }
        TreasureKind kind;
        if (plan.kinds.isEmpty()) {
            kind = plan.dry >= DRY_FLOORS ? TreasureKind.BASIC
                    : TreasureKind.roll(api.random(), Depth.zone(Math.max(1, run.depth)), plan.kinds);
        } else if (!plan.kinds.contains(TreasureKind.BASIC)) {
            // A floor with two treasure rooms always has the basic one.
            kind = TreasureKind.BASIC;
        } else {
            kind = TreasureKind.roll(api.random(), Depth.zone(Math.max(1, run.depth)), plan.kinds);
        }
        plan.kinds.add(kind);
        room.kind = kind.id;
    }

    @Override
    public void built(DungeonRun run, Room room) {
        TreasureKind kind = TreasureKind.byId(room.kind);
        room.kind = kind.id;
        // Where the template marked the kind's pedestals, it has made the room for them itself.
        boolean marked = marked(room, kind) != null;
        World world = room.origin.getWorld();
        int ox = room.origin.getBlockX();
        int oy = room.origin.getBlockY();
        int oz = room.origin.getBlockZ();
        if (!marked && world.getBlockAt(ox + 10, oy + 1, oz + ROW_Z).getType() == Material.CHEST) {
            // The pedestals stand in for the plain chest of an unfurnished room.
            world.getBlockAt(ox + 10, oy + 1, oz + ROW_Z).setType(Material.AIR, false);
        }
        Material slab = kind == TreasureKind.CURSED ? Material.RED_NETHER_BRICK_SLAB : Material.SMOOTH_STONE_SLAB;
        for (Location at : places(room, kind)) {
            Block base = at.getBlock();
            base.setType(slab, false);
            for (int up = 1; up <= 3 && !marked; up++) {
                base.getRelative(0, up, 0).setType(Material.AIR, false);
            }
        }
    }

    /** The places the template marked for this kind's pedestals, or null unless it marked all of them. */
    private static @Nullable List<Location> marked(Room room, TreasureKind kind) {
        List<Location> marked = room.spots.get(RoomSpot.of(kind));
        return marked == null || marked.size() < kind.pedestals ? null : marked;
    }

    /** Where the room's pedestals stand, west to east (the middle of each one's foot). */
    private static List<Location> places(Room room, TreasureKind kind) {
        List<Location> marked = marked(room, kind);
        if (marked != null) {
            return marked;
        }
        List<Location> places = new ArrayList<>();
        for (int x : slots(kind.pedestals)) {
            places.add(room.origin.clone().add(x + 0.5, 1, ROW_Z + 0.5));
        }
        return places;
    }

    /** The x positions of a row of pedestals, centred on the room. */
    static int[] slots(int count) {
        return switch (count) {
            case 1 -> new int[]{10};
            case 2 -> new int[]{8, 12};
            case 3 -> new int[]{7, 10, 13};
            default -> new int[]{4, 7, 10, 13, 16};
        };
    }

    @Override
    public void removed(DungeonRun run, Room room) {
        forget(room);
    }

    private void forget(Room room) {
        if (room.data.remove(STATE) instanceof RoomState state) {
            for (View view : state.views.values()) {
                for (Pedestal pedestal : view.pedestals) {
                    byHit.remove(pedestal.hit.getUniqueId());
                }
            }
        }
    }

    void runEnded(DungeonRun run) {
        plans.remove(run);
        for (Room room : run.rooms) {
            forget(room);
        }
    }

    void shutdown() {
        plans.clear();
        byHit.clear();
    }

    // ---- polling ------------------------------------------------------------------------

    @Override
    public void tick(DungeonRun run, Room room, List<Player> inside, int now) {
        if (room.origin == null) {
            return;
        }
        RoomState state = room.data.get(STATE) instanceof RoomState existing ? existing : null;
        if (state == null) {
            if (inside.isEmpty()) {
                return;
            }
            state = new RoomState();
            room.data.put(STATE, state);
        }
        if (!state.pile && !inside.isEmpty()) {
            // Dropped when the first player walks in, so it does not time out in an empty room.
            state.pile = true;
            api.dropSilver(run, room, room.spot(RoomSpot.TREASURE_SILVER,
                            room.origin.clone().add(10.5, 1, SILVER_Z + 0.5)).add(0, 0.1, 0),
                    Depth.silver(PILE_SILVER, run.depth), DungeonApi.SilverSource.TREASURE);
        }
        for (Player player : inside) {
            if (!state.views.containsKey(player.getUniqueId())) {
                state.views.put(player.getUniqueId(), createView(run, room, player));
            }
        }
        int tick = Bukkit.getCurrentTick();
        for (View view : state.views.values()) {
            if (view.pedestals.isEmpty()) {
                continue;
            }
            Player owner = null;
            for (Player player : inside) {
                if (player.getUniqueId().equals(view.owner)) {
                    owner = player;
                }
            }
            if (owner == null) {
                if (view.swapped) {
                    // Out of the room: the swap is final.
                    for (Pedestal pedestal : new ArrayList<>(view.pedestals)) {
                        remove(pedestal);
                    }
                }
                continue;
            }
            tickView(owner, view, tick);
        }
    }

    private void tickView(Player owner, View view, int now) {
        Location eye = owner.getEyeLocation();
        Vector look = eye.getDirection();
        Pedestal focus = null;
        double best = FOCUS_COS;
        for (Pedestal pedestal : new ArrayList<>(view.pedestals)) {
            if (!pedestal.item.isValid()) {
                remove(pedestal);
                continue;
            }
            if (pedestal.offer.type == OfferType.POWER_PICK && Services.powerUps != null
                    && Services.powerUps.picked(owner, pedestal.offer.spec.key())) {
                remove(pedestal);
                continue;
            }
            if (pedestal.armedUntil != 0 && now > pedestal.armedUntil) {
                disarm(pedestal);
            }
            pedestal.angle += SPIN_STEP;
            pedestal.item.setInterpolationDelay(0);
            pedestal.item.setInterpolationDuration(10);
            pedestal.item.setTransformation(transformation(pedestal.angle));
            Vector to = pedestal.item.getLocation().toVector().subtract(eye.toVector());
            double distance = to.length();
            if (distance > 0.01 && distance <= FOCUS_RANGE) {
                double cos = to.multiply(1 / distance).dot(look);
                if (cos > best) {
                    best = cos;
                    focus = pedestal;
                }
            }
        }
        for (Pedestal pedestal : view.pedestals) {
            boolean focused = pedestal == focus;
            if (focused != pedestal.focused || pedestal.dirty) {
                pedestal.focused = focused;
                pedestal.dirty = false;
                pedestal.text.text(text(owner, pedestal));
            }
        }
    }

    private static Transformation transformation(float angle) {
        return new Transformation(new Vector3f(), new AxisAngle4f(angle, 0, 1, 0), new Vector3f(ITEM_SCALE), new AxisAngle4f());
    }

    // ---- rolling a player's offers ------------------------------------------------------

    private View createView(DungeonRun run, Room room, Player player) {
        TreasureKind kind = TreasureKind.byId(room.kind);
        int depth = Math.max(1, run.depth);
        UUID id = player.getUniqueId();
        String key = "treasure:" + depth + ":" + room.gx + "," + room.gz;
        View view = new View(id, kind, depth, key);
        // Fixed by the entry's seed, the room and the player: the same offer however often it is rolled.
        Random random = new Random(run.seed ^ (depth * 0x9E3779B97F4A7C15L) ^ (room.gx * 73856093L) ^ (room.gz * 19349663L)
                ^ id.getMostSignificantBits() ^ Long.rotateLeft(id.getLeastSignificantBits(), 17));
        List<Offer> offers = switch (kind) {
            case BASIC -> basic(player, key);
            case ALTAR -> altar(player, random, depth, key);
            case STORAGE -> storage(random, depth);
            case VAULT -> List.of(vault(OfferType.VAULT_SMALL, Material.CHEST, "작은 금고", false),
                    vault(OfferType.VAULT_BIG, Material.ENDER_CHEST, "큰 금고", random.nextBoolean()),
                    vault(OfferType.VAULT_INTEREST, Material.BARREL, "이자 금고", false));
            case WEAPONS -> weapons(player, random, depth);
            case RELICS -> relics(player, random, depth);
            case CURSED -> {
                Offer offer = new Offer(OfferType.CURSED, new ItemStack(Material.WITHER_ROSE), "저주받은 보물", NamedTextColor.RED);
                offer.curse = TreasureCurse.values()[random.nextInt(TreasureCurse.values().length)];
                offer.amount = Depth.silver(CURSED_SILVER, depth);
                offer.spec = new Services.PickSpec(key, 3, 1, 0, 0, true, true, true, null);
                yield List.of(offer);
            }
            case KEY_CHEST -> {
                Offer offer = new Offer(OfferType.KEY_CHEST, new ItemStack(Material.CHEST), "잠긴 열쇠 상자", NamedTextColor.GOLD);
                offer.consumable = module.items.roll(random, depth, Services.Consumables.Rarity.RARE,
                        Services.Consumables.Rarity.RARE, null);
                offer.alternative = module.items.roll(random, depth, Services.Consumables.Rarity.RARE,
                        Services.Consumables.Rarity.RARE, ConsumableType.REVIVE_LANTERN);
                offer.amount = Depth.silver(KEY_CHEST_COST, depth);
                offer.spec = Services.PickSpec.standard(key);
                yield List.of(offer);
            }
        };
        if (kind == TreasureKind.STORAGE) {
            view.picksLeft = STORAGE_PICKS;
        }
        List<Location> places = places(room, kind);
        for (int i = 0; i < offers.size() && i < places.size(); i++) {
            spawn(room, view, player, places.get(i), offers.get(i));
        }
        api.info(player, kind.label + " · " + kind.hint);
        return view;
    }

    private List<Offer> basic(Player player, String key) {
        if (Services.powerUps != null && Services.powerUps.picked(player, key)) {
            return List.of();
        }
        return List.of(pick(Services.PickSpec.standard(key)));
    }

    private static Offer pick(Services.PickSpec spec) {
        Offer offer = new Offer(OfferType.POWER_PICK, new ItemStack(Material.NETHER_STAR), "파워업", NamedTextColor.LIGHT_PURPLE);
        offer.spec = spec;
        return offer;
    }

    private List<Offer> altar(Player player, Random random, int depth, String key) {
        Offer power = new Offer(OfferType.POWER, new ItemStack(Material.NETHER_STAR), "파워업", NamedTextColor.LIGHT_PURPLE);
        power.spec = Services.PickSpec.standard(key);
        List<OfferType> others = new ArrayList<>(List.of(OfferType.RELIC, OfferType.CONSUMABLE, OfferType.BOON,
                OfferType.SILVER, OfferType.TOKEN));
        Collections.shuffle(others, random);
        List<Offer> sides = new ArrayList<>();
        for (OfferType type : others.subList(0, 2)) {
            sides.add(switch (type) {
                case RELIC -> relic(player, rollRelic(random, depth, player, null));
                case CONSUMABLE -> {
                    ConsumableType consumable = module.items.roll(random, depth, Services.Consumables.Rarity.UNCOMMON,
                            Services.Consumables.Rarity.RARE, ConsumableType.REVIVE_LANTERN);
                    yield consumable(consumable, Math.min(ALTAR_CONSUMABLES, consumable.stack));
                }
                case BOON -> {
                    BoonType boon = BoonType.values()[random.nextInt(BoonType.values().length)];
                    Offer offer = new Offer(OfferType.BOON, new ItemStack(boon.icon), boon.label, NamedTextColor.GREEN);
                    offer.boon = boon;
                    yield offer;
                }
                case SILVER -> {
                    Offer offer = new Offer(OfferType.SILVER, new ItemStack(Material.IRON_NUGGET),
                            "은화 " + Depth.silver(ALTAR_SILVER, depth), NamedTextColor.WHITE);
                    offer.amount = Depth.silver(ALTAR_SILVER, depth);
                    yield offer;
                }
                default -> new Offer(OfferType.TOKEN, new ItemStack(Material.NAME_TAG), "할인 증표 1장", NamedTextColor.YELLOW);
            });
        }
        return List.of(sides.get(0), power, sides.get(1));
    }

    private List<Offer> storage(Random random, int depth) {
        List<ConsumableType> types = new ArrayList<>();
        for (int i = 0; i < TreasureKind.STORAGE.pedestals; i++) {
            // The first is the guaranteed 드묾 or better; the shelf is shuffled afterwards.
            Services.Consumables.Rarity min = i == 0 ? Services.Consumables.Rarity.UNCOMMON : Services.Consumables.Rarity.COMMON;
            ConsumableType type = module.items.roll(random, depth, min, Services.Consumables.Rarity.RARE, null);
            for (int tries = 0; tries < 10 && types.contains(type); tries++) {
                type = module.items.roll(random, depth, min, Services.Consumables.Rarity.RARE, null);
            }
            types.add(type);
        }
        Collections.shuffle(types, random);
        List<Offer> offers = new ArrayList<>();
        for (ConsumableType type : types) {
            offers.add(consumable(type, type.rarity == Services.Consumables.Rarity.COMMON ? STORAGE_COMMON_AMOUNT : 1));
        }
        return offers;
    }

    private static Offer consumable(ConsumableType type, int amount) {
        Offer offer = new Offer(OfferType.CONSUMABLE, type.item(amount), type.label + (amount > 1 ? " ×" + amount : ""),
                ConsumableType.rarityColor(type.rarity));
        offer.consumable = type;
        offer.amount = amount;
        return offer;
    }

    private static Offer vault(OfferType type, Material icon, String title, boolean bigWin) {
        Offer offer = new Offer(type, new ItemStack(icon), title, NamedTextColor.GOLD);
        offer.bigWin = bigWin;
        return offer;
    }

    private List<Offer> weapons(Player player, Random random, int depth) {
        Services.Weapons weapons = Services.weapons;
        if (weapons == null) {
            return List.of();
        }
        String family = weapons.family(player);
        List<String> others = new ArrayList<>(weapons.families());
        others.remove(family);
        List<Offer> offers = new ArrayList<>();
        offers.add(weapon(weapons.roll(player, random, depth, family)));
        if (!others.isEmpty()) {
            offers.add(weapon(weapons.roll(player, random, depth, others.get(random.nextInt(others.size())))));
        }
        return offers;
    }

    private static Offer weapon(Services.WeaponOffer weapon) {
        Offer offer = new Offer(OfferType.WEAPON, weapon.item(), weapon.name(), NamedTextColor.AQUA);
        offer.weapon = weapon;
        return offer;
    }

    private List<Offer> relics(Player player, Random random, int depth) {
        RelicType first = rollRelic(random, depth, player, null);
        RelicType second = rollRelic(random, depth, player, first);
        return List.of(relic(player, first), relic(player, second));
    }

    /** A relic the player can use and does not hold yet, other than {@code taken}. Pedestals are each player's own. */
    private static RelicType rollRelic(Random random, int depth, Player player, @Nullable RelicType taken) {
        RelicType held = RelicUse.held(player);
        boolean mod = ModLink.has(player);
        List<RelicType> pool = new ArrayList<>();
        for (RelicType type : RelicType.values()) {
            if (type.minDepth <= depth && type != held && type != taken && (mod || !type.modOnly)
                    && !type.isTooNewFor(player)) {
                pool.add(type);
            }
        }
        return pool.get(random.nextInt(pool.size()));
    }

    private static Offer relic(Player player, RelicType type) {
        Offer offer = new Offer(OfferType.RELIC, type.item(ModLink.has(player)), type.label, NamedTextColor.GOLD);
        offer.relic = type;
        return offer;
    }

    // ---- entities -----------------------------------------------------------------------

    private void spawn(Room room, View view, Player player, Location place, Offer offer) {
        World world = room.origin.getWorld();
        Location top = place.clone().add(0, 0.5, 0);
        Pedestal pedestal = new Pedestal(view, offer);
        pedestal.item = world.spawn(top.clone().add(0, 0.75, 0), ItemDisplay.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setItemStack(offer.icon);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setTransformation(transformation(0));
            entity.setGlowColorOverride(Color.YELLOW);
        });
        pedestal.text = world.spawn(top.clone().add(0, 1.5, 0), TextDisplay.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setLineWidth(220);
            entity.text(text(player, pedestal));
        });
        pedestal.hit = world.spawn(top.clone().add(0, -0.5, 0), Interaction.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setInteractionWidth(1.2f);
            entity.setInteractionHeight(2.2f);
            entity.setResponsive(true);
        });
        for (Entity entity : List.of(pedestal.item, pedestal.text, pedestal.hit)) {
            api.track(room, entity);
            player.showEntity(api.plugin(), entity);
        }
        view.pedestals.add(pedestal);
        byHit.put(pedestal.hit.getUniqueId(), pedestal);
    }

    private void remove(Pedestal pedestal) {
        byHit.remove(pedestal.hit.getUniqueId());
        pedestal.item.remove();
        pedestal.text.remove();
        pedestal.hit.remove();
        pedestal.view.pedestals.remove(pedestal);
    }

    /** Shows the pedestal's (new) offer. */
    private void refresh(Pedestal pedestal) {
        pedestal.item.setItemStack(pedestal.offer.icon);
        pedestal.dirty = true;
    }

    private void disarm(Pedestal pedestal) {
        if (pedestal.armedUntil != 0) {
            pedestal.armedUntil = 0;
            pedestal.item.setGlowing(false);
            pedestal.dirty = true;
        }
    }

    /** Takes every pedestal of the view away but an open power-up pick. */
    private void finish(View view) {
        for (Pedestal pedestal : new ArrayList<>(view.pedestals)) {
            if (pedestal.offer.type != OfferType.POWER_PICK) {
                remove(pedestal);
            }
        }
    }

    // ---- text ---------------------------------------------------------------------------

    private Component text(Player player, Pedestal pedestal) {
        Offer offer = pedestal.offer;
        TextComponent.Builder builder = Component.text().append(Component.text(offer.title, offer.color));
        boolean armed = pedestal.armedUntil != 0;
        if (pedestal.focused || armed) {
            for (String line : lines(player, pedestal.view, offer)) {
                builder.append(Component.newline()).append(Component.text(line, NamedTextColor.GRAY));
            }
        }
        if (armed) {
            builder.append(Component.newline()).append(Component.text("한 번 더 누르면 받아요", NamedTextColor.YELLOW));
        } else if (pedestal.focused) {
            builder.append(Component.newline()).append(Component.text(
                    offer.type == OfferType.POWER_PICK ? "우클릭: 파워업 고르기" : "우클릭: 고르기", NamedTextColor.DARK_GRAY));
        }
        return builder.build();
    }

    private List<String> lines(Player player, View view, Offer offer) {
        List<String> lines = new ArrayList<>();
        switch (offer.type) {
            case POWER_PICK -> lines.add("파워업 3개 중 1개를 골라요.");
            case POWER -> {
                lines.add("파워업 3개 중 1개를 골라요.");
                lines.add("고르면 다른 보상은 사라져요.");
            }
            case RELIC -> {
                lines.add("유물 · " + offer.relic.cooldownText());
                lines.addAll(offer.relic.lore(ModLink.has(player)));
                if (view.kind == TreasureKind.RELICS) {
                    lines.add("이 방을 나가기 전까지는 다시 바꿀 수 있어요.");
                } else if (RelicUse.held(player) != null) {
                    lines.add("지금 가진 유물은 사라져요.");
                }
            }
            case CONSUMABLE -> {
                lines.add(ConsumableType.rarityLabel(offer.consumable.rarity) + " 소모품");
                lines.addAll(List.of(offer.consumable.lore));
            }
            case BOON -> {
                lines.add("가호 · 전투 방 " + BoonType.ROOMS + "개 동안");
                lines.add(offer.boon.description);
                if (module.profile(player).boon != null) {
                    lines.add("지금 가호는 사라져요.");
                }
            }
            case SILVER -> lines.add("은화를 바로 받아요.");
            case TOKEN -> {
                lines.add("상점 물건 1개를 30% 싸게 사요.");
                lines.add("최대 " + TreasureModule.MAX_TOKENS + "장까지 가질 수 있어요.");
            }
            case VAULT_SMALL -> lines.add("확정 " + Depth.silver(VAULT_SMALL, view.depth) + "은화.");
            case VAULT_BIG -> lines.add("반반 확률로 " + Depth.silver(VAULT_BIG_WIN, view.depth) + "은화 또는 "
                    + Depth.silver(VAULT_BIG_LOSS, view.depth) + "은화.");
            case VAULT_INTEREST -> {
                lines.add("지금 가진 은화의 15%를 받아요.");
                lines.add("최소 " + Depth.silver(VAULT_INTEREST_MIN, view.depth) + ", 최대 "
                        + Depth.silver(VAULT_INTEREST_MAX, view.depth) + "은화. 지금은 " + interest(player, view.depth) + "은화.");
            }
            case WEAPON -> {
                lines.add("지금 무기와 바꿔요.");
                lines.add("이 방을 나가기 전까지는 다시 바꿀 수 있어요.");
            }
            case CURSED -> {
                lines.add("파워업 3개 중 1개(한 칸은 희귀도 한 단계 위)와");
                lines.add(offer.amount + "은화를 받아요.");
                lines.add("대가: " + offer.curse.label + " (" + offer.curse.description + ")");
                lines.add("저주는 이 층 보스를 잡을 때까지 가요.");
            }
            case KEY_CHEST -> {
                lines.add("녹슨 열쇠 1개나 " + offer.amount + "은화로 열어요.");
                lines.add("파워업 3개 중 1개와 희귀 소모품 1개가 들어 있어요.");
            }
        }
        return lines;
    }

    private int interest(Player player, int depth) {
        return Math.clamp(Math.round(api.silver(player) * VAULT_INTEREST), Depth.silver(VAULT_INTEREST_MIN, depth),
                Depth.silver(VAULT_INTEREST_MAX, depth));
    }

    // ---- clicking -----------------------------------------------------------------------

    /** Whether the entity is a pedestal's click box (anyone's). */
    boolean isPedestal(Entity entity) {
        return byHit.containsKey(entity.getUniqueId());
    }

    /** A right click on a pedestal's click box: the first arms it, a second within three seconds takes the reward. */
    void click(Player player, Entity clicked) {
        Pedestal pedestal = byHit.get(clicked.getUniqueId());
        if (pedestal == null || !pedestal.view.owner.equals(player.getUniqueId()) || !pedestal.item.isValid()) {
            return;
        }
        TreasurePlayer profile = module.profile(player);
        int now = Bukkit.getCurrentTick();
        int last = profile.lastPedestalClick;
        profile.lastPedestalClick = now;
        if (now - last < CLICK_GAP) {
            return;
        }
        DungeonRun run = api.run(player);
        if (run == null || api.isDown(player)) {
            return;
        }
        Offer offer = pedestal.offer;
        if (offer.type == OfferType.POWER_PICK) {
            openPick(player, pedestal);
            return;
        }
        String refusal = refusal(player, offer);
        if (refusal != null) {
            api.error(player, refusal);
            disarm(pedestal);
            return;
        }
        if (pedestal.armedUntil == 0 || now > pedestal.armedUntil) {
            for (Pedestal other : pedestal.view.pedestals) {
                disarm(other);
            }
            pedestal.armedUntil = now + CONFIRM_TICKS;
            pedestal.item.setGlowing(true);
            pedestal.dirty = true;
            pedestal.text.text(text(player, pedestal));
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
            return;
        }
        disarm(pedestal);
        grant(player, run, pedestal);
    }

    private void openPick(Player player, Pedestal pedestal) {
        if (Services.powerUps == null) {
            api.error(player, "지금은 파워업을 고를 수 없어요.");
            return;
        }
        if (Services.powerUps.picked(player, pedestal.offer.spec.key())) {
            remove(pedestal);
            return;
        }
        Services.powerUps.openPick(player, pedestal.offer.spec, pedestal.hit.getLocation());
    }

    /** Why the player cannot take the offer right now, or null. Checked before the first click and again on the second. */
    private @Nullable String refusal(Player player, Offer offer) {
        return switch (offer.type) {
            case CONSUMABLE -> module.consumableRefusal(player, offer.consumable, offer.amount);
            case TOKEN -> module.profile(player).tokens >= TreasureModule.MAX_TOKENS
                    ? "할인 증표는 " + TreasureModule.MAX_TOKENS + "장까지만 가질 수 있어요." : null;
            case WEAPON -> Services.weapons == null ? "지금은 무기를 바꿀 수 없어요." : null;
            case KEY_CHEST -> {
                String full = module.consumableRefusal(player, keyChestReward(player, offer), 1);
                if (full != null) {
                    yield full;
                }
                yield module.items.count(player, Services.Consumables.RUSTY_KEY) == 0 && api.silver(player) < offer.amount
                        ? "녹슨 열쇠나 " + offer.amount + "은화가 있어야 열 수 있어요." : null;
            }
            default -> null;
        };
    }

    private ConsumableType keyChestReward(Player player, Offer offer) {
        boolean second = offer.consumable == ConsumableType.REVIVE_LANTERN
                && module.items.count(player, ConsumableType.REVIVE_LANTERN.id) > 0;
        return second ? offer.alternative : offer.consumable;
    }

    private void grant(Player player, DungeonRun run, Pedestal pedestal) {
        View view = pedestal.view;
        Offer offer = pedestal.offer;
        Location at = pedestal.item.getLocation();
        switch (offer.type) {
            case POWER -> {
                finishBut(view, pedestal);
                turnIntoPick(player, pedestal, offer.spec);
            }
            case CURSED -> {
                // The bonus silver comes first, so a silver curse does not eat into it.
                int silver = module.grantSilver(player, offer.amount);
                module.applyCurse(player, offer.curse);
                api.info(player, offer.curse.label + "에 걸렸어요: " + offer.curse.description + ". " + silver + "은화를 받았어요.");
                player.playSound(player.getLocation(), Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.5f, 1.2f);
                turnIntoPick(player, pedestal, offer.spec);
            }
            case KEY_CHEST -> {
                ConsumableType reward = keyChestReward(player, offer);
                if (module.items.take(player, Services.Consumables.RUSTY_KEY)) {
                    api.info(player, "녹슨 열쇠로 상자를 열었어요.");
                } else if (api.spendSilver(player, offer.amount)) {
                    api.info(player, offer.amount + "은화를 내고 상자를 열었어요.");
                } else {
                    api.error(player, "녹슨 열쇠나 " + offer.amount + "은화가 있어야 열 수 있어요.");
                    return;
                }
                api.giveConsumable(player, reward.item(1));
                api.info(player, TreasureModule.josa(reward.label, "을", "를") + " 얻었어요.");
                player.playSound(player.getLocation(), Sound.BLOCK_CHEST_OPEN, 1f, 1f);
                turnIntoPick(player, pedestal, offer.spec);
            }
            case RELIC -> {
                RelicType previous = module.relics.equip(player, offer.relic);
                api.info(player, TreasureModule.josa(offer.relic.label, "을", "를")
                        + (ModLink.has(player) ? " 얻었어요. " + offer.relic.key + "." : " 왼손에 들었어요. F키로 써요."));
                if (view.kind == TreasureKind.RELICS) {
                    view.swapped = true;
                    if (previous != null) {
                        pedestal.offer = relic(player, previous);
                        refresh(pedestal);
                    } else {
                        remove(pedestal);
                    }
                } else {
                    finish(view);
                }
            }
            case WEAPON -> {
                Services.Weapons weapons = Services.weapons;
                if (weapons == null) {
                    return;
                }
                Services.WeaponOffer previous = weapons.current(player);
                weapons.equip(player, offer.weapon, 0);
                api.info(player, "무기를 " + TreasureModule.josa(offer.weapon.name(), "으로", "로") + " 바꿨어요.");
                view.swapped = true;
                if (previous != null) {
                    pedestal.offer = weapon(previous);
                    refresh(pedestal);
                } else {
                    remove(pedestal);
                }
            }
            case CONSUMABLE -> {
                api.giveConsumable(player, offer.consumable.item(offer.amount));
                api.info(player, TreasureModule.josa(offer.consumable.label, "을", "를") + (offer.amount > 1 ? " " + offer.amount + "개" : "") + " 얻었어요.");
                remove(pedestal);
                if (--view.picksLeft <= 0) {
                    finish(view);
                }
            }
            case BOON -> {
                module.grantBoon(player, offer.boon);
                finish(view);
            }
            case SILVER -> {
                api.info(player, module.grantSilver(player, offer.amount) + "은화를 받았어요.");
                finish(view);
            }
            case TOKEN -> {
                TreasurePlayer profile = module.profile(player);
                profile.tokens = Math.min(TreasureModule.MAX_TOKENS, profile.tokens + 1);
                api.info(player, "할인 증표를 받았어요. 지금 " + profile.tokens + "장이에요.");
                finish(view);
            }
            case VAULT_SMALL, VAULT_BIG, VAULT_INTEREST -> {
                int base = switch (offer.type) {
                    case VAULT_SMALL -> Depth.silver(VAULT_SMALL, view.depth);
                    case VAULT_BIG -> Depth.silver(offer.bigWin ? VAULT_BIG_WIN : VAULT_BIG_LOSS, view.depth);
                    default -> interest(player, view.depth);
                };
                api.info(player, offer.title + "에서 " + module.grantSilver(player, base) + "은화를 받았어요.");
                player.playSound(player.getLocation(), Sound.BLOCK_CHEST_OPEN, 1f, 1.2f);
                finish(view);
            }
            case POWER_PICK -> {
            }
        }
        player.spawnParticle(Particle.HAPPY_VILLAGER, at, 12, 0.3, 0.3, 0.3, 0);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.6f);
    }

    /** Removes every other pedestal of the view. */
    private void finishBut(View view, Pedestal kept) {
        for (Pedestal pedestal : new ArrayList<>(view.pedestals)) {
            if (pedestal != kept) {
                remove(pedestal);
            }
        }
    }

    /** The reward's power-up is chosen in the power-up window; the pedestal stays to reopen it until the pick is made. */
    private void turnIntoPick(Player player, Pedestal pedestal, Services.PickSpec spec) {
        pedestal.offer = pick(spec);
        refresh(pedestal);
        pedestal.text.text(text(player, pedestal));
        openPick(player, pedestal);
    }
}
