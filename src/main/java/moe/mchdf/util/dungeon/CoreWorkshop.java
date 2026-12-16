package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The template workshop: the room east of the practice room ({@link Room#workshop}). Walking in switches the
 * admin to creative mode with an inventory of its own (the practice inventory waits and comes back on the way
 * out); the "템플릿 불러오기" item opens a menu of the saved room templates by room type and floor, where they
 * are loaded into the workshop, made (named in an anvil), switched on or off for runs, saved and deleted.
 *
 * <p>The workshop holds one template at a time. Whatever is built there is written back to it when the admin
 * walks out, leaves the practice entry, loads another template or presses save, so nothing is lost.
 * A new template starts switched off, so a half-built room never turns up in a run.
 */
final class CoreWorkshop implements Listener {

    static final String TOOL = "template_tool";
    /** Tag of the marking wool this menu hands out. */
    private static final String MARK = "template_mark";
    /** The floors of a run the menu offers (a run has three to five). */
    private static final int FLOOR_TABS = 5;
    private static final int PER_PAGE = 27;

    // List page slots.
    private static final int NEW = 7;
    private static final int SAVE = 8;
    private static final int ALL_FLOORS = 9;
    private static final int LIST_START = 18;
    private static final int PREV = 45;
    private static final int MARKS = 47;
    private static final int INFO = 49;
    private static final int NEXT = 53;
    // Confirm page slots.
    private static final int CONFIRM_DELETE = 11;
    private static final int CONFIRM_WHAT = 13;
    private static final int CONFIRM_CANCEL = 15;
    /** The anvil's output slot. */
    private static final int ANVIL_RESULT = 2;

    private static final RoomType[] TABS = RoomType.values();

    enum Page { LIST, CONFIRM }

    static final class Holder implements InventoryHolder {
        final Page page;
        /** On the confirm page: the template to delete. */
        final RoomType type;
        final String name;
        private Inventory inventory;

        Holder(Page page, RoomType type, String name) {
            this.page = page;
            this.type = type;
            this.name = name;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    /** One admin in a practice entry: build mode, what the workshop holds, and the menu's tabs. */
    private static final class Session {
        boolean building;
        /** The practice inventory while building. */
        ItemStack @Nullable [] practiceItems;
        /** The building inventory while out of the workshop; null until the first time out. */
        ItemStack @Nullable [] buildItems;
        @Nullable RoomType loadedType;
        @Nullable String loadedName;
        /** The floor whose look the workshop's blocks are in now; saved with the template. */
        int view = 1;
        RoomType tab = RoomType.COMBAT;
        /** 0: every floor. */
        int floor;
        int page;
        /** The room type whose marking wool the admin carries; null before the first template. */
        @Nullable RoomType marks;
        /** A name is being typed in the anvil for a new template of this type and floor. */
        boolean naming;
        RoomType namingType = RoomType.COMBAT;
        int namingFloor;

        boolean holds(RoomType type, String name) {
            return type == loadedType && name.equals(loadedName);
        }
    }

    private final DungeonManager manager;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Random random = new Random();

    CoreWorkshop(DungeonManager manager) {
        this.manager = manager;
    }

    boolean building(Player player) {
        Session session = sessions.get(player.getUniqueId());
        return session != null && session.building;
    }

    private static @Nullable Room workshop(DungeonRun run) {
        for (Room room : run.rooms) {
            if (room.workshop) {
                return room;
            }
        }
        return null;
    }

    // ---- going in and out ---------------------------------------------------------------

    /** Every core tick of a practice entry: build mode follows where the admin stands. */
    void tick(DungeonRun run) {
        Room workshop = workshop(run);
        if (workshop == null || workshop.origin == null) {
            return;
        }
        for (Player player : manager.players(run)) {
            if (manager.isDown(player)) {
                continue;
            }
            Session session = sessions.computeIfAbsent(player.getUniqueId(), id -> new Session());
            Location at = player.getLocation();
            if (!session.building && workshop.contains(at)
                    && (Services.powerUps == null || !Services.powerUps.choosing(player))) {
                enter(player, session);
            } else if (session.building && !workshop.boxContains(at)) {
                exit(player, run, session, true);
            }
        }
        // Mobs called in next door that wander through the doorway don't get to trample the build.
        BoundingBox box = BoundingBox.of(workshop.origin, workshop.origin.clone().add(Room.SIZE, Room.HEIGHT, Room.SIZE));
        for (Entity entity : workshop.origin.getWorld().getNearbyEntities(box)) {
            if (entity instanceof LivingEntity && !(entity instanceof Player) && DungeonManager.isDungeonCreature(entity)) {
                entity.remove();
            }
        }
    }

    private void enter(Player player, Session session) {
        player.closeInventory();
        PlayerInventory inventory = player.getInventory();
        session.practiceItems = copy(inventory.getContents());
        player.setItemOnCursor(null);
        inventory.clear();
        session.building = true;
        player.setGameMode(GameMode.CREATIVE);
        if (session.buildItems != null) {
            inventory.setContents(session.buildItems);
        } else {
            inventory.setItem(0, tool());
        }
        player.showTitle(Title.title(Component.text("건축 모드", NamedTextColor.GOLD),
                Component.text("템플릿 불러오기를 우클릭해서 방을 고르세요", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2000), Duration.ofMillis(400))));
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.5f, 1.4f);
        manager.info(player, "작업 방이에요. 크리에이티브 모드로 바뀌었고, 연습 인벤토리는 나갈 때 돌려받아요."
                + " 템플릿 불러오기(우클릭)로 템플릿을 고르거나 만들면 그 방 종류의 위치 표시 양털을 줘요. 버렸다면 /던전 템플릿 도구로 다시 받아요."
                + " 불러온 템플릿은 방을 나가면 자동으로 저장돼요.");
    }

    /**
     * Back to the practice inventory and adventure mode, saving what the workshop holds first.
     *
     * @param walkBack put the admin back in the practice room if they ended up outside it (flown out over the walls)
     */
    private void exit(Player player, DungeonRun run, Session session, boolean walkBack) {
        player.closeInventory();
        autosave(player, run, session, true);
        PlayerInventory inventory = player.getInventory();
        session.buildItems = copy(inventory.getContents());
        player.setItemOnCursor(null);
        inventory.clear();
        session.building = false;
        player.setGameMode(GameMode.ADVENTURE);
        if (session.practiceItems != null) {
            inventory.setContents(session.practiceItems);
            session.practiceItems = null;
        }
        manager.refreshIndicator(player);
        if (walkBack && !run.start().boxContains(player.getLocation())) {
            manager.moveTo(player, run.start().center());
        }
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.5f, 1.4f);
    }

    /** The admin leaves the practice entry (any way at all): building ends and the workshop is saved. */
    void forget(Player player, DungeonRun run) {
        Session session = sessions.remove(player.getUniqueId());
        if (session != null && session.building) {
            exit(player, run, session, false);
        }
    }

    /** Writes the workshop into the template it holds, if it holds one. */
    private boolean autosave(Player player, DungeonRun run, Session session, boolean quiet) {
        Room workshop = workshop(run);
        if (session.loadedType == null || session.loadedName == null || workshop == null || workshop.origin == null) {
            return false;
        }
        DungeonManager.Template old = manager.findTemplate(session.loadedType, session.loadedName);
        int[] floors = old == null ? new int[]{0, 0} : new int[]{old.from(), old.to()};
        boolean enabled = old != null && old.enabled();
        if (!manager.writeTemplate(session.loadedType, session.loadedName, workshop.origin, floors, enabled, session.view)) {
            manager.error(player, "템플릿 '" + session.loadedName + "'을(를) 저장하지 못했어요. 서버 로그를 확인하세요.");
            return false;
        }
        manager.info(player, session.loadedType.word + " 방 템플릿 '" + session.loadedName + "'을(를) "
                + (quiet ? "자동으로 " : "") + "저장했어요.");
        RoomBuilder.countMarks(workshop.origin, session.loadedType).forEach((spot, count) -> {
            if (spot.allOrNone() && count < spot.count) {
                manager.info(player, spot.color + " 양털(" + spot.label + ")이 " + spot.count + "개 중 " + count
                        + "개뿐이에요. 다 놓지 않으면 기본 자리를 써요.");
            }
        });
        return true;
    }

    // ---- the item -----------------------------------------------------------------------

    static ItemStack tool() {
        ItemStack item = DungeonItems.named(new ItemStack(Material.BOOK), TOOL, "템플릿 불러오기", NamedTextColor.AQUA,
                "우클릭하면 방 템플릿 목록을 열어요.", "불러오기·만들기·사용 켜기/끄기·저장·삭제",
                "작업 방에서만 써요. 다시 받으려면 /던전 템플릿 도구");
        item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return item;
    }

    /** {@code /던전 템플릿 도구}: the item again, for an admin who threw it away to make room. */
    void giveTool(Player player) {
        if (!building(player)) {
            manager.error(player, "템플릿 불러오기는 연습방의 작업 방(건축 모드) 안에서만 받을 수 있어요. /던전 연습");
            return;
        }
        for (ItemStack item : player.getInventory().getContents()) {
            if (TOOL.equals(DungeonItems.kind(item))) {
                manager.info(player, "이미 템플릿 불러오기를 가지고 있어요.");
                return;
            }
        }
        if (!player.getInventory().addItem(tool()).isEmpty()) {
            manager.error(player, "인벤토리에 빈 칸이 없어요.");
            return;
        }
        manager.info(player, "템플릿 불러오기를 받았어요.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        if ((event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)
                || !TOOL.equals(DungeonItems.kind(event.getItem()))) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) {
            return;
        }
        if (!building(player)) {
            manager.error(player, "템플릿 불러오기는 연습방의 작업 방 안에서만 써요.");
            return;
        }
        openList(player);
    }

    // ---- the menu -----------------------------------------------------------------------

    private void openList(Player player) {
        Session session = sessions.get(player.getUniqueId());
        if (session == null || !session.building) {
            return;
        }
        Holder holder = new Holder(Page.LIST, session.tab, "");
        holder.inventory = Bukkit.createInventory(holder, 54, Component.text("방 템플릿 · " + session.tab.word));
        fillList(holder.inventory, session);
        player.openInventory(holder.inventory);
    }

    /** The templates under the current tabs: the type's, for the chosen floor (with the every-floor ones). */
    private List<DungeonManager.Template> shown(Session session) {
        List<DungeonManager.Template> shown = new ArrayList<>();
        for (DungeonManager.Template template : manager.templateList(session.tab)) {
            if (session.floor == 0 || template.anyFloor() || template.fits(session.floor)) {
                shown.add(template);
            }
        }
        return shown;
    }

    private void fillList(Inventory inventory, Session session) {
        for (int i = 0; i < TABS.length; i++) {
            RoomType type = TABS[i];
            boolean on = type == session.tab;
            ItemStack tab = icon(typeIcon(type), type.word + " 방", on ? NamedTextColor.GREEN : NamedTextColor.WHITE,
                    "템플릿 " + manager.templateList(type).size() + "개", on ? "보고 있는 종류예요." : "클릭하면 이 종류를 봐요.");
            glint(tab, on);
            inventory.setItem(i, tab);
        }
        String floorText = session.floor == 0 ? "모든 층" : session.floor + "층";
        inventory.setItem(NEW, icon(Material.ANVIL, "새 템플릿 만들기", NamedTextColor.GOLD,
                session.tab.word + " 방 · " + floorText + "용으로 만들어요.",
                "이름을 정하면 작업 방에 " + (session.floor == 0 ? "1" : session.floor) + "층 테마의 기본 방을 지어요.",
                "처음에는 사용이 꺼져 있어요. 다 지은 뒤 켜세요."));
        if (session.loadedName != null && session.loadedType != null) {
            inventory.setItem(SAVE, icon(Material.WRITABLE_BOOK, "현재 템플릿 저장하기", NamedTextColor.GREEN,
                    "작업 방의 지금 모습을 " + session.loadedType.word + " 방 '" + session.loadedName + "'에 저장해요.",
                    "방을 나갈 때도 자동으로 저장돼요."));
        } else {
            inventory.setItem(SAVE, icon(Material.BOOK, "현재 템플릿 저장하기", NamedTextColor.GRAY,
                    "아직 불러온 템플릿이 없어요.", "목록에서 불러오거나 새로 만드세요."));
        }
        ItemStack all = icon(Material.BOOKSHELF, "모든 층", session.floor == 0 ? NamedTextColor.GREEN : NamedTextColor.WHITE,
                "모든 템플릿을 보여요.");
        glint(all, session.floor == 0);
        inventory.setItem(ALL_FLOORS, all);
        for (int floor = 1; floor <= FLOOR_TABS; floor++) {
            boolean on = session.floor == floor;
            ItemStack tab = icon(RoomBuilder.wall(floor), floor + "층 테마", on ? NamedTextColor.GREEN : NamedTextColor.WHITE,
                    floor + "층용과 모든 층용 템플릿을 보여요.",
                    "작업 방의 테마 블록도 이 층 것으로 바뀌어요.",
                    floor > RoomBuilder.looks() ? RoomBuilder.looks() + "층부터는 같은 테마예요." : "벽 블록이 이 층의 테마예요.");
            glint(tab, on);
            inventory.setItem(ALL_FLOORS + floor, tab);
        }

        List<DungeonManager.Template> shown = shown(session);
        int pages = Math.max(1, (shown.size() + PER_PAGE - 1) / PER_PAGE);
        session.page = Math.clamp(session.page, 0, pages - 1);
        for (int i = 0; i < PER_PAGE; i++) {
            int index = session.page * PER_PAGE + i;
            if (index >= shown.size()) {
                break;
            }
            inventory.setItem(LIST_START + i, templateIcon(shown.get(index), session));
        }
        if (session.page > 0) {
            inventory.setItem(PREV, icon(Material.ARROW, "이전 쪽", NamedTextColor.GRAY));
        }
        if (session.page < pages - 1) {
            inventory.setItem(NEXT, icon(Material.ARROW, "다음 쪽", NamedTextColor.GRAY));
        }
        RoomType marksType = marksType(session);
        List<String> marksLore = new ArrayList<>();
        marksLore.add(marksType.word + " 방의 위치를 지정하는 양털을 한 묶음씩 받아요.");
        for (RoomSpot spot : RoomSpot.of(marksType)) {
            marksLore.add(spot.color + ": " + spot.label + "(" + spot.amount() + ")");
        }
        marksLore.add("던전에 지을 때 읽고 지워져요. 없으면 기본 자리를 써요.");
        marksLore.add("겹치는 자리는 위로 쌓으면 모두 맨 아래 칸으로 읽어요.");
        inventory.setItem(MARKS, icon(Material.WHITE_WOOL, "표시 블록 받기 · " + marksType.word + " 방", NamedTextColor.LIGHT_PURPLE,
                marksLore.toArray(String[]::new)));
        inventory.setItem(INFO, icon(Material.PAPER, "작업 방 안내", NamedTextColor.YELLOW,
                "불러온 템플릿: " + (session.loadedName == null ? "없음" : session.loadedType.word + " · " + session.loadedName),
                "작업 방 테마: " + session.view + "층",
                "쪽 " + (session.page + 1) + "/" + pages + " · 템플릿 " + shown.size() + "개",
                "위치 표시 양털은 방 종류마다 달라요. 문은 던전이 뚫어요.",
                "테마 블록(벽돌·계단·반 블록·담장·바닥·조명)은 층마다 그 층 것으로 바뀌어요.",
                "방을 나가거나 다른 템플릿을 불러오면 자동으로 저장돼요."));
    }

    private ItemStack templateIcon(DungeonManager.Template template, Session session) {
        boolean loaded = session.holds(session.tab, template.name());
        List<String> lore = new ArrayList<>();
        lore.add("층: " + template.floorsText());
        lore.add(template.enabled() ? "사용: 켜짐 · 던전에 나와요" : "사용: 꺼짐 · 던전에 안 나와요");
        if (loaded) {
            lore.add("지금 작업 방에 불러와 있어요.");
        }
        lore.add("");
        lore.add("좌클릭: 작업 방에 불러오기");
        lore.add("우클릭: 사용 " + (template.enabled() ? "끄기" : "켜기"));
        lore.add("Shift+우클릭: 삭제");
        Material type = template.anyFloor() ? Material.CHISELED_STONE_BRICKS : RoomBuilder.wall(template.from());
        ItemStack item = icon(type, template.name(), template.enabled() ? NamedTextColor.GREEN : NamedTextColor.GRAY,
                lore.toArray(String[]::new));
        glint(item, loaded);
        return item;
    }

    private void openConfirm(Player player, RoomType type, DungeonManager.Template template) {
        Holder holder = new Holder(Page.CONFIRM, type, template.name());
        holder.inventory = Bukkit.createInventory(holder, 27, Component.text("템플릿 삭제 확인"));
        holder.inventory.setItem(CONFIRM_DELETE, icon(Material.RED_CONCRETE, "삭제하기", NamedTextColor.RED,
                type.word + " 방 '" + template.name() + "'을(를) 지워요.", "되돌릴 수 없어요."));
        holder.inventory.setItem(CONFIRM_WHAT, icon(template.anyFloor() ? Material.CHISELED_STONE_BRICKS
                : RoomBuilder.wall(template.from()), template.name(), NamedTextColor.WHITE,
                type.word + " 방 · " + template.floorsText(), template.enabled() ? "사용 중" : "사용 꺼짐"));
        holder.inventory.setItem(CONFIRM_CANCEL, icon(Material.LIME_CONCRETE, "취소", NamedTextColor.GREEN, "목록으로 돌아가요."));
        player.openInventory(holder.inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Session session = sessions.get(player.getUniqueId());
        if (session != null && session.naming && event.getView() instanceof AnvilView anvil) {
            event.setCancelled(true);
            if (event.getRawSlot() == ANVIL_RESULT) {
                String typed = anvil.getRenameText();
                create(player, session, typed == null ? "" : typed.trim());
            }
            return;
        }
        if (!(event.getInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        DungeonRun run = manager.run(player);
        if (session == null || !session.building || run == null || !run.practice) {
            later(player::closeInventory);
            return;
        }
        if (event.getClickedInventory() != event.getInventory()) {
            return;
        }
        if (holder.page == Page.CONFIRM) {
            clickConfirm(player, run, session, holder, event.getSlot());
        } else {
            clickList(player, run, session, event.getSlot(), event.getClick());
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
        Session session = event.getWhoClicked() instanceof Player player ? sessions.get(player.getUniqueId()) : null;
        if (session != null && session.naming && event.getView() instanceof AnvilView) {
            event.setCancelled(true);
        }
    }

    /** The naming anvil keeps nothing: its paper must not come back to the admin. */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        Session session = sessions.get(player.getUniqueId());
        if (session != null && session.naming && event.getView() instanceof AnvilView anvil) {
            session.naming = false;
            anvil.getTopInventory().clear();
        }
    }

    private void clickList(Player player, DungeonRun run, Session session, int slot, ClickType click) {
        if (slot < TABS.length) {
            session.tab = TABS[slot];
            session.page = 0;
            openList(player);
        } else if (slot == NEW) {
            openNaming(player, session);
        } else if (slot == SAVE) {
            if (session.loadedName == null) {
                manager.error(player, "아직 불러온 템플릿이 없어요.");
            } else if (autosave(player, run, session, false)) {
                ding(player);
                openList(player);
            }
        } else if (slot >= ALL_FLOORS && slot <= ALL_FLOORS + FLOOR_TABS) {
            session.floor = slot - ALL_FLOORS;
            session.page = 0;
            if (session.floor > 0) {
                showLook(player, run, session, session.floor);
            }
            openList(player);
        } else if (slot == MARKS) {
            giveMarks(player, session, marksType(session));
            ding(player);
        } else if (slot == PREV || slot == NEXT) {
            session.page += slot == NEXT ? 1 : -1;
            openList(player);
        } else if (slot >= LIST_START && slot < LIST_START + PER_PAGE) {
            List<DungeonManager.Template> shown = shown(session);
            int index = session.page * PER_PAGE + slot - LIST_START;
            if (index >= shown.size()) {
                return;
            }
            DungeonManager.Template template = shown.get(index);
            if (click == ClickType.SHIFT_RIGHT) {
                openConfirm(player, session.tab, template);
            } else if (click == ClickType.RIGHT) {
                toggle(player, session, template);
            } else if (click == ClickType.LEFT) {
                load(player, run, session, session.tab, template);
            }
        }
    }

    private void clickConfirm(Player player, DungeonRun run, Session session, Holder holder, int slot) {
        if (slot == CONFIRM_CANCEL) {
            openList(player);
            return;
        }
        if (slot != CONFIRM_DELETE) {
            return;
        }
        if (manager.findTemplate(holder.type, holder.name) == null || !manager.deleteTemplate(holder.type, holder.name)) {
            manager.error(player, "템플릿을 지우지 못했어요. 이미 없거나 파일을 지울 수 없어요.");
        } else {
            boolean held = session.holds(holder.type, holder.name);
            if (held) {
                session.loadedType = null;
                session.loadedName = null;
            }
            manager.info(player, holder.type.word + " 방 템플릿 '" + holder.name + "'을(를) 삭제했어요."
                    + (held ? " 작업 방의 블록은 그대로 남아요." : ""));
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.6f, 1f);
        }
        openList(player);
    }

    // ---- what the buttons do ------------------------------------------------------------

    /** Builds the template in the workshop; the one it held before is saved first. */
    private void load(Player player, DungeonRun run, Session session, RoomType type, DungeonManager.Template template) {
        Room workshop = workshop(run);
        if (workshop == null || workshop.origin == null) {
            return;
        }
        // Even when it is the same one: a click on the list never throws away what was built.
        autosave(player, run, session, true);
        // Saving dropped the cached templates: take this one fresh, in case it was the one just saved.
        DungeonManager.Template fresh = manager.findTemplate(type, template.name());
        if (fresh == null) {
            manager.error(player, "템플릿 '" + template.name() + "'을(를) 찾지 못했어요.");
            openList(player);
            return;
        }
        // In the floor tab's look; on the every-floor tab, in the look it was built in.
        int look = session.floor > 0 ? session.floor : fresh.look();
        RoomBuilder.preview(workshop.origin, type, look, fresh.structure(), fresh.look(), random);
        RoomBuilder.fitDoors(workshop, look);
        session.view = look;
        session.loadedType = type;
        session.loadedName = fresh.name();
        player.closeInventory();
        matchMarks(player, session);
        ding(player);
        manager.info(player, type.word + " 방 템플릿 '" + fresh.name() + "'(" + fresh.floorsText() + ")을(를) "
                + look + "층 테마로 불러왔어요. 고친 뒤 메뉴의 현재 템플릿 저장하기를 누르거나 그냥 방을 나가면 저장돼요.");
    }

    /** Swaps the workshop's look-blocks for that floor's, so the admin sees the room as it is built there. */
    private void showLook(Player player, DungeonRun run, Session session, int floor) {
        Room workshop = workshop(run);
        if (workshop == null || workshop.origin == null || session.loadedName == null) {
            return;
        }
        if (!RoomBuilder.sameLook(session.view, floor)) {
            RoomBuilder.retheme(workshop.origin, session.view, floor);
            RoomBuilder.fitDoors(workshop, floor);
            manager.info(player, "작업 방을 " + floor + "층 테마로 바꿨어요. 저장하면 이 테마 그대로 저장되고, 다른 층에서는 그 층 테마로 바뀌어 나와요.");
        }
        session.view = floor;
    }

    private void toggle(Player player, Session session, DungeonManager.Template template) {
        boolean on = !template.enabled();
        if (!manager.setTemplateEnabled(session.tab, template.name(), on)) {
            manager.error(player, "사용 여부를 바꾸지 못했어요. 서버 로그를 확인하세요.");
        } else {
            manager.info(player, session.tab.word + " 방 템플릿 '" + template.name() + "'의 사용을 "
                    + (on ? "켰어요. 다음에 짓는 층부터 던전에 나와요." : "껐어요. 던전에는 나오지 않아요."));
            ding(player);
        }
        openList(player);
    }

    /** Opens an anvil whose text box names the new template; taking the result makes it. */
    private void openNaming(Player player, Session session) {
        session.namingType = session.tab;
        session.namingFloor = session.floor;
        String suggestion = freeName(session.tab);
        later(() -> {
            if (!player.isOnline() || !building(player)) {
                return;
            }
            AnvilView view = MenuType.ANVIL.builder()
                    .title(Component.text("새 " + session.namingType.word + " 방 템플릿 이름"))
                    .checkReachable(false)
                    .build(player);
            ItemStack paper = new ItemStack(Material.PAPER);
            paper.editMeta(meta -> meta.displayName(Component.text(suggestion)));
            view.getTopInventory().setItem(0, paper);
            session.naming = true;
            player.openInventory(view);
            manager.info(player, "이름을 고친 뒤 오른쪽 결과 칸을 누르면 만들어져요. 글자·숫자·_·-만, 32자까지 써요.");
        });
    }

    /** "전투1", "전투2", ...: the first that is not taken. */
    private String freeName(RoomType type) {
        for (int i = manager.templateList(type).size() + 1; ; i++) {
            String name = type.word + i;
            if (manager.findTemplate(type, name) == null) {
                return name;
            }
        }
    }

    private void create(Player player, Session session, String name) {
        DungeonRun run = manager.run(player);
        Room workshop = run == null ? null : workshop(run);
        if (workshop == null || workshop.origin == null || !session.building) {
            later(player::closeInventory);
            return;
        }
        RoomType type = session.namingType;
        if (!DungeonManager.validTemplateName(name)) {
            manager.error(player, "이름은 글자·숫자·_·-만, 1~32자로 써 주세요.");
            return;
        }
        if (manager.findTemplate(type, name) != null) {
            manager.error(player, type.word + " 방에 '" + name + "' 템플릿이 이미 있어요. 다른 이름을 써 주세요.");
            return;
        }
        autosave(player, run, session, true);
        int floor = session.namingFloor;
        int look = Math.max(1, floor);
        RoomBuilder.preview(workshop.origin, type, look, null, look, random);
        RoomBuilder.fitDoors(workshop, look);
        session.view = look;
        int[] floors = floor == 0 ? new int[]{0, 0} : new int[]{floor, floor};
        if (!manager.writeTemplate(type, name, workshop.origin, floors, false, look)) {
            manager.error(player, "템플릿을 만들지 못했어요. 서버 로그를 확인하세요.");
            return;
        }
        session.loadedType = type;
        session.loadedName = name;
        session.tab = type;
        matchMarks(player, session);
        // The anvil closes next tick; its close handler empties it and ends the naming.
        later(player::closeInventory);
        ding(player);
        manager.info(player, type.word + " 방 템플릿 '" + name + "'(" + (floor == 0 ? "모든 층" : floor + "층")
                + ")을(를) 만들고 작업 방에 지었어요. 사용은 꺼져 있어요. 다 지으면 메뉴에서 우클릭으로 켜세요.");
    }

    // ---- helpers ------------------------------------------------------------------------

    /** The room type whose marks count now: the template's in the workshop, or the tab's while there is none. */
    private static RoomType marksType(Session session) {
        return session.loadedType == null ? session.tab : session.loadedType;
    }

    /** A template of another room type came up: its marking wool replaces the last type's. */
    private void matchMarks(Player player, Session session) {
        if (session.loadedType != null && session.loadedType != session.marks) {
            giveMarks(player, session, session.loadedType);
        }
    }

    /** Swaps whatever marking wool the admin still carries for a stack of each of that type's marks. */
    private void giveMarks(Player player, Session session, RoomType type) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (MARK.equals(DungeonItems.kind(inventory.getItem(slot)))) {
                inventory.setItem(slot, null);
            }
        }
        for (RoomSpot spot : RoomSpot.of(type)) {
            for (ItemStack left : inventory.addItem(markItem(spot)).values()) {
                player.getWorld().dropItem(player.getLocation(), left);
            }
        }
        session.marks = type;
    }

    private static ItemStack markItem(RoomSpot spot) {
        return DungeonItems.named(new ItemStack(spot.marker, 64), MARK, spot.label,
                spot == RoomSpot.MOBS ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.YELLOW, spot.help,
                spot == RoomSpot.MOBS ? "여러 개 놓아요."
                        : spot.allOrNone() ? "한 방에 " + spot.count + "개. 다 놓지 않으면 기본 자리를 써요."
                        : "한 방에 하나. 없으면 기본 자리를 써요.");
    }

    private void later(Runnable task) {
        Bukkit.getScheduler().runTask(manager.plugin(), task);
    }

    private static Material typeIcon(RoomType type) {
        return switch (type) {
            case START -> Material.COMPASS;
            case COMBAT -> Material.IRON_SWORD;
            case TREASURE -> Material.CHEST;
            case SHOP -> Material.EMERALD;
            case SECRET -> Material.ENDER_EYE;
            case BOSS -> Material.WITHER_SKELETON_SKULL;
        };
    }

    private static ItemStack icon(Material type, String name, NamedTextColor color, String... lore) {
        return DungeonItems.icon(type, 1, name, color, lore);
    }

    private static void glint(ItemStack item, boolean on) {
        if (on) {
            item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        }
    }

    private static ItemStack[] copy(ItemStack[] items) {
        return Arrays.stream(items).map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new);
    }

    private static void ding(Player player) {
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.4f);
    }
}
