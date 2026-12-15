package moe.mchdf.util.shop;

import moe.mchdf.util.Maintenance;
import com.destroystokyo.paper.profile.PlayerProfile;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Mannequin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import moe.mchdf.util.custom.Bound;
import moe.mchdf.util.custom.CustomItem;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Keeps the shops and each player's weekly trade counts (saved in shops.db through {@link ShopStore}),
 * guards the shop NPCs, and opens a shop's trade window for a player.
 *
 * Each shop's NPC is a mannequin wearing the skin of the admin who made the shop.
 * Right-clicking it opens the shop; an admin's Shift+right-click opens its trade editor instead.
 *
 * A shop window is built per player, so each trade shows how many uses that player has left this week.
 * Weeks are ISO weeks in the server's time zone, starting Monday 00:00.
 */
public final class ShopManager implements Listener {

    public static final int MAX_NAME_LENGTH = 24;
    /** Limit on the typed name including MiniMessage tags. */
    public static final int MAX_RAW_NAME_LENGTH = 256;
    /** Names a shop can't take because /shop uses them as subcommands. */
    public static final Set<String> RESERVED_NAMES = Set.of("admin", "관리", "move", "이동");

    public static final String ADMIN_PERMISSION = "mcutil.shop.admin";

    private static final NamespacedKey SHOP_KEY = new NamespacedKey("mcutil", "shop");

    /** A shop window a player has open. {@code onClose} is set for an admin's preview. */
    private record OpenShop(List<Trade> trades, @Nullable Runnable onClose) {
        boolean preview() {
            return onClose != null;
        }
    }

    private final Plugin plugin;
    private final ShopStore store;
    private final Map<String, Shop> shops;
    private final Map<UUID, OpenShop> open = new HashMap<>();
    private String usageWeek;
    private final Map<UUID, Map<UUID, Integer>> usage;
    private @Nullable BiConsumer<Player, Shop> adminSneakClick;

    public ShopManager(Plugin plugin) throws SQLException {
        this.plugin = plugin;
        this.store = new ShopStore(plugin);
        try {
            this.usageWeek = currentWeek();
            this.shops = store.loadShops();
            this.usage = store.loadUsage(usageWeek);
        } catch (SQLException e) {
            store.close();
            throw e;
        }
    }

    /** Finishes pending database writes and closes the database. */
    public void close() {
        store.close();
    }

    // ---- shops -----------------------------------------------------------------------

    public Collection<Shop> shops() {
        return List.copyOf(shops.values());
    }

    public @Nullable Shop byId(String id) {
        return shops.get(id);
    }

    /** Finds a shop by its name without MiniMessage tags, ignoring case. */
    public @Nullable Shop byName(String name) {
        for (Shop shop : shops.values()) {
            if (shop.plainName().equalsIgnoreCase(name)) {
                return shop;
            }
        }
        return null;
    }

    /**
     * Why {@code name} (MiniMessage allowed) can't be used for a shop other than {@code self}, or null if it can.
     * Length, reserved words and duplicates are judged on the text without tags.
     */
    public @Nullable String checkName(String name, @Nullable Shop self) {
        String plain = Shop.plainName(name);
        if (plain.isEmpty()) {
            return "이름이 비어 있습니다.";
        }
        if (plain.length() > MAX_NAME_LENGTH) {
            return "이름은 색상 태그를 빼고 " + MAX_NAME_LENGTH + "자까지 쓸 수 있습니다.";
        }
        if (name.length() > MAX_RAW_NAME_LENGTH) {
            return "색상 태그가 너무 깁니다. 태그를 포함해 " + MAX_RAW_NAME_LENGTH + "자까지 쓸 수 있습니다.";
        }
        if (RESERVED_NAMES.contains(plain.toLowerCase(Locale.ROOT))) {
            return "'" + plain + "'은(는) 명령어에 쓰이는 단어라 이름으로 쓸 수 없습니다.";
        }
        Shop other = byName(plain);
        if (other != null && other != self) {
            return "같은 이름의 상점이 이미 있습니다.";
        }
        return null;
    }

    /**
     * Creates an empty shop whose NPC stands at {@code creator}'s position and wears their skin.
     * The name must pass {@link #checkName}.
     */
    public Shop create(String name, Player creator) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        Shop.Skin skin = new Shop.Skin(creator.getUniqueId(), creator.getName());
        Shop shop = new Shop(id, name, new ItemStack(Material.EMERALD), creator.getLocation(), null, skin, List.of());
        shops.put(id, shop);
        // The online player's own profile already carries their skin textures, so it shows right away.
        spawnNpc(shop, creator.getPlayerProfile());
        store.saveShop(shop);
        return shop;
    }

    public void rename(Shop shop, String name) {
        shop.name(name);
        Entity npc = npc(shop);
        if (npc != null) {
            npc.customName(shop.displayName());
        }
        store.saveShop(shop);
    }

    public void setIcon(Shop shop, ItemStack icon) {
        shop.icon(icon);
        store.saveShop(shop);
    }

    public void setTrades(Shop shop, List<Trade> trades) {
        shop.trades(trades);
        store.saveTrades(shop, shop.trades());
    }

    /** Moves the shop's NPC to {@code location}, spawning a new one if the old one is gone. */
    public void move(Shop shop, Location location) {
        Entity npc = npc(shop);
        if (npc != null) {
            npc.remove();
        }
        shop.location(location);
        spawnNpc(shop, null);
        store.saveShop(shop);
    }

    public void delete(Shop shop) {
        Entity npc = npc(shop);
        if (npc != null) {
            npc.remove();
        }
        shops.remove(shop.id());
        store.deleteShop(shop);
        // An NPC in an unloaded chunk is removed when its chunk loads (see onEntitiesLoad).
    }

    /** The shop's NPC if its chunk is loaded. */
    public @Nullable Entity npc(Shop shop) {
        UUID id = shop.npcId();
        return id == null ? null : Bukkit.getEntity(id);
    }

    /**
     * Spawns the shop's NPC: a mannequin (player model) that wears the shop's skin, stays put and can't be hurt.
     * Without {@code profile}, the skin is looked up from the skin owner's id and name.
     */
    private void spawnNpc(Shop shop, @Nullable PlayerProfile profile) {
        Location loc = shop.location();
        Shop.Skin skin = shop.skin();
        if (profile == null && skin != null) {
            profile = Bukkit.createProfile(skin.owner(), skin.name());
        }
        ResolvableProfile look = profile == null ? Mannequin.defaultProfile() : ResolvableProfile.resolvableProfile(profile);
        Mannequin npc = loc.getWorld().spawn(loc, Mannequin.class, m -> {
            m.setProfile(look);
            m.setImmovable(true);
            m.setInvulnerable(true);
            m.setSilent(true);
            m.setPersistent(true);
            m.customName(shop.displayName());
            m.setCustomNameVisible(true);
            m.setDescription(Component.text("상점", NamedTextColor.GRAY));
            m.getPersistentDataContainer().set(SHOP_KEY, PersistentDataType.STRING, shop.id());
        });
        shop.npcId(npc.getUniqueId());
    }

    private static @Nullable String shopIdOf(Entity entity) {
        return entity.getPersistentDataContainer().get(SHOP_KEY, PersistentDataType.STRING);
    }

    /**
     * Removes {@code entity} if it is a shop NPC whose shop is gone or has moved on to another NPC.
     * A shop villager from before NPCs were mannequins is swapped for a mannequin in the same spot.
     */
    private boolean removeIfOrphan(Entity entity) {
        String id = shopIdOf(entity);
        if (id == null) {
            return false;
        }
        Shop shop = shops.get(id);
        if (shop == null || !entity.getUniqueId().equals(shop.npcId())) {
            entity.remove();
            return true;
        }
        if (!(entity instanceof Mannequin)) {
            entity.remove();
            shop.location(entity.getLocation());
            spawnNpc(shop, null);
            store.saveShop(shop);
            return true;
        }
        return false;
    }

    /** Clears out stray shop NPCs in chunks that were loaded before the plugin started. */
    public void sweepOrphans() {
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                removeIfOrphan(entity);
            }
        }
    }

    // ---- trade windows ---------------------------------------------------------------

    /** Opens the shop for a player, with this week's remaining uses on each trade. */
    public void open(Player player, Shop shop) {
        if (Maintenance.blocks(player, Maintenance.Feature.SHOP)) {
            return;
        }
        if (shop.trades().isEmpty()) {
            player.sendMessage(Component.text("아직 거래가 없는 상점입니다.", NamedTextColor.RED));
            return;
        }
        rollWeek();
        Map<UUID, Integer> used = usage.getOrDefault(player.getUniqueId(), Map.of());
        List<MerchantRecipe> recipes = new ArrayList<>();
        for (Trade trade : shop.trades()) {
            recipes.add(recipe(trade, used.getOrDefault(trade.id(), 0), player));
        }
        openWindow(player, shop.displayName(), recipes, new OpenShop(shop.trades(), null));
    }

    /**
     * Shows {@code trades} as players would see them, without letting the viewer trade.
     * {@code onClose} runs on the next tick after the window closes.
     */
    public void openPreview(Player player, Component title, List<Trade> trades, Runnable onClose) {
        List<MerchantRecipe> recipes = new ArrayList<>();
        for (Trade trade : trades) {
            recipes.add(recipe(trade, 0, player));
        }
        openWindow(player, title.append(Component.text(" (미리 보기)", NamedTextColor.GRAY)), recipes, new OpenShop(trades, onClose));
    }

    /** Closes the trade windows (not editor previews) of players without maintenance bypass. Returns how many. */
    public int closeForMaintenance() {
        int closed = 0;
        for (Map.Entry<UUID, OpenShop> entry : List.copyOf(open.entrySet())) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && entry.getValue().onClose() == null
                    && !Maintenance.allows(player, Maintenance.Feature.SHOP)) {
                player.closeInventory();
                closed++;
            }
        }
        return closed;
    }

    private void openWindow(Player player, Component title, List<MerchantRecipe> recipes, OpenShop session) {
        Merchant merchant = Bukkit.createMerchant();
        merchant.setRecipes(recipes);
        MenuType.MERCHANT.builder()
                .merchant(merchant)
                .title(title)
                .checkReachable(false)
                .build(player)
                .open();
        // Recorded after opening: opening closes the previous window, which would clear it.
        open.put(player.getUniqueId(), session);
    }

    /** Whether the player has one of this plugin's shop windows open (the item guards let custom items in there). */
    public boolean isOpen(Player player) {
        return open.containsKey(player.getUniqueId());
    }

    /**
     * The trade as {@code viewer} sees it. Seals, shards and gacha items are bound to their owner, and the trade
     * window only takes a cost item that matches exactly, so those costs are shown bound to the viewer;
     * a custom item sold is bound to the buyer the same way.
     */
    private static MerchantRecipe recipe(Trade trade, int used, Player viewer) {
        int max = trade.limited() ? trade.weeklyLimit() : Integer.MAX_VALUE;
        MerchantRecipe recipe = new MerchantRecipe(personal(trade.result(), viewer), Math.min(used, max), max,
                false, 0, 0f, true);
        recipe.addIngredient(personal(trade.first(), viewer));
        if (trade.second() != null) {
            recipe.addIngredient(personal(trade.second(), viewer));
        }
        return recipe;
    }

    private static ItemStack personal(ItemStack item, Player viewer) {
        if (CustomItem.of(item) == null) {
            return item;
        }
        ItemStack bound = item.clone();
        Bound.bind(bound, viewer.getUniqueId(), viewer.getName());
        return bound;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPurchase(PlayerPurchaseEvent event) {
        Player player = event.getPlayer();
        OpenShop session = open.get(player.getUniqueId());
        if (session == null || !(player.getOpenInventory().getTopInventory() instanceof MerchantInventory inv)) {
            return;
        }
        if (session.preview()) {
            event.setCancelled(true);
            return;
        }
        int index = inv.getSelectedRecipeIndex();
        if (index < 0 || index >= session.trades().size()) {
            return;
        }
        Trade trade = session.trades().get(index);
        rollWeek();
        Map<UUID, Integer> used = usage.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
        int count = used.getOrDefault(trade.id(), 0);
        if (trade.limited() && count >= trade.weeklyLimit()) {
            event.setCancelled(true);
            player.sendMessage(Component.text("이번 주에 이 거래를 할 수 있는 횟수를 다 썼습니다.", NamedTextColor.RED));
            return;
        }
        used.put(trade.id(), count + 1);
        store.addUse(usageWeek, player.getUniqueId(), trade.id());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPreviewClick(InventoryClickEvent event) {
        OpenShop session = open.get(event.getWhoClicked().getUniqueId());
        // Raw slot 2 is the result slot of a trade window.
        if (session != null && session.preview()
                && event.getView().getTopInventory() instanceof MerchantInventory
                && event.getRawSlot() == 2) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getView().getTopInventory() instanceof MerchantInventory)) {
            return;
        }
        OpenShop session = open.remove(event.getPlayer().getUniqueId());
        if (session != null && session.onClose() != null) {
            plugin.getServer().getScheduler().runTask(plugin, session.onClose());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
    }

    // ---- NPC guard -------------------------------------------------------------------

    /** What an admin's Shift+right-click on a shop NPC opens (the trade editor). */
    public void onAdminSneakClick(BiConsumer<Player, Shop> handler) {
        this.adminSneakClick = handler;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEntityEvent event) {
        Entity entity = event.getRightClicked();
        String id = shopIdOf(entity);
        if (id == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND || removeIfOrphan(entity)) {
            return;
        }
        Player player = event.getPlayer();
        Shop shop = shops.get(id);
        if (player.isSneaking() && player.hasPermission(ADMIN_PERMISSION) && adminSneakClick != null) {
            adminSneakClick.accept(player, shop);
        } else if (player.hasPermission("mcutil.shop")) {
            open(player, shop);
        }
    }

    /** Clicking a precise spot on an entity comes first; keep it from reaching the NPC as well. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteractAt(PlayerInteractAtEntityEvent event) {
        if (shopIdOf(event.getRightClicked()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        // /kill stays allowed so an admin can clear an NPC by hand; /shop move brings it back.
        if (event.getCause() != EntityDamageEvent.DamageCause.KILL && shopIdOf(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            removeIfOrphan(entity);
        }
    }

    // ---- weeks -----------------------------------------------------------------------

    /** Starts a fresh count when a new week begins. */
    private void rollWeek() {
        String week = currentWeek();
        if (!week.equals(usageWeek)) {
            usageWeek = week;
            usage.clear();
            store.clearUsageBefore(week);
        }
    }

    private static String currentWeek() {
        LocalDate today = LocalDate.now();
        return today.get(IsoFields.WEEK_BASED_YEAR) + "-W" + today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }
}
