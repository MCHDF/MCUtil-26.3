package moe.mchdf.util.command;

import moe.mchdf.util.Maintenance;
import moe.mchdf.util.custom.Backpacks;
import moe.mchdf.util.custom.Bound;
import moe.mchdf.util.custom.CustomItem;
import moe.mchdf.util.custom.GuardianSpirit;
import moe.mchdf.util.custom.Keys;
import moe.mchdf.util.dungeon.Dungeons;
import moe.mchdf.util.gacha.Tier;
import moe.mchdf.util.store.PlayerStore;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * /shard (/조각): takes gacha items apart into shards and trades 240 shards for a mythic item of the player's choice.
 *
 * The window's top five rows take the items; nothing happens until the confirm button is pressed, and closing the
 * window gives everything back. A batch with a legendary or mythic item asks once more. Rare items give 1 shard,
 * epic 4, legendary 16, mythic 64; common items, return feathers, seals and shards can't be taken apart.
 * Taking a persistent item apart also takes it off the player's record, so the next one pulled is an item again.
 */
public final class ShardCommand implements TabExecutor, Listener {

    private static final int INPUT_SLOTS = 45;
    private static final int CANCEL_SLOT = 45;
    private static final int MYTHIC_SLOT = 49;
    private static final int CONFIRM_SLOT = 53;
    private static final int[] CHOICE_SLOTS = {11, 13, 15};
    private static final List<CustomItem> MYTHICS = List.of(CustomItem.MENDING_CHARM, CustomItem.IMMORTAL_CHARM,
            CustomItem.GUARDIAN_SPIRIT);
    private static final Sound DISMANTLE_SOUND = Sound.sound(Key.key("block.grindstone.use"), Sound.Source.PLAYER, 1f, 1.2f);
    private static final Sound MYTHIC_SOUND = Sound.sound(Key.key("ui.toast.challenge_complete"), Sound.Source.PLAYER, 0.8f, 1f);

    private final Plugin plugin;
    private final PlayerStore store;

    public ShardCommand(Plugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    /** The dismantle window. {@code armed} is set once the player has been asked again about a legendary or mythic. */
    private static final class DismantleMenu implements InventoryHolder {
        private Inventory inventory;
        private boolean armed;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    /** The mythic choice window; {@code choices[i]} is what {@link #CHOICE_SLOTS}[i] gives. */
    private static final class MythicMenu implements InventoryHolder {
        private Inventory inventory;
        private final List<CustomItem> choices = new ArrayList<>();

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        if (Dungeons.inDungeon(player)) {
            player.sendMessage(Component.text("던전 안에서는 조각 화면을 열 수 없어요.", NamedTextColor.RED));
            return true;
        }
        if (Maintenance.blocks(player, Maintenance.Feature.SHARD)) {
            return true;
        }
        openDismantle(player);
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        return List.of();
    }

    /**
     * Closes the shard windows of players without maintenance bypass; closing gives back what was put in.
     * Returns how many were closed.
     */
    public int closeForMaintenance() {
        int closed = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            Object holder = player.getOpenInventory().getTopInventory().getHolder(false);
            if ((holder instanceof DismantleMenu || holder instanceof MythicMenu)
                    && !Maintenance.allows(player, Maintenance.Feature.SHARD)) {
                player.closeInventory();
                closed++;
            }
        }
        return closed;
    }

    // ---- dismantle window ------------------------------------------------------------

    private void openDismantle(Player player) {
        DismantleMenu menu = new DismantleMenu();
        menu.inventory = Bukkit.createInventory(menu, 54, Component.text("조각 분해"));
        for (int slot = INPUT_SLOTS; slot < 54; slot++) {
            menu.inventory.setItem(slot, button(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY));
        }
        menu.inventory.setItem(CANCEL_SLOT, button(Material.BARRIER, "취소", NamedTextColor.RED,
                "넣은 아이템을 모두 돌려받고 닫아요."));
        drawButtons(player, menu);
        player.openInventory(menu.inventory);
    }

    private void drawButtons(Player player, DismantleMenu menu) {
        int shards = shardCount(player);
        menu.inventory.setItem(MYTHIC_SLOT, button(shards >= CustomItem.SHARDS_FOR_MYTHIC ? Material.NETHER_STAR
                        : Material.PRISMARINE_SHARD, "내 조각: " + shards + " / " + CustomItem.SHARDS_FOR_MYTHIC,
                NamedTextColor.AQUA,
                "조각 " + CustomItem.SHARDS_FOR_MYTHIC + "개로 신화 아이템 하나를 골라 받아요.",
                shards >= CustomItem.SHARDS_FOR_MYTHIC ? "클릭하면 고르는 화면이 열려요." : "인벤토리에 있는 조각만 세요.",
                "희귀 1 · 영웅 4 · 전설 16 · 신화 64"));
        menu.inventory.setItem(CONFIRM_SLOT, menu.armed
                ? button(Material.RED_DYE, "한 번 더 누르면 분해해요", NamedTextColor.RED,
                "전설·신화 아이템이 들어 있어요.", "분해한 아이템은 되돌릴 수 없어요.")
                : button(Material.LIME_DYE, "분해하기", NamedTextColor.GREEN,
                "위 칸에 넣은 아이템을 조각으로 바꿔요.", "분해한 아이템은 되돌릴 수 없어요."));
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder(false);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (holder instanceof MythicMenu menu) {
            event.setCancelled(true);
            choose(player, menu, event.getRawSlot());
            return;
        }
        if (!(holder instanceof DismantleMenu menu)) {
            return;
        }
        int raw = event.getRawSlot();
        if (raw >= INPUT_SLOTS && raw < 54) {
            event.setCancelled(true);
            switch (raw) {
                case CANCEL_SLOT -> player.closeInventory();
                case MYTHIC_SLOT -> openMythic(player);
                case CONFIRM_SLOT -> confirm(player, menu);
                default -> {
                }
            }
            return;
        }
        if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return;
        }
        // What this click would put into the window.
        List<ItemStack> entering = new ArrayList<>();
        if (raw >= 0 && raw < INPUT_SLOTS) {
            entering.add(event.getCursor());
            if (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0) {
                entering.add(player.getInventory().getItem(event.getHotbarButton()));
            } else if (event.getClick() == ClickType.SWAP_OFFHAND) {
                entering.add(player.getInventory().getItemInOffHand());
            }
        } else if (event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            entering.add(event.getCurrentItem());
        }
        for (ItemStack item : entering) {
            String refusal = item == null || item.isEmpty() ? null : refusal(player, item);
            if (refusal != null) {
                event.setCancelled(true);
                player.sendActionBar(Component.text(refusal, NamedTextColor.RED));
                return;
            }
        }
        disarm(player, menu);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder(false);
        if (holder instanceof MythicMenu) {
            event.setCancelled(true);
            return;
        }
        if (!(holder instanceof DismantleMenu menu) || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        boolean intoInput = false;
        for (int raw : event.getRawSlots()) {
            if (raw >= INPUT_SLOTS && raw < 54) {
                event.setCancelled(true);
                return;
            }
            intoInput |= raw < INPUT_SLOTS;
        }
        if (intoInput) {
            String refusal = refusal(player, event.getOldCursor());
            if (refusal != null) {
                event.setCancelled(true);
                player.sendActionBar(Component.text(refusal, NamedTextColor.RED));
                return;
            }
            disarm(player, menu);
        }
    }

    /** Changing the batch takes back the "press again" state, so the second press always confirms what was shown. */
    private void disarm(Player player, DismantleMenu menu) {
        if (menu.armed) {
            menu.armed = false;
            drawButtons(player, menu);
        }
    }

    /** Why the item can't be taken apart, or null when it can. */
    private @Nullable String refusal(Player player, ItemStack item) {
        CustomItem custom = CustomItem.of(item);
        if (custom == null) {
            return "가챠 아이템만 분해할 수 있어요.";
        }
        if (custom == CustomItem.RETURN_FEATHER) {
            return "귀환의 깃털은 던전에서도 나오는 아이템이라 분해할 수 없어요.";
        }
        if (custom.shards() <= 0) {
            return custom.tier == Tier.COMMON ? "일반 등급은 분해할 수 없어요." : custom.label + "은(는) 분해할 수 없어요.";
        }
        if (Bound.isOthers(item, player)) {
            return "다른 사람에게 귀속된 아이템이에요.";
        }
        if (custom == CustomItem.BACKPACK) {
            if (!Backpacks.isCurrent(store, item)) {
                return "각인 목록에 없는 배낭이라 분해할 수 없어요.";
            }
            if (!Backpacks.isEmpty(store, item)) {
                return "배낭을 비워야 분해할 수 있어요.";
            }
        }
        if (custom == CustomItem.EXPERIENCE_JAR
                && item.getPersistentDataContainer().getOrDefault(Keys.STORED_XP, PersistentDataType.INTEGER, 0) > 0) {
            return "경험치 보관 병을 비워야 분해할 수 있어요.";
        }
        if (custom == CustomItem.CAPTURE_ORB && item.getPersistentDataContainer().has(Keys.CAPTURED_NAME)) {
            return "포획 구슬의 동물을 풀어 줘야 분해할 수 있어요.";
        }
        return null;
    }

    private void confirm(Player player, DismantleMenu menu) {
        Inventory inventory = menu.inventory;
        boolean any = false;
        boolean precious = false;
        for (int slot = 0; slot < INPUT_SLOTS; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.isEmpty()) {
                continue;
            }
            String refusal = refusal(player, item);
            if (refusal != null) {
                player.sendMessage(Component.text(refusal, NamedTextColor.RED));
                return;
            }
            any = true;
            Tier tier = CustomItem.of(item).tier;
            precious |= tier == Tier.LEGENDARY || tier == Tier.MYTHIC;
        }
        if (!any) {
            player.sendActionBar(Component.text("분해할 아이템을 위 칸에 넣으세요.", NamedTextColor.YELLOW));
            return;
        }
        if (precious && !menu.armed) {
            menu.armed = true;
            drawButtons(player, menu);
            player.sendMessage(Component.text("전설·신화 아이템이 들어 있어요. 정말 분해하려면 분해 버튼을 한 번 더 누르세요.",
                    NamedTextColor.RED));
            return;
        }
        UUID id = player.getUniqueId();
        int shards = 0;
        StringBuilder log = new StringBuilder();
        for (int slot = 0; slot < INPUT_SLOTS; slot++) {
            ItemStack item = inventory.getItem(slot);
            CustomItem custom = CustomItem.of(item);
            if (custom == null) {
                continue;
            }
            int amount = item.getAmount();
            shards += custom.shards() * amount;
            if (custom.persistent) {
                store.setOwned(id, custom, Math.max(0, store.owned(id, custom) - amount));
            }
            if (custom == CustomItem.BACKPACK) {
                UUID owner = Bound.owner(item);
                Backpacks.revoke(store, owner == null ? id : owner, Backpacks.slot(item));
            } else if (custom == CustomItem.GUARDIAN_SPIRIT) {
                GuardianSpirit.dismiss(player);
            }
            inventory.setItem(slot, null);
            log.append(log.isEmpty() ? "" : ", ").append(custom.id).append(" x").append(amount);
        }
        menu.armed = false;
        plugin.getLogger().info("Shards: " + player.getName() + " dismantled " + log + " for " + shards + " shards");
        List<ItemStack> stacks = new ArrayList<>();
        for (int left = shards; left > 0; left -= 64) {
            stacks.add(CustomItem.SHARD.createFor(player, Math.min(64, left)));
        }
        store.give(player, stacks.toArray(ItemStack[]::new));
        player.playSound(DISMANTLE_SOUND, Sound.Emitter.self());
        player.sendMessage(Component.text("아이템을 분해해 조각 " + shards + "개를 받았어요.", NamedTextColor.GREEN));
        drawButtons(player, menu);
    }

    /** Closing (or being moved to another window) gives back whatever wasn't taken apart. */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof DismantleMenu menu)
                || !(event.getPlayer() instanceof Player player)) {
            return;
        }
        List<ItemStack> back = new ArrayList<>();
        for (int slot = 0; slot < INPUT_SLOTS; slot++) {
            ItemStack item = menu.inventory.getItem(slot);
            if (item != null && !item.isEmpty()) {
                back.add(item);
                menu.inventory.setItem(slot, null);
            }
        }
        if (!back.isEmpty()) {
            store.give(player, back.toArray(ItemStack[]::new));
        }
    }

    // ---- mythic choice ---------------------------------------------------------------

    private void openMythic(Player player) {
        int shards = shardCount(player);
        if (shards < CustomItem.SHARDS_FOR_MYTHIC) {
            player.sendMessage(Component.text("조각이 " + (CustomItem.SHARDS_FOR_MYTHIC - shards) + "개 더 필요해요. (인벤토리의 조각 "
                    + shards + " / " + CustomItem.SHARDS_FOR_MYTHIC + ")", NamedTextColor.YELLOW));
            return;
        }
        MythicMenu menu = new MythicMenu();
        for (CustomItem mythic : MYTHICS) {
            if (store.owned(player.getUniqueId(), mythic) < mythic.keepLimit()) {
                menu.choices.add(mythic);
            }
        }
        if (menu.choices.isEmpty()) {
            player.sendMessage(Component.text("신화 아이템 3종을 이미 모두 가지고 있어요.", NamedTextColor.YELLOW));
            return;
        }
        menu.inventory = Bukkit.createInventory(menu, 27, Component.text("신화 선택 · 조각 " + CustomItem.SHARDS_FOR_MYTHIC + "개"));
        for (int slot = 0; slot < 27; slot++) {
            menu.inventory.setItem(slot, button(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.GRAY));
        }
        for (int i = 0; i < menu.choices.size(); i++) {
            menu.inventory.setItem(CHOICE_SLOTS[i], menu.choices.get(i).create(1));
        }
        // Opening it closes the dismantle window, which hands back what was in it.
        player.openInventory(menu.inventory);
    }

    private void choose(Player player, MythicMenu menu, int rawSlot) {
        CustomItem choice = null;
        for (int i = 0; i < menu.choices.size(); i++) {
            if (CHOICE_SLOTS[i] == rawSlot) {
                choice = menu.choices.get(i);
            }
        }
        if (choice == null) {
            return;
        }
        UUID id = player.getUniqueId();
        if (store.owned(id, choice) >= choice.keepLimit()) {
            player.closeInventory();
            player.sendMessage(Component.text("이미 가지고 있는 신화 아이템이에요.", NamedTextColor.RED));
            return;
        }
        if (!takeShards(player, CustomItem.SHARDS_FOR_MYTHIC)) {
            player.closeInventory();
            player.sendMessage(Component.text("조각이 부족해요.", NamedTextColor.RED));
            return;
        }
        store.setOwned(id, choice, store.owned(id, choice) + 1);
        store.give(player, choice.createFor(player, 1));
        plugin.getLogger().info("Shards: " + player.getName() + " traded " + CustomItem.SHARDS_FOR_MYTHIC + " shards for "
                + choice.id);
        player.closeInventory();
        player.playSound(MYTHIC_SOUND, Sound.Emitter.self());
        player.sendMessage(Component.text("조각 " + CustomItem.SHARDS_FOR_MYTHIC + "개로 ", NamedTextColor.GREEN)
                .append(Component.text(choice.label, NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.text("을(를) 받았어요!", NamedTextColor.GREEN)));
    }

    // ---- shards in the inventory -----------------------------------------------------

    private static boolean ownShard(Player player, @Nullable ItemStack item) {
        return CustomItem.SHARD.is(item) && !Bound.isOthers(item, player);
    }

    private static int shardCount(Player player) {
        int total = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (ownShard(player, item)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    /** Takes exactly {@code amount} of the player's shards, or nothing (and returns false) when there are fewer. */
    private static boolean takeShards(Player player, int amount) {
        if (shardCount(player) < amount) {
            return false;
        }
        PlayerInventory inventory = player.getInventory();
        int left = amount;
        for (int slot = 0; slot < 36 && left > 0; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (!ownShard(player, item)) {
                continue;
            }
            int taken = Math.min(left, item.getAmount());
            item.subtract(taken);
            inventory.setItem(slot, item.isEmpty() ? null : item);
            left -= taken;
        }
        return true;
    }

    private static ItemStack button(Material material, String name, TextColor color, String... lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lines);
        });
        return item;
    }
}
