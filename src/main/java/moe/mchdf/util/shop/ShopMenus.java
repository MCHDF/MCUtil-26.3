package moe.mchdf.util.shop;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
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
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The admin screens behind /shop admin:
 * <ul>
 *   <li>the shop list (left: edit trades, shift+left: rename and set icon, right: go to the NPC,
 *       shift+right: delete, "+ 새 상점": create one where you stand);</li>
 *   <li>the trade editor, laid out in columns: one column is one trade, top to bottom result,
 *       ingredient 1, ingredient 2, delete, weekly limit, with the buttons on the bottom row.
 *       Items put in are copies, so the admin keeps the originals;</li>
 *   <li>the delete confirmation.</li>
 * </ul>
 */
public final class ShopMenus implements Listener {

    private static final int LIST_PER_PAGE = 45;
    private static final int COLUMNS = 9;
    private static final int MAX_LIMIT = 999;

    private static final int ROW_RESULT = 0;
    private static final int ROW_FIRST = 1;
    private static final int ROW_SECOND = 2;
    private static final int ROW_DELETE = 3;
    private static final int ROW_LIMIT = 4;

    private static final int SLOT_PREV = 45;
    private static final int SLOT_INFO = 47;
    private static final int SLOT_PREVIEW = 49;
    private static final int SLOT_SAVE = 51;
    private static final int SLOT_CANCEL = 52;
    private static final int SLOT_NEXT = 53;
    private static final int SLOT_CLOSE = 49;

    private static final Component NAME_HINT = Component.text("MiniMessage 색상을 쓸 수 있습니다. 예: <gold><bold>광물 상점",
            NamedTextColor.GRAY);

    private final Plugin plugin;
    private final ShopManager shops;
    private final ChatPrompt prompt;

    public ShopMenus(Plugin plugin, ShopManager shops, ChatPrompt prompt) {
        this.plugin = plugin;
        this.shops = shops;
        this.prompt = prompt;
    }

    // ---- shop list -------------------------------------------------------------------

    private final class ListMenu implements InventoryHolder {
        final Inventory inventory = Bukkit.createInventory(this, 54, Component.text("상점 관리"));
        final Shop[] slots = new Shop[LIST_PER_PAGE];
        int addSlot = -1;
        int page;
        int pages;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public void openList(Player player, int page) {
        ListMenu menu = new ListMenu();
        List<Shop> all = new ArrayList<>(shops.shops());
        // One more entry than there are shops: the "+ 새 상점" button comes right after the last shop.
        menu.pages = all.size() / LIST_PER_PAGE + 1;
        menu.page = Math.clamp(page, 0, menu.pages - 1);
        int start = menu.page * LIST_PER_PAGE;
        for (int i = 0; i < LIST_PER_PAGE; i++) {
            int index = start + i;
            if (index < all.size()) {
                Shop shop = all.get(index);
                menu.slots[i] = shop;
                menu.inventory.setItem(i, shopIcon(shop));
            } else if (index == all.size()) {
                menu.addSlot = i;
                menu.inventory.setItem(i, button(Material.LIME_DYE, "+ 새 상점", NamedTextColor.GREEN,
                        "채팅으로 이름을 정하면 내 위치에", "내 모습을 한 상점 NPC가 생깁니다."));
            }
        }
        fillRow(menu.inventory, 5);
        if (menu.page > 0) {
            menu.inventory.setItem(SLOT_PREV, button(Material.ARROW, "◀ 이전", NamedTextColor.WHITE));
        }
        menu.inventory.setItem(SLOT_CLOSE, button(Material.BARRIER, "닫기", NamedTextColor.WHITE));
        if (menu.page < menu.pages - 1) {
            menu.inventory.setItem(SLOT_NEXT, button(Material.ARROW, "다음 ▶", NamedTextColor.WHITE));
        }
        player.openInventory(menu.inventory);
    }

    private static ItemStack shopIcon(Shop shop) {
        ItemStack icon = shop.icon();
        Location loc = shop.location();
        icon.editMeta(meta -> {
            meta.displayName(shop.displayName().colorIfAbsent(NamedTextColor.YELLOW)
                    .decorationIfAbsent(TextDecoration.BOLD, TextDecoration.State.TRUE)
                    .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            meta.lore(List.of(
                    plain("거래 " + shop.trades().size() + "개", NamedTextColor.GRAY),
                    plain(String.format("%s %d, %d, %d", loc.getWorld().getName(),
                            loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()), NamedTextColor.GRAY),
                    Component.empty(),
                    plain("좌클릭: 거래 편집", NamedTextColor.WHITE),
                    plain("Shift+좌클릭: 이름 바꾸기 (손에 든 아이템이 아이콘)", NamedTextColor.WHITE),
                    plain("우클릭: 상점 NPC에게 이동", NamedTextColor.WHITE),
                    plain("Shift+우클릭: 상점 삭제", NamedTextColor.RED)));
        });
        return icon;
    }

    private void clickList(Player player, ListMenu menu, int raw, ClickType click) {
        if (raw == SLOT_PREV && menu.page > 0) {
            openList(player, menu.page - 1);
        } else if (raw == SLOT_NEXT && menu.page < menu.pages - 1) {
            openList(player, menu.page + 1);
        } else if (raw == SLOT_CLOSE) {
            player.closeInventory();
        } else if (raw == menu.addSlot) {
            askNewShop(player);
        } else if (raw >= 0 && raw < LIST_PER_PAGE && menu.slots[raw] != null) {
            Shop shop = menu.slots[raw];
            switch (click) {
                case LEFT -> openEditor(player, shop);
                case SHIFT_LEFT -> askRename(player, shop, menu.page);
                case RIGHT -> goTo(player, shop);
                case SHIFT_RIGHT -> openConfirm(player, shop, menu.page);
                default -> {
                }
            }
        }
    }

    private void askNewShop(Player player) {
        player.closeInventory();
        player.sendMessage(Component.text("새 상점 이름을 채팅으로 입력하세요. (그만두려면 '" + ChatPrompt.CANCEL + "')",
                NamedTextColor.GOLD));
        player.sendMessage(NAME_HINT);
        prompt.ask(player, name -> {
            if (name.equals(ChatPrompt.CANCEL)) {
                player.sendMessage(Component.text("상점 만들기를 그만뒀습니다.", NamedTextColor.GRAY));
                openList(player, 0);
                return;
            }
            String problem = shops.checkName(name, null);
            if (problem != null) {
                player.sendMessage(Component.text(problem, NamedTextColor.RED));
                askNewShop(player);
                return;
            }
            Shop shop = shops.create(name, player);
            player.sendMessage(Component.text("'", NamedTextColor.GREEN).append(shop.displayName())
                    .append(Component.text("' 상점을 만들었습니다. 상점 아이콘을 눌러 거래를 넣으세요.")));
            openList(player, Integer.MAX_VALUE);
        });
    }

    private void askRename(Player player, Shop shop, int page) {
        player.closeInventory();
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!hand.isEmpty()) {
            shops.setIcon(shop, hand);
            player.sendMessage(Component.text("아이콘을 손에 든 아이템으로 바꿨습니다.", NamedTextColor.GREEN));
        }
        player.sendMessage(Component.text("'" + shop.plainName() + "'의 새 이름을 채팅으로 입력하세요. (이름은 그대로 두려면 '-', 그만두려면 '"
                + ChatPrompt.CANCEL + "')", NamedTextColor.GOLD));
        // Clicking puts the current name, tags included, into the chat box to edit.
        player.sendMessage(NAME_HINT.append(Component.text("  [지금 이름 고쳐 쓰기]", NamedTextColor.AQUA)
                .hoverEvent(HoverEvent.showText(Component.text(shop.name())))
                .clickEvent(ClickEvent.suggestCommand(shop.name()))));
        prompt.ask(player, name -> {
            if (shops.byId(shop.id()) == null) {
                player.sendMessage(Component.text("그사이 상점이 삭제됐습니다.", NamedTextColor.RED));
            } else if (name.equals("-") || name.equals(ChatPrompt.CANCEL)) {
                player.sendMessage(Component.text("이름은 그대로 뒀습니다.", NamedTextColor.GRAY));
            } else {
                String problem = shops.checkName(name, shop);
                if (problem != null) {
                    player.sendMessage(Component.text(problem, NamedTextColor.RED));
                    askRename(player, shop, page);
                    return;
                }
                shops.rename(shop, name);
                player.sendMessage(Component.text("상점 이름을 '", NamedTextColor.GREEN).append(shop.displayName())
                        .append(Component.text("'(으)로 바꿨습니다.")));
            }
            openList(player, page);
        });
    }

    private void goTo(Player player, Shop shop) {
        player.closeInventory();
        Entity npc = shops.npc(shop);
        player.teleportAsync(npc != null ? npc.getLocation() : shop.location());
        player.sendMessage(Component.text("'" + shop.plainName() + "' 상점으로 이동합니다.", NamedTextColor.GOLD));
    }

    // ---- delete confirmation ---------------------------------------------------------

    private static final int SLOT_CONFIRM_DELETE = 11;
    private static final int SLOT_CONFIRM_KEEP = 15;

    private final class ConfirmMenu implements InventoryHolder {
        final Shop shop;
        final int page;
        final Inventory inventory;

        ConfirmMenu(Shop shop, int page) {
            this.shop = shop;
            this.page = page;
            this.inventory = Bukkit.createInventory(this, 27, Component.text("'").append(shop.displayName()).append(Component.text("' 상점을 삭제할까요?")));
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private void openConfirm(Player player, Shop shop, int page) {
        ConfirmMenu menu = new ConfirmMenu(shop, page);
        ItemStack filler = filler();
        for (int i = 0; i < 27; i++) {
            menu.inventory.setItem(i, filler);
        }
        menu.inventory.setItem(SLOT_CONFIRM_DELETE, button(Material.RED_CONCRETE, "삭제", NamedTextColor.RED,
                "상점과 상점 NPC, 거래가 모두 사라집니다."));
        menu.inventory.setItem(13, shopIcon(shop));
        menu.inventory.setItem(SLOT_CONFIRM_KEEP, button(Material.LIGHT_GRAY_CONCRETE, "취소", NamedTextColor.WHITE));
        player.openInventory(menu.inventory);
    }

    private void clickConfirm(Player player, ConfirmMenu menu, int raw) {
        if (raw == SLOT_CONFIRM_DELETE) {
            if (shops.byId(menu.shop.id()) != null) {
                shops.delete(menu.shop);
                player.sendMessage(Component.text("'" + menu.shop.plainName() + "' 상점을 삭제했습니다.", NamedTextColor.GREEN));
            }
            openList(player, menu.page);
        } else if (raw == SLOT_CONFIRM_KEEP) {
            openList(player, menu.page);
        }
    }

    // ---- trade editor ----------------------------------------------------------------

    /** A trade being edited; any part may still be missing. */
    private static final class Draft {
        final UUID id;
        ItemStack result;
        ItemStack first;
        ItemStack second;
        int limit;

        Draft(UUID id, ItemStack result, ItemStack first, ItemStack second, int limit) {
            this.id = id;
            this.result = result;
            this.first = first;
            this.second = second;
            this.limit = limit;
        }

        static Draft empty() {
            return new Draft(UUID.randomUUID(), null, null, null, 0);
        }

        boolean isEmpty() {
            return result == null && first == null && second == null;
        }

        ItemStack get(int row) {
            return switch (row) {
                case ROW_RESULT -> result;
                case ROW_FIRST -> first;
                default -> second;
            };
        }

        void set(int row, ItemStack item) {
            switch (row) {
                case ROW_RESULT -> result = item;
                case ROW_FIRST -> first = item;
                default -> second = item;
            }
        }
    }

    private final class Editor implements InventoryHolder {
        final Shop shop;
        final List<Draft> drafts = new ArrayList<>();
        final Inventory inventory;
        int page;
        /** Set while the editor hands over to another screen, so closing it doesn't count as leaving. */
        boolean switching;

        Editor(Shop shop) {
            this.shop = shop;
            this.inventory = Bukkit.createInventory(this, 54, shop.displayName().append(Component.text(" · 거래 편집")));
            for (Trade trade : shop.trades()) {
                drafts.add(new Draft(trade.id(), trade.result(), trade.first(), trade.second(), trade.weeklyLimit()));
            }
        }

        /** Pages that hold trades, plus one with room for a new trade. */
        int pages() {
            int last = drafts.size() - 1;
            while (last >= 0 && drafts.get(last).isEmpty()) {
                last--;
            }
            return (last + 1) / COLUMNS + 1;
        }

        Draft draft(int index) {
            while (drafts.size() <= index) {
                drafts.add(Draft.empty());
            }
            return drafts.get(index);
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    /** Opens the trade editor for {@code shop}; also reached by an admin's Shift+right-click on its NPC. */
    public void openEditor(Player player, Shop shop) {
        Editor editor = new Editor(shop);
        render(editor);
        player.openInventory(editor.inventory);
    }

    private void render(Editor editor) {
        Inventory inv = editor.inventory;
        int pages = editor.pages();
        editor.page = Math.clamp(editor.page, 0, pages - 1);
        ItemStack filler = filler();
        for (int col = 0; col < COLUMNS; col++) {
            int index = editor.page * COLUMNS + col;
            Draft draft = index < editor.drafts.size() ? editor.drafts.get(index) : null;
            for (int row = ROW_RESULT; row <= ROW_SECOND; row++) {
                ItemStack item = draft == null ? null : draft.get(row);
                inv.setItem(row * COLUMNS + col, item == null ? null : item.clone());
            }
            if (draft == null || draft.isEmpty()) {
                inv.setItem(ROW_DELETE * COLUMNS + col, filler);
                inv.setItem(ROW_LIMIT * COLUMNS + col, filler);
            } else {
                inv.setItem(ROW_DELETE * COLUMNS + col, button(Material.RED_STAINED_GLASS_PANE,
                        (index + 1) + "번 거래 삭제", NamedTextColor.RED, "뒤의 거래가 한 칸씩 앞으로 옵니다."));
                inv.setItem(ROW_LIMIT * COLUMNS + col, limitItem(draft.limit));
            }
        }
        fillRow(inv, 5);
        if (editor.page > 0) {
            inv.setItem(SLOT_PREV, button(Material.ARROW, "◀ 이전", NamedTextColor.WHITE));
        }
        inv.setItem(SLOT_INFO, infoItem(editor, pages));
        inv.setItem(SLOT_PREVIEW, button(Material.SPYGLASS, "미리 보기", NamedTextColor.AQUA,
                "저장하기 전에 플레이어가 볼 거래창을 확인합니다."));
        inv.setItem(SLOT_SAVE, button(Material.LIME_CONCRETE, "저장", NamedTextColor.GREEN,
                "상점에 바로 반영하고 목록으로 돌아갑니다."));
        inv.setItem(SLOT_CANCEL, button(Material.RED_CONCRETE, "취소", NamedTextColor.RED,
                "고친 내용을 버리고 목록으로 돌아갑니다."));
        if (editor.page < pages - 1) {
            inv.setItem(SLOT_NEXT, button(Material.ARROW, "다음 ▶", NamedTextColor.WHITE));
        }
    }

    private static ItemStack limitItem(int limit) {
        return button(Material.CLOCK, limit == 0 ? "주간 한도: 무제한" : "주간 한도: " + limit + "회",
                NamedTextColor.YELLOW,
                "한 플레이어가 일주일에 할 수 있는 횟수입니다.",
                "좌클릭 +1, 우클릭 −1, Shift+클릭 ±10",
                "0이면 무제한입니다. 월요일 0시에 초기화됩니다.");
    }

    private static ItemStack infoItem(Editor editor, int pages) {
        Location loc = editor.shop.location();
        return button(Material.NAME_TAG, "상점 정보", NamedTextColor.WHITE,
                "이름: " + editor.shop.plainName(),
                String.format("위치: %s %d, %d, %d", loc.getWorld().getName(),
                        loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()),
                "쪽: " + (editor.page + 1) + "/" + pages,
                "",
                "세로 한 줄이 거래 하나: 결과 · 재료 1 · 재료 2",
                "아이템을 칸에 놓으면 복사본만 들어갑니다.",
                "칸 좌클릭 +1, 우클릭 −1, Shift+클릭 ±10, Q: 비우기");
    }

    private void clickEditor(Player player, Editor editor, InventoryClickEvent event) {
        int raw = event.getRawSlot();
        int row = raw / COLUMNS;
        int col = raw % COLUMNS;
        int index = editor.page * COLUMNS + col;
        ClickType click = event.getClick();
        switch (row) {
            case ROW_RESULT, ROW_FIRST, ROW_SECOND -> editItem(editor.draft(index), row, click, event.getCursor());
            case ROW_DELETE -> {
                if (index < editor.drafts.size() && !editor.drafts.get(index).isEmpty()) {
                    editor.drafts.remove(index);
                }
            }
            case ROW_LIMIT -> {
                if (index < editor.drafts.size() && !editor.drafts.get(index).isEmpty()) {
                    Draft draft = editor.drafts.get(index);
                    draft.limit = Math.clamp(draft.limit + delta(click), 0, MAX_LIMIT);
                }
            }
            default -> {
                switch (raw) {
                    case SLOT_PREV -> editor.page--;
                    case SLOT_NEXT -> editor.page++;
                    case SLOT_PREVIEW -> {
                        preview(player, editor);
                        return;
                    }
                    case SLOT_SAVE -> {
                        save(player, editor);
                        return;
                    }
                    case SLOT_CANCEL -> {
                        editor.switching = true;
                        player.sendMessage(Component.text("고친 내용을 버리고 나왔습니다.", NamedTextColor.GRAY));
                        openList(player, 0);
                        return;
                    }
                    default -> {
                    }
                }
            }
        }
        render(editor);
    }

    private static void editItem(Draft draft, int row, ClickType click, @Nullable ItemStack cursor) {
        if (click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
            draft.set(row, null);
            return;
        }
        if (cursor != null && !cursor.isEmpty()) {
            draft.set(row, cursor.clone());
            return;
        }
        ItemStack current = draft.get(row);
        int delta = delta(click);
        if (current == null || delta == 0) {
            return;
        }
        int amount = current.getAmount() + delta;
        if (amount <= 0 && delta == -1) {
            draft.set(row, null);
        } else {
            current.setAmount(Math.clamp(amount, 1, current.getMaxStackSize()));
        }
    }

    private static int delta(ClickType click) {
        return switch (click) {
            case LEFT -> 1;
            case RIGHT -> -1;
            case SHIFT_LEFT -> 10;
            case SHIFT_RIGHT -> -10;
            default -> 0;
        };
    }

    /**
     * The finished trades, in order. With {@code strict}, returns null and tells the player
     * if a trade is missing its result or first ingredient; otherwise such trades are skipped.
     */
    private static @Nullable List<Trade> collect(Player player, Editor editor, boolean strict) {
        List<Trade> trades = new ArrayList<>();
        for (int i = 0; i < editor.drafts.size(); i++) {
            Draft d = editor.drafts.get(i);
            if (d.isEmpty()) {
                continue;
            }
            ItemStack first = d.first != null ? d.first : d.second;
            ItemStack second = d.first != null ? d.second : null;
            if (d.result == null || first == null) {
                if (strict) {
                    player.sendMessage(Component.text(String.format(
                            "%d번 거래(%d쪽 %d번째 줄)에 결과나 재료가 비어 있어서 저장하지 않았습니다.",
                            i + 1, i / COLUMNS + 1, i % COLUMNS + 1), NamedTextColor.RED));
                    return null;
                }
                continue;
            }
            trades.add(new Trade(d.id, d.result, first, second, d.limit));
        }
        return trades;
    }

    private void preview(Player player, Editor editor) {
        List<Trade> trades = collect(player, editor, false);
        if (trades == null || trades.isEmpty()) {
            player.sendMessage(Component.text("미리 볼 거래가 없습니다. 결과와 재료 1을 채워 주세요.", NamedTextColor.RED));
            return;
        }
        editor.switching = true;
        shops.openPreview(player, editor.shop.displayName(), trades, () -> {
            if (player.isOnline()) {
                render(editor);
                player.openInventory(editor.inventory);
            }
        });
    }

    private void save(Player player, Editor editor) {
        List<Trade> trades = collect(player, editor, true);
        if (trades == null) {
            return;
        }
        editor.switching = true;
        if (shops.byId(editor.shop.id()) == null) {
            player.sendMessage(Component.text("그사이 상점이 삭제돼서 저장하지 못했습니다.", NamedTextColor.RED));
        } else {
            shops.setTrades(editor.shop, trades);
            player.sendMessage(Component.text("'" + editor.shop.plainName() + "' 상점에 거래 " + trades.size() + "개를 저장했습니다.",
                    NamedTextColor.GREEN));
        }
        openList(player, 0);
    }

    // ---- events ----------------------------------------------------------------------

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (!(holder instanceof ListMenu || holder instanceof ConfirmMenu || holder instanceof Editor)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        int raw = event.getRawSlot();
        boolean top = raw >= 0 && raw < event.getView().getTopInventory().getSize();
        if (!top) {
            // The player's own inventory stays usable, but nothing may move into or out of the menu.
            InventoryAction action = event.getAction();
            if (action == InventoryAction.MOVE_TO_OTHER_INVENTORY || action == InventoryAction.COLLECT_TO_CURSOR) {
                event.setCancelled(true);
            }
            return;
        }
        event.setCancelled(true);
        switch (holder) {
            case ListMenu menu -> clickList(player, menu, raw, event.getClick());
            case ConfirmMenu menu -> clickConfirm(player, menu, raw);
            case Editor editor -> clickEditor(player, editor, event);
            default -> {
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (!(holder instanceof ListMenu || holder instanceof ConfirmMenu || holder instanceof Editor)) {
            return;
        }
        int size = event.getView().getTopInventory().getSize();
        List<Integer> topSlots = event.getRawSlots().stream().filter(s -> s < size).toList();
        if (topSlots.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        // A small mouse movement while clicking counts as a drag; treat a drag over one item cell as a click.
        if (holder instanceof Editor editor && topSlots.size() == 1 && topSlots.getFirst() / COLUMNS <= ROW_SECOND) {
            int raw = topSlots.getFirst();
            editor.draft(editor.page * COLUMNS + raw % COLUMNS).set(raw / COLUMNS, event.getOldCursor().clone());
            plugin.getServer().getScheduler().runTask(plugin, () -> render(editor));
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Editor editor)) {
            return;
        }
        if (editor.switching) {
            editor.switching = false;
            return;
        }
        event.getPlayer().sendMessage(Component.text("저장하지 않고 편집기를 닫아서 고친 내용은 반영되지 않았습니다.",
                NamedTextColor.GRAY));
    }

    // ---- items -----------------------------------------------------------------------

    private static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack button(Material material, String name, NamedTextColor color, String... lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(plain(name, color));
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(plain(line, NamedTextColor.GRAY));
            }
            meta.lore(lines);
        });
        return item;
    }

    private static ItemStack filler() {
        ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        item.editMeta(meta -> meta.displayName(Component.empty()));
        return item;
    }

    private static void fillRow(Inventory inventory, int row) {
        ItemStack filler = filler();
        for (int i = row * COLUMNS; i < (row + 1) * COLUMNS; i++) {
            inventory.setItem(i, filler);
        }
    }
}
