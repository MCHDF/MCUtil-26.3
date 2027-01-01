package moe.mchdf.util.dungeon;

import moe.mchdf.util.mod.ModLink;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The admins' practice room: an entry of its own ({@link DungeonRun#practice}) with one closed room, where the
 * practice menu (hotbar 8, or {@code /던전 연습}) hands out weapons, power-ups, consumables and relics, sets
 * the depth, run and party size the numbers are scaled by, and calls in bosses and mobs.
 *
 * <p>Everything goes through the same code as a real entry: a boss is the room's next boss fight (the room
 * turns into a boss room until it is beaten or cleared away), a mob is spawned by the mob module with this
 * entry's numbers. Nothing here is earned: no seals, no exit, and a lethal hit only refills the health.
 */
final class CorePractice implements Listener {

    private static final int MAX_DEPTH = 20;
    private static final int MAX_RUN = 6;
    private static final int SPAWN_AHEAD = 4;
    private static final int PACK_CALL = 5;
    /** Blocks south of the middle where the player waits for a boss called in. */
    private static final int BOSS_DISTANCE = 7;

    enum Page { MAIN, WEAPONS, TRAITS, POWERS, ITEMS, BOSSES, MOBS }

    /** The window of one page; what the slots mean is worked out again from the page on a click. */
    static final class Holder implements InventoryHolder {
        final Page page;
        private Inventory inventory;

        Holder(Page page) {
            this.page = page;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    /** What one admin has chosen on the pages that remember a choice. */
    private static final class Choice {
        String family = "sword";
        int tier = 3;
        final Set<String> traits = new LinkedHashSet<>();
        final Set<String> affixes = new LinkedHashSet<>();
    }

    // Main page slots.
    private static final int MAIN_WEAPONS = 10;
    private static final int MAIN_POWERS = 11;
    private static final int MAIN_ITEMS = 12;
    private static final int MAIN_BOSSES = 14;
    private static final int MAIN_MOBS = 15;
    private static final int MAIN_CLEAR = 16;
    private static final int MAIN_DEPTH = 28;
    private static final int MAIN_RUN = 29;
    private static final int MAIN_PARTY = 30;
    private static final int MAIN_HEAL = 32;
    private static final int MAIN_SILVER = 33;
    private static final int MAIN_RESET_POWERS = 34;
    private static final int MAIN_LEAVE = 49;
    // Shared bottom row.
    private static final int BACK = 45;
    private static final int ACTION = 49;
    private static final int RELIC_ROW = 27;
    /** Two rows, down to the one with the back arrow. */
    private static final int RELIC_SLOTS = 18;
    private static final int AFFIX_ROW = 36;

    private final DungeonManager manager;
    private final Map<UUID, Choice> choices = new HashMap<>();

    CorePractice(DungeonManager manager) {
        this.manager = manager;
    }

    // ---- opening ------------------------------------------------------------------------

    void open(Player player) {
        open(player, Page.MAIN);
    }

    private void open(Player player, Page page) {
        DungeonRun run = manager.run(player);
        if (run == null || !run.practice) {
            return;
        }
        Holder holder = new Holder(page);
        holder.inventory = org.bukkit.Bukkit.createInventory(holder, 54, Component.text(title(page)));
        fill(holder.inventory, player, run, page);
        player.openInventory(holder.inventory);
    }

    private static String title(Page page) {
        return switch (page) {
            case MAIN -> "연습 메뉴";
            case WEAPONS -> "연습 · 무기";
            case TRAITS -> "연습 · 무기 특성 고르기";
            case POWERS -> "연습 · 파워업";
            case ITEMS -> "연습 · 소모품과 유물";
            case BOSSES -> "연습 · 보스";
            case MOBS -> "연습 · 몹";
        };
    }

    private Choice choice(Player player) {
        return choices.computeIfAbsent(player.getUniqueId(), id -> new Choice());
    }

    private void fill(Inventory inventory, Player player, DungeonRun run, Page page) {
        switch (page) {
            case MAIN -> fillMain(inventory, player, run);
            case WEAPONS -> fillWeapons(inventory);
            case TRAITS -> fillTraits(inventory, choice(player));
            case POWERS -> fillPowers(inventory, player);
            case ITEMS -> fillItems(inventory, player);
            case BOSSES -> fillBosses(inventory);
            case MOBS -> fillMobs(inventory, choice(player));
        }
        if (page != Page.MAIN) {
            inventory.setItem(BACK, icon(Material.ARROW, "뒤로", NamedTextColor.GRAY));
        }
    }

    private void fillMain(Inventory inventory, Player player, DungeonRun run) {
        inventory.setItem(MAIN_WEAPONS, icon(Material.IRON_SWORD, "무기", NamedTextColor.GOLD,
                ModLink.has(player) ? "종류·단계·특성을 골라 손에 받아요." : "종류·단계·특성을 골라 1번 칸에 받아요."));
        inventory.setItem(MAIN_POWERS, icon(Material.BLAZE_POWDER, "파워업", NamedTextColor.LIGHT_PURPLE,
                "아무 파워업이나 원하는 만큼 받아요."));
        inventory.setItem(MAIN_ITEMS, icon(Material.POTION, "소모품과 유물", NamedTextColor.GREEN,
                ModLink.has(player) ? "소모품은 1~4번 칸, 유물은 유물 칸에 받아요." : "소모품은 2~6번 칸, 유물은 왼손에 받아요."));
        inventory.setItem(MAIN_BOSSES, icon(Material.WITHER_SKELETON_SKULL, "보스 부르기", NamedTextColor.RED,
                "기본·각성·강한 보스를 골라 이 방에서 싸워요."));
        inventory.setItem(MAIN_MOBS, icon(Material.ZOMBIE_SPAWN_EGG, "몹 부르기", NamedTextColor.DARK_GREEN,
                "몹을 골라 눈앞에 불러요. 엘리트와 접두사도 골라요."));
        inventory.setItem(MAIN_CLEAR, icon(Material.BUCKET, "정리", NamedTextColor.AQUA,
                "방 안의 몹·보스·보상 제단을 모두 치우고", "진행 중인 보스전을 끝내요."));
        Depth.Zone zone = Depth.zone(Math.max(1, run.depth));
        inventory.setItem(MAIN_DEPTH, icon(Material.LADDER, "깊이 D" + run.depth + " · " + zone.label, NamedTextColor.WHITE,
                "몹·보스 수치와 은화·가격이 이 깊이를 따라요.", "좌클릭 +1 · 우클릭 -1 · Shift 누르면 4씩"));
        inventory.setItem(MAIN_RUN, icon(Material.CLOCK, run.run + "회차", NamedTextColor.WHITE,
                "적의 회차 성장과 내 회차 가호가 이 회차를 따라요.",
                "3회차부터 보스는 각성형이 기본이에요(부를 때 고른 대로 나와요).", "좌클릭 +1 · 우클릭 -1"));
        inventory.setItem(MAIN_PARTY, icon(Material.PLAYER_HEAD, "파티 인원 " + run.partySize + "명 기준",
                NamedTextColor.WHITE, "새로 부르는 몹·보스의 체력·공격이 이 인원을 따라요.", "좌클릭 +1 · 우클릭 -1"));
        inventory.setItem(MAIN_HEAL, icon(Material.GOLDEN_APPLE, "체력 채우기", NamedTextColor.GREEN,
                "체력을 가득 채우고 나쁜 효과를 지워요."));
        inventory.setItem(MAIN_SILVER, icon(Material.IRON_NUGGET, "은화 받기", NamedTextColor.GRAY,
                "좌클릭 +100 · 우클릭 +1000"));
        inventory.setItem(MAIN_RESET_POWERS, icon(Material.FERMENTED_SPIDER_EYE, "파워업 모두 지우기", NamedTextColor.DARK_RED,
                "가진 파워업을 모두 없애요."));
        inventory.setItem(MAIN_LEAVE, icon(Material.OAK_DOOR, "연습방 나가기", NamedTextColor.RED,
                "원래 인벤토리로 돌아가요. 보상은 없어요."));
    }

    private void fillWeapons(Inventory inventory) {
        Services.Weapons weapons = Services.weapons;
        if (weapons == null) {
            return;
        }
        List<String> families = weapons.families();
        for (int row = 0; row < Math.min(5, families.size()); row++) {
            for (int tier = 1; tier <= Math.min(9, weapons.maxTier()); tier++) {
                ItemStack item = weapons.make(families.get(row), tier, List.of()).item();
                List<String> hint = new ArrayList<>();
                hint.add("좌클릭: 받기" + (weapons.traitCount(tier) > 0 ? "(특성 " + weapons.traitCount(tier) + "개 무작위)" : ""));
                if (weapons.traitCount(tier) > 0) {
                    hint.add("우클릭: 특성 골라서 받기");
                }
                inventory.setItem(row * 9 + tier - 1, withHint(item, hint));
            }
        }
    }

    private void fillTraits(Inventory inventory, Choice choice) {
        Services.Weapons weapons = Services.weapons;
        if (weapons == null) {
            return;
        }
        int count = weapons.traitCount(choice.tier);
        List<String> traits = weapons.traits(choice.family);
        for (int i = 0; i < Math.min(27, traits.size()); i++) {
            String id = traits.get(i);
            boolean on = choice.traits.contains(id);
            inventory.setItem(i, icon(on ? Material.LIME_DYE : Material.GRAY_DYE, weapons.traitName(id),
                    on ? NamedTextColor.GREEN : NamedTextColor.GRAY, on ? "골랐어요 · 클릭하면 빼요" : "클릭하면 넣어요"));
        }
        inventory.setItem(ACTION, icon(Material.ANVIL, "이 특성으로 받기", NamedTextColor.GOLD,
                choice.tier + "단계 · 특성 " + choice.traits.size() + "/" + count + "개",
                choice.traits.isEmpty() ? "특성을 고르지 않으면 특성 없이 받아요." : String.join(", ", names(choice.traits))));
    }

    private static List<String> names(Set<String> traits) {
        List<String> names = new ArrayList<>();
        for (String id : traits) {
            names.add(Services.weapons == null ? id : Services.weapons.traitName(id));
        }
        return names;
    }

    private void fillPowers(Inventory inventory, Player player) {
        Services.PowerUps powers = Services.powerUps;
        if (powers == null) {
            return;
        }
        List<String> ids = powers.powerIds();
        for (int i = 0; i < Math.min(45, ids.size()); i++) {
            inventory.setItem(i, powers.powerIcon(player, ids.get(i)));
        }
        inventory.setItem(ACTION, icon(Material.FERMENTED_SPIDER_EYE, "파워업 모두 지우기", NamedTextColor.DARK_RED));
    }

    private void fillItems(Inventory inventory, Player player) {
        Services.Consumables consumables = Services.consumables;
        if (consumables != null) {
            List<String> ids = consumables.ids();
            for (int i = 0; i < Math.min(RELIC_ROW, ids.size()); i++) {
                inventory.setItem(i, withHint(consumables.item(ids.get(i), 1),
                        List.of("좌클릭: 1개 · Shift+클릭: 가득")));
            }
        }
        Services.Treasures treasures = Services.treasures;
        if (treasures != null) {
            List<String> ids = treasures.relicIds();
            for (int i = 0; i < Math.min(RELIC_SLOTS, ids.size()); i++) {
                inventory.setItem(RELIC_ROW + i, withHint(treasures.relicIcon(player, ids.get(i)), List.of(ModLink.has(player) ? "클릭: 유물 칸에 넣기" : "클릭: 왼손에 들기")));
            }
        }
    }

    private void fillBosses(Inventory inventory) {
        Services.BossRoster roster = Services.bossRoster;
        if (roster == null) {
            return;
        }
        List<String> ids = roster.ids();
        for (int i = 0; i < Math.min(45, ids.size()); i++) {
            String id = ids.get(i);
            String zone = roster.zone(id);
            inventory.setItem(i, roster.oneForm(id)
                    ? icon(bossIcon(zone), roster.name(id), NamedTextColor.RED, zone + " 보스", "클릭: 부르기", "언제나 각성한 모습으로 나타나요")
                    : icon(bossIcon(zone), roster.name(id), NamedTextColor.RED, zone + " 보스",
                    "좌클릭: 기본 · 우클릭: 각성", "Shift+좌클릭: 강한 기운(다음 구간 체력)",
                    "Shift+우클릭: 강한 기운 + 각성"));
        }
    }

    private static Material bossIcon(String zone) {
        for (Depth.Zone each : Depth.Zone.values()) {
            if (each.label.equals(zone)) {
                return switch (each) {
                    case SHALLOW -> Material.ZOMBIE_HEAD;
                    case MIDDLE -> Material.SKELETON_SKULL;
                    case DEEP -> Material.WITHER_SKELETON_SKULL;
                    case ABYSS -> Material.DRAGON_HEAD;
                };
            }
        }
        return Material.SKELETON_SKULL;
    }

    private void fillMobs(Inventory inventory, Choice choice) {
        Services.MobSpawns mobs = Services.mobs;
        if (mobs == null) {
            return;
        }
        List<String> ids = mobs.kindIds();
        for (int i = 0; i < Math.min(AFFIX_ROW, ids.size()); i++) {
            String id = ids.get(i);
            inventory.setItem(i, icon(egg(mobs.kindType(id)), mobs.kindName(id), NamedTextColor.WHITE,
                    "좌클릭: 1마리 · Shift+좌클릭: " + PACK_CALL + "마리",
                    "우클릭: 엘리트(아래에서 고른 접두사, 없으면 무작위)"));
        }
        List<String> affixes = mobs.affixIds();
        for (int i = 0; i < Math.min(9, affixes.size()); i++) {
            String id = affixes.get(i);
            boolean on = choice.affixes.contains(id);
            inventory.setItem(AFFIX_ROW + i, icon(on ? Material.LIME_DYE : Material.GRAY_DYE,
                    "접두사: " + mobs.affixName(id), on ? NamedTextColor.GREEN : NamedTextColor.GRAY,
                    on ? "엘리트에 붙여요 · 클릭하면 빼요" : "클릭하면 엘리트에 붙여요"));
        }
        inventory.setItem(ACTION, icon(Material.BUCKET, "정리", NamedTextColor.AQUA, "방 안의 몹과 보스를 모두 치워요."));
    }

    private static Material egg(EntityType type) {
        Material egg = Material.matchMaterial(type.getKey().getKey() + "_spawn_egg");
        return egg == null ? Material.EGG : egg;
    }

    // ---- clicks -------------------------------------------------------------------------

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder) || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        event.setCancelled(true);
        DungeonRun run = manager.run(player);
        if (run == null || !run.practice) {
            player.closeInventory();
            return;
        }
        if (event.getClickedInventory() != event.getInventory()) {
            return;
        }
        int slot = event.getSlot();
        ClickType click = event.getClick();
        if (holder.page != Page.MAIN && slot == BACK) {
            open(player, holder.page == Page.TRAITS ? Page.WEAPONS : Page.MAIN);
            return;
        }
        switch (holder.page) {
            case MAIN -> clickMain(player, run, slot, click);
            case WEAPONS -> clickWeapons(player, slot, click);
            case TRAITS -> clickTraits(player, slot);
            case POWERS -> clickPowers(player, slot, click);
            case ITEMS -> clickItems(player, slot, click);
            case BOSSES -> clickBosses(player, run, slot, click);
            case MOBS -> clickMobs(player, run, slot, click);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    private void clickMain(Player player, DungeonRun run, int slot, ClickType click) {
        int step = click.isRightClick() ? -1 : 1;
        switch (slot) {
            case MAIN_WEAPONS -> open(player, Page.WEAPONS);
            case MAIN_POWERS -> open(player, Page.POWERS);
            case MAIN_ITEMS -> open(player, Page.ITEMS);
            case MAIN_BOSSES -> open(player, Page.BOSSES);
            case MAIN_MOBS -> open(player, Page.MOBS);
            case MAIN_CLEAR -> {
                clear(run, run.start());
                manager.info(player, "연습: 방을 정리했어요.");
            }
            case MAIN_DEPTH -> {
                run.depth = Math.clamp(run.depth + step * (click.isShiftClick() ? 4 : 1), 1, MAX_DEPTH);
                manager.info(player, "연습: 깊이를 D" + run.depth + "(" + Depth.zone(run.depth).label + ")로 맞췄어요.");
                open(player, Page.MAIN);
            }
            case MAIN_RUN -> {
                run.run = Math.clamp(run.run + step, 1, MAX_RUN);
                manager.bless(run);
                manager.info(player, "연습: " + run.run + "회차로 맞췄어요. 회차 가호도 바뀌었어요.");
                open(player, Page.MAIN);
            }
            case MAIN_PARTY -> {
                run.partySize = Math.clamp(run.partySize + step, 1, DungeonManager.MAX_PARTY);
                manager.info(player, "연습: 새로 부르는 적은 " + run.partySize + "명 기준이에요.");
                open(player, Page.MAIN);
            }
            case MAIN_HEAL -> {
                player.setHealth(manager.maxHealth(player));
                player.setFireTicks(0);
                for (org.bukkit.potion.PotionEffect effect : player.getActivePotionEffects()) {
                    if (effect.getType().getEffectCategory() == org.bukkit.potion.PotionEffectType.Category.HARMFUL) {
                        player.removePotionEffect(effect.getType());
                    }
                }
                ding(player);
            }
            case MAIN_SILVER -> {
                manager.addSilver(player, click.isRightClick() ? 1000 : 100);
                ding(player);
            }
            case MAIN_RESET_POWERS -> {
                if (Services.powerUps != null) {
                    Services.powerUps.clear(player);
                    manager.info(player, "연습: 파워업을 모두 지웠어요.");
                }
            }
            case MAIN_LEAVE -> {
                player.closeInventory();
                manager.leave(player, "연습방에서 나왔어요.");
            }
            default -> {
            }
        }
    }

    private void clickWeapons(Player player, int slot, ClickType click) {
        Services.Weapons weapons = Services.weapons;
        if (weapons == null) {
            return;
        }
        List<String> families = weapons.families();
        int row = slot / 9;
        int tier = slot % 9 + 1;
        if (row >= Math.min(5, families.size()) || tier > weapons.maxTier()) {
            return;
        }
        String family = families.get(row);
        if (click.isRightClick() && weapons.traitCount(tier) > 0) {
            Choice choice = choice(player);
            if (!choice.family.equals(family) || choice.tier != tier) {
                choice.traits.clear();
            }
            choice.family = family;
            choice.tier = tier;
            open(player, Page.TRAITS);
            return;
        }
        equip(player, weapons.make(family, tier, null));
    }

    private void clickTraits(Player player, int slot) {
        Services.Weapons weapons = Services.weapons;
        if (weapons == null) {
            return;
        }
        Choice choice = choice(player);
        if (slot == ACTION) {
            equip(player, weapons.make(choice.family, choice.tier, new ArrayList<>(choice.traits)));
            open(player, Page.WEAPONS);
            return;
        }
        List<String> traits = weapons.traits(choice.family);
        if (slot >= traits.size() || slot >= 27) {
            return;
        }
        String id = traits.get(slot);
        if (!choice.traits.remove(id)) {
            if (choice.traits.size() >= weapons.traitCount(choice.tier)) {
                manager.error(player, choice.tier + "단계 무기는 특성을 " + weapons.traitCount(choice.tier) + "개까지 가져요.");
                return;
            }
            choice.traits.add(id);
        }
        open(player, Page.TRAITS);
    }

    private void equip(Player player, Services.WeaponOffer offer) {
        if (Services.weapons == null) {
            return;
        }
        Services.weapons.equip(player, offer, 0);
        manager.refreshIndicator(player);
        manager.info(player, "연습: " + offer.name() + "을(를) 받았어요.");
        ding(player);
    }

    private void clickPowers(Player player, int slot, ClickType click) {
        Services.PowerUps powers = Services.powerUps;
        if (powers == null) {
            return;
        }
        if (slot == ACTION) {
            powers.clear(player);
            manager.info(player, "연습: 파워업을 모두 지웠어요.");
            open(player, Page.POWERS);
            return;
        }
        List<String> ids = powers.powerIds();
        if (slot >= ids.size() || slot >= 45) {
            return;
        }
        String id = ids.get(slot);
        int given = 0;
        while (powers.grant(player, id)) {
            given++;
            if (!click.isShiftClick()) {
                break;
            }
        }
        if (given == 0) {
            manager.error(player, "이미 최대로 가졌어요.");
        }
        open(player, Page.POWERS);
    }

    private void clickItems(Player player, int slot, ClickType click) {
        if (slot < RELIC_ROW) {
            Services.Consumables consumables = Services.consumables;
            if (consumables == null || slot >= consumables.ids().size()) {
                return;
            }
            ItemStack item = consumables.item(consumables.ids().get(slot), 1);
            if (click.isShiftClick()) {
                item.setAmount(item.getMaxStackSize());
            }
            int left = manager.giveConsumable(player, item);
            if (left >= item.getAmount()) {
                manager.error(player, "소모품 칸(" + DungeonItems.consumableKeys(player) + ")이 가득 찼어요.");
            } else {
                ding(player);
            }
        } else if (slot < RELIC_ROW + RELIC_SLOTS) {
            Services.Treasures treasures = Services.treasures;
            if (treasures == null || slot - RELIC_ROW >= treasures.relicIds().size()) {
                return;
            }
            if (treasures.equipRelic(player, treasures.relicIds().get(slot - RELIC_ROW))) {
                ding(player);
            }
        }
    }

    private void clickBosses(Player player, DungeonRun run, int slot, ClickType click) {
        Services.BossRoster roster = Services.bossRoster;
        if (roster == null || slot >= roster.ids().size() || slot >= 45) {
            return;
        }
        Room room = run.start();
        if (room.state == Room.State.FIGHTING) {
            manager.error(player, "이미 싸우는 중이에요. 메뉴의 정리로 먼저 끝내 주세요.");
            return;
        }
        String id = roster.ids().get(slot);
        String refusal = roster.refusal(player, id);
        if (refusal != null) {
            manager.error(player, refusal);
            return;
        }
        boolean strong = !roster.oneForm(id) && click.isShiftClick();
        boolean awakened = roster.oneForm(id) || click.isRightClick();
        clear(run, room);
        room.type = RoomType.BOSS;
        room.state = Room.State.IDLE;
        roster.prepare(room, id, awakened, strong);
        // The room looks like that boss's own, so its entrance can be seen as in a run.
        room.theme = roster.theme(room);
        RoomBuilder.build(room, manager.random());
        player.closeInventory();
        // The boss rises in the middle: the player waits by the south wall, facing it, as from a doorway.
        Location wait = room.center().add(0, 0, BOSS_DISTANCE);
        wait.setYaw(180);
        wait.setPitch(0);
        player.teleport(wait);
        room.enteredBy = Dir.SOUTH;
        manager.info(player, "연습: " + roster.name(id) + (strong && awakened ? "(강한 각성)" : awakened ? "(각성)" : strong ? "(강한 기운)" : "")
                + "을(를) 불러요. D" + run.depth + " · " + run.run + "회차 · " + run.partySize + "명 기준이에요.");
    }

    private void clickMobs(Player player, DungeonRun run, int slot, ClickType click) {
        Services.MobSpawns mobs = Services.mobs;
        if (mobs == null) {
            return;
        }
        Choice choice = choice(player);
        if (slot == ACTION) {
            clear(run, run.start());
            manager.info(player, "연습: 방을 정리했어요.");
            return;
        }
        if (slot >= AFFIX_ROW && slot < AFFIX_ROW + 9) {
            List<String> affixes = mobs.affixIds();
            if (slot - AFFIX_ROW < affixes.size()) {
                String id = affixes.get(slot - AFFIX_ROW);
                if (!choice.affixes.remove(id)) {
                    choice.affixes.add(id);
                }
                open(player, Page.MOBS);
            }
            return;
        }
        List<String> ids = mobs.kindIds();
        if (slot >= ids.size() || slot >= AFFIX_ROW) {
            return;
        }
        Room room = run.start();
        String id = ids.get(slot);
        boolean elite = click.isRightClick();
        int count = click == ClickType.SHIFT_LEFT ? PACK_CALL : 1;
        for (int i = 0; i < count; i++) {
            mobs.spawnKind(run, room, spawnPoint(player, room, i), id, elite, choice.affixes);
        }
        player.playSound(player.getLocation(), Sound.ENTITY_ZOMBIE_VILLAGER_CURE, 0.3f, 1.6f);
    }

    /** A few blocks in front of the player, kept inside the walls, on the floor; spread out for several. */
    private static Location spawnPoint(Player player, Room room, int index) {
        Vector ahead = player.getLocation().getDirection().setY(0);
        if (ahead.lengthSquared() < 1.0e-4) {
            ahead = new Vector(0, 0, 1);
        }
        ahead.normalize().multiply(SPAWN_AHEAD);
        Vector side = new Vector(-ahead.getZ(), 0, ahead.getX()).normalize().multiply((index - 2) * 1.5);
        Location at = player.getLocation().add(ahead).add(index == 0 ? new Vector() : side);
        double minX = room.origin.getX() + 2;
        double minZ = room.origin.getZ() + 2;
        double max = Room.SIZE - 3;
        at.setX(Math.clamp(at.getX(), minX, minX + max - 1));
        at.setZ(Math.clamp(at.getZ(), minZ, minZ + max - 1));
        at.setY(room.origin.getY() + 1);
        return at;
    }

    // ---- the room -----------------------------------------------------------------------

    /**
     * Takes everything out of the room: a running boss fight (its handler cleans up), the mobs called in, the
     * reward altar and the rest of what modules tracked. The room waits as an empty start room again.
     */
    void clear(DungeonRun run, Room room) {
        // A beaten boss's fight is still held by the boss module after the room went back to a start room.
        RoomHandler handler = Services.handlers.get(RoomType.BOSS);
        if (handler != null) {
            try {
                handler.removed(run, room);
            } catch (RuntimeException e) {
                manager.report(handler, "removed", e);
            }
        }
        manager.hideBossBar(run);
        room.mobs.forEach(Entity::remove);
        room.mobs.clear();
        room.entities.forEach(Entity::remove);
        room.entities.clear();
        if (room.origin != null) {
            BoundingBox box = BoundingBox.of(room.origin, room.origin.clone().add(Room.SIZE, Room.HEIGHT, Room.SIZE));
            for (Entity entity : room.origin.getWorld().getNearbyEntities(box)) {
                if (!(entity instanceof Player) && entity instanceof LivingEntity && DungeonManager.isDungeonCreature(entity)) {
                    entity.remove();
                }
            }
        }
        room.data.clear();
        room.boss = null;
        room.type = RoomType.START;
        room.state = Room.State.IDLE;
        room.enteredTick = -1;
        if (room.theme != null) {
            room.theme = null;
            RoomBuilder.build(room, manager.random());
        }
    }

    /** The practice boss is down; the room stays as it is (the reward altar can be tried) but fights no more. */
    void bossBeaten(DungeonRun run, Room room) {
        manager.hideBossBar(run);
        room.type = RoomType.START;
        for (Player player : manager.players(run)) {
            manager.info(player, "연습: 보스를 쓰러뜨렸어요. 보상 제단도 써 볼 수 있어요. 정리하면 치워져요.");
        }
    }

    // ---- helpers ------------------------------------------------------------------------

    private static void ding(Player player) {
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.4f);
    }

    private static ItemStack icon(Material type, String name, NamedTextColor color, String... lore) {
        return DungeonItems.icon(type, 1, name, color, lore);
    }

    private static ItemStack withHint(ItemStack item, List<String> hint) {
        ItemStack copy = item.clone();
        copy.editMeta(meta -> {
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            for (String line : hint) {
                lore.add(Component.text(line, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
        });
        return copy;
    }

}
