package moe.mchdf.util.dungeon;

import moe.mchdf.util.dungeon.PowerType.Category;
import moe.mchdf.util.dungeon.PowerType.Rarity;
import moe.mchdf.util.mod.Wire;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Everything a player reads about their power-ups: the hotbar-7 indicator, the chat list, the icon of a
 * power-up in the shop and the feedback of getting one.
 */
final class PowerDisplay {

    /** Above this many lore lines the indicator shows totals per category instead of every power-up. */
    static final int MAX_LORE_LINES = 25;
    private static final int LORE_WIDTH = 26;
    /** How the status of a power-up begins that does nothing at the moment. */
    private static final String OFF = "꺼짐";

    private final PowerModule module;
    private final DungeonApi api;

    PowerDisplay(PowerModule module, DungeonApi api) {
        this.module = module;
        this.api = api;
    }

    // ---- indicator --------------------------------------------------------------------------

    ItemStack indicator(Player player) {
        PowerState ps = module.state(player);
        DungeonRun run = api.run(player);
        PlayerState state = api.state(player);
        int total = ps == null ? 0 : ps.total();
        List<Component> lore = new ArrayList<>();
        if (ps == null || total == 0) {
            lore.add(line("아직 얻은 파워업이 없어요.", NamedTextColor.GRAY));
        } else {
            List<Component> full = listLines(player, ps, run);
            lore.addAll(full.size() + 1 > MAX_LORE_LINES ? compactLines(ps, run) : full);
            lore.add(line("우클릭: 채팅에 전체 목록", NamedTextColor.DARK_GRAY));
        }
        if (run != null && state != null) {
            for (DungeonModule other : api.modules()) {
                other.indicatorLore(run, player, state, lore);
            }
        }
        ItemStack item = new ItemStack(total == 0 ? Material.GRAY_DYE : Material.NETHER_STAR);
        String name = total == 0 ? "파워업 없음" : "파워업 · " + total + "개";
        item.editMeta(meta -> {
            meta.displayName(line(name, total == 0 ? NamedTextColor.GRAY : NamedTextColor.LIGHT_PURPLE));
            meta.lore(lore);
            meta.setMaxStackSize(99);
            meta.getPersistentDataContainer().set(DungeonItems.TAG, PersistentDataType.STRING, "indicator");
        });
        item.setAmount(Math.clamp(total, 1, 99));
        return item;
    }

    /** Every power-up under its category, the combos and the totals. */
    private List<Component> listLines(Player player, PowerState ps, @Nullable DungeonRun run) {
        List<Component> lines = new ArrayList<>();
        for (Category category : Category.values()) {
            boolean header = false;
            for (PowerType type : PowerType.values()) {
                int count = ps.count(type);
                if (type.category != category || count == 0) {
                    continue;
                }
                if (!header) {
                    lines.add(line(category.label, NamedTextColor.GRAY));
                    header = true;
                }
                lines.add(line(" " + type.label, type.rarity.color)
                        .append(Component.text(" " + count + "/" + type.max + " ", NamedTextColor.GRAY))
                        .append(Component.text(status(player, ps, run, type), NamedTextColor.DARK_AQUA)));
            }
        }
        addCombosAndTotals(lines, ps, run);
        return lines;
    }

    /** One line per category, for a list too long for a tooltip. */
    private List<Component> compactLines(PowerState ps, @Nullable DungeonRun run) {
        List<Component> lines = new ArrayList<>();
        for (Category category : Category.values()) {
            int kinds = 0;
            int stacks = 0;
            for (PowerType type : PowerType.values()) {
                if (type.category == category && ps.has(type)) {
                    kinds++;
                    stacks += ps.count(type);
                }
            }
            if (kinds > 0) {
                lines.add(line(category.label, NamedTextColor.GRAY)
                        .append(Component.text(" " + kinds + "종 · " + stacks + "개", NamedTextColor.WHITE)));
            }
        }
        addCombosAndTotals(lines, ps, run);
        return lines;
    }

    private void addCombosAndTotals(List<Component> lines, PowerState ps, @Nullable DungeonRun run) {
        if (!ps.combos.isEmpty()) {
            lines.add(line("조합", NamedTextColor.GRAY));
            for (PowerCombo combo : ps.combos) {
                lines.add(line(" " + combo.label, NamedTextColor.LIGHT_PURPLE));
            }
        }
        lines.add(line("합계", NamedTextColor.GRAY));
        lines.add(line(" " + totals(ps, run), NamedTextColor.WHITE));
    }

    /** What the power-up does right now: its numbers, or why it is off. */
    private String status(Player player, PowerState ps, @Nullable DungeonRun run, PowerType type) {
        if (type.family != null) {
            String family = module.family(player);
            if (!type.family.equals(family)) {
                String label = PowerType.familyLabel(family);
                return label.isEmpty() ? OFF : OFF + "(지금 무기: " + label + ")";
            }
        }
        if (type.partyOnly() && (run == null || !module.partyActive(run))) {
            return OFF + "(혼자예요)";
        }
        if (type == PowerType.SECOND_WIND) {
            return ps.secondWindUsed ? "이번 층 사용함" : "이번 층 남음";
        }
        if (type == PowerType.REVIVE_OATH) {
            return ps.oathUsed ? "이번 층 사용함" : "이번 층 남음";
        }
        return type.summary(ps.count(type));
    }

    /** The always-on sums, after the caps: "공격력 +59% · 흡혈 6% · 최대 체력 -6". */
    private String totals(PowerState ps, @Nullable DungeonRun run) {
        List<String> parts = new ArrayList<>();
        double damage = PowerType.BLADE_DAMAGE * ps.count(PowerType.SHARP_BLADE)
                + (ps.has(PowerType.BLOOD_PACT) ? PowerType.PACT_DAMAGE : 0)
                + (ps.has(PowerType.GLASS_CANNON) ? PowerType.GLASS_DAMAGE : 0);
        if (damage > 0) {
            double cap = Stats.DAMAGE_CAP + (run == null ? 0 : CoreRunBlessing.damageCapBonus(run.run));
            parts.add("공격력 +" + PowerType.percent(Math.min(cap, damage)));
        }
        if (run != null && CoreRunBlessing.level(run.run) > 0) {
            parts.add("회차 가호 " + CoreRunBlessing.level(run.run) + "단계(피해 +"
                    + PowerType.percent(CoreRunBlessing.DAMAGE * CoreRunBlessing.level(run.run)) + ")");
        }
        double reduction = PowerType.IRON_REDUCTION * ps.count(PowerType.IRON_CLAD)
                + (ps.has(PowerType.GUARDIAN_BOND) && run != null && module.partyActive(run) ? PowerType.BOND_REDUCTION : 0);
        if (reduction > 0) {
            parts.add("받는 피해 -" + PowerType.percent(Math.min(Stats.REDUCTION_CAP, reduction)));
        }
        if (ps.has(PowerType.GLASS_CANNON)) {
            parts.add("받는 피해 +" + PowerType.percent(PowerType.GLASS_TAKEN - 1));
        }
        double speed = Math.min(Stats.SPEED_CAP, PowerType.FOOT_SPEED * ps.count(PowerType.LIGHT_FOOT)
                + (ps.has(PowerType.SLOW_HEART) ? PowerType.HEART_SPEED : 0));
        if (speed != 0) {
            parts.add("이동 속도 " + (speed > 0 ? "+" : "-") + PowerType.percent(Math.abs(speed)));
        }
        if (ps.has(PowerType.QUICK_HANDS)) {
            parts.add("공격 속도 +" + PowerType.percent(PowerType.QUICK_ATTACK_SPEED * ps.count(PowerType.QUICK_HANDS)));
        }
        if (ps.has(PowerType.LONG_REACH)) {
            parts.add("근접 사거리 +" + PowerType.number(PowerType.REACH_BLOCKS * ps.count(PowerType.LONG_REACH)));
        }
        if (ps.has(PowerType.OVERCHARGE)) {
            parts.add("과충전 최대 +" + PowerType.percent(PowerType.OVERCHARGE_DAMAGE * ps.count(PowerType.OVERCHARGE)));
        }
        if (ps.has(PowerType.SONIC_REACH)) {
            parts.add("공명포 사거리 " + PowerType.number(WeaponResonance.range(
                    PowerType.SONIC_REACH_BLOCKS * ps.count(PowerType.SONIC_REACH))));
        }
        if (ps.has(PowerType.MULTI_SHOT)) {
            parts.add("멀티 샷 " + PowerType.percent(PowerType.MULTI_SHOT_CHANCE * ps.count(PowerType.MULTI_SHOT)));
        }
        if (ps.has(PowerType.DEEP_STAB)) {
            parts.add("박힌 비도마다 +" + PowerType.percent(PowerType.DEEP_STAB_DAMAGE * ps.count(PowerType.DEEP_STAB)));
        }
        if (ps.has(PowerType.LIFESTEAL)) {
            parts.add("흡혈 " + PowerType.percent(PowerEffects.lifestealFraction(ps, false)));
        }
        double health = PowerModule.healthBonus(ps);
        if (health != 0) {
            parts.add("최대 체력 " + (health > 0 ? "+" : "-") + PowerType.number(Math.abs(health)));
        }
        if (ps.has(PowerType.GREED)) {
            parts.add("은화 +" + PowerType.percent(PowerType.GREED_SILVER));
        }
        return parts.isEmpty() ? "바뀐 수치 없음" : String.join(" · ", parts);
    }

    // ---- equipment window -------------------------------------------------------------------

    /** The player's power-ups and combos as lines of the equipment window. */
    void gear(Player player, @Nullable DungeonRun run, GearSheet sheet) {
        PowerState ps = module.state(player);
        if (ps == null) {
            return;
        }
        for (PowerType type : PowerType.values()) {
            int count = ps.count(type);
            if (count == 0) {
                continue;
            }
            sheet.stacks.put(type, count);
            String tone = switch (type.rarity) {
                case COMMON -> "TEXT";
                case RARE -> "BLUE";
                case MYSTIC -> "GOLD";
                case TRADE -> "RED";
            };
            List<Wire.GearNote> notes = new ArrayList<>();
            notes.add(GearSheet.note(type.text));
            String status = status(player, ps, run, type);
            // A power-up that cannot be stacked does what its text says, unless something is the matter with it.
            if (type.max > 1 || !status.equals(type.summary(count))) {
                notes.add(GearSheet.note(status.startsWith(OFF) ? "RED" : "GREEN", "지금", status));
            }
            sheet.powers.add(new Wire.GearRow(type.label, count + "/" + type.max, tone, notes));
        }
        if (!ps.combos.isEmpty()) {
            sheet.powers.add(GearSheet.heading("조합"));
            for (PowerCombo combo : ps.combos) {
                sheet.powers.add(new Wire.GearRow(combo.label, null, "VIOLET", List.of(GearSheet.note(combo.text))));
            }
        }
    }

    // ---- chat list --------------------------------------------------------------------------

    void showList(Player player) {
        PowerState ps = module.state(player);
        if (ps == null || ps.total() == 0) {
            api.info(player, "아직 얻은 파워업이 없어요.");
            player.sendMessage(STATS_BUTTON);
            return;
        }
        DungeonRun run = api.run(player);
        player.sendMessage(Component.text("파워업 · " + ps.total() + "개", NamedTextColor.GOLD));
        for (Category category : Category.values()) {
            for (PowerType type : PowerType.values()) {
                int count = ps.count(type);
                if (type.category != category || count == 0) {
                    continue;
                }
                player.sendMessage(Component.text(" [" + type.rarity.label + "] " + type.label, type.rarity.color)
                        .append(Component.text(" " + count + "/" + type.max, NamedTextColor.GRAY))
                        .append(Component.text(" · " + status(player, ps, run, type), NamedTextColor.DARK_AQUA))
                        .append(Component.text(" — " + type.text, NamedTextColor.GRAY)));
            }
        }
        for (PowerCombo combo : ps.combos) {
            player.sendMessage(Component.text(" [조합] " + combo.label, NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text(" — " + combo.text, NamedTextColor.GRAY)));
        }
        player.sendMessage(Component.text(" 합계 ", NamedTextColor.GRAY)
                .append(Component.text(totals(ps, run), NamedTextColor.WHITE)));
        player.sendMessage(STATS_BUTTON);
    }

    /** Opens /던전 스탯, the whole of the player's numbers with weapon, armour and blessing worked in. */
    static final Component STATS_BUTTON = Component.text(" [내 스탯 보기]", NamedTextColor.AQUA)
            .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/던전 스탯"))
            .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(
                    Component.text("무기·갑옷·회차 가호까지 반영한 지금 수치를 봐요", NamedTextColor.GRAY)));

    // ---- option icon ------------------------------------------------------------------------

    /**
     * How a power-up shows as an option: icon by category, name in the rarity's colour (glint for 신비), the
     * effect, the stacks now and after, and the combo taking it would complete.
     *
     * @param clickHint the last line, or null for none
     */
    ItemStack optionIcon(Player player, PowerType type, @Nullable String clickHint) {
        PowerState ps = module.state(player);
        int count = ps == null ? 0 : ps.count(type);
        List<Component> lore = new ArrayList<>();
        String kind = type.family == null ? type.category.label
                : type.category.label + "(" + PowerType.familyLabel(type.family) + ")";
        lore.add(line(type.rarity.label, type.rarity.color)
                .append(Component.text(" · " + kind, NamedTextColor.GRAY)));
        for (String part : wrap(type.text)) {
            lore.add(line(part, NamedTextColor.WHITE));
        }
        if (count >= type.max) {
            lore.add(line("지금 " + count + "/" + type.max + " · 이미 최대예요", NamedTextColor.RED));
        } else {
            lore.add(line("지금 " + count + "/" + type.max + " → 고르면 " + (count + 1) + "/" + type.max,
                    NamedTextColor.GRAY));
            if (type.max > 1) {
                lore.add(line("고른 뒤: " + type.summary(count + 1), NamedTextColor.DARK_AQUA));
            }
            if (type.family != null && !type.family.equals(module.family(player))) {
                lore.add(line("지금 무기로는 꺼져 있어요.", NamedTextColor.RED));
            }
            if (ps != null) {
                for (PowerCombo combo : completes(ps, type)) {
                    lore.add(line("고르면 조합 완성: " + combo.label, NamedTextColor.LIGHT_PURPLE));
                    lore.add(line(" " + combo.text, NamedTextColor.GRAY));
                }
            }
        }
        if (clickHint != null) {
            lore.add(line(clickHint, NamedTextColor.YELLOW));
        }
        ItemStack item = type.picture();
        item.editMeta(meta -> {
            meta.displayName(line(type.label, type.rarity.color));
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            if (type.rarity == Rarity.MYSTIC) {
                meta.setEnchantmentGlintOverride(true);
            }
        });
        return item;
    }

    /** The same for the mod's shop window. */
    Wire.Supply supply(Player player, PowerType type) {
        PowerState ps = module.state(player);
        int count = ps == null ? 0 : ps.count(type);
        List<String> texts = new ArrayList<>();
        texts.add(type.blurb());
        if (type.family != null && !type.family.equals(module.family(player))) {
            texts.add("지금 무기로는 꺼져 있어요");
        }
        if (ps != null) {
            for (PowerCombo combo : completes(ps, type)) {
                texts.add("조합 완성: " + combo.label);
            }
        }
        String value = type.valueLabel();
        return new Wire.Supply(type.icon(player), type.rarity.ordinal(), type.rarity.label, String.join("\n", texts), count, type.max,
                value, value == null || count == 0 ? null : type.valueAmount(count), value == null ? null : type.valueAmount(count + 1));
    }

    /** The combos one more stack of {@code type} would switch on. */
    static EnumSet<PowerCombo> completes(PowerState ps, PowerType type) {
        EnumSet<PowerCombo> after = PowerCombo.of(other -> ps.count(other) + (other == type ? 1 : 0));
        after.removeAll(ps.combos);
        return after;
    }

    // ---- pick feedback ----------------------------------------------------------------------

    /** The action bar of a pick: "+ 이름 (2/5) · 피해 +16% · 파워업 9개". */
    Component pickedBar(PowerState ps, PowerType type) {
        int count = ps.count(type);
        Component bar = Component.text(type.rarity.label, type.rarity.color)
                .append(Component.text(" + " + type.label, NamedTextColor.WHITE));
        if (type.rarity == Rarity.TRADE) {
            return bar.append(Component.text(" · " + type.summary(count), NamedTextColor.GRAY));
        }
        return bar.append(Component.text(" (" + count + "/" + type.max + ") · " + type.summary(count)
                + " · 파워업 " + ps.total() + "개", NamedTextColor.GRAY));
    }

    /** Tells the party that the player took a 신비 or a 거래. */
    void announce(DungeonRun run, Player player, PowerType type) {
        String who = PlainTextComponentSerializer.plainText().serialize(player.displayName());
        for (Player member : api.players(run)) {
            api.info(member, who + " 님이 " + type.rarity.label + " " + type.label + objectParticle(type.label)
                    + " 골랐어요.");
        }
    }

    /** The action bar and sound of a power-up given at once (a purchase), and the party's chat line for 신비 and 거래. */
    void picked(DungeonRun run, Player player, PowerState ps, PowerType type) {
        player.sendActionBar(pickedBar(ps, type));
        switch (type.rarity) {
            case COMMON -> player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
            case RARE -> player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            case MYSTIC -> {
                player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                player.showTitle(Title.title(Component.text(type.label, NamedTextColor.GOLD),
                        Component.text("신비 파워업", NamedTextColor.GRAY),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1000), Duration.ofMillis(300))));
            }
            case TRADE -> player.playSound(player.getLocation(), Sound.ENTITY_WITHER_AMBIENT, 0.6f, 0.5f);
        }
        if (type.rarity == Rarity.MYSTIC || type.rarity == Rarity.TRADE) {
            announce(run, player, type);
        }
    }

    void comboCompleted(Player player, PowerCombo combo) {
        player.sendActionBar(Component.text("조합 완성: ", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(combo.label, NamedTextColor.WHITE))
                .append(Component.text(" · " + combo.text, NamedTextColor.GRAY)));
        player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1f);
    }

    // ---- helpers ----------------------------------------------------------------------------

    static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    /** A plain labelled item with gray lore. */
    static ItemStack icon(Material type, int amount, String name, TextColor color, String... lore) {
        ItemStack item = new ItemStack(type, Math.clamp(amount, 1, 64));
        item.editMeta(meta -> {
            meta.displayName(line(name, color));
            List<Component> lines = new ArrayList<>();
            for (String text : lore) {
                lines.add(line(text, NamedTextColor.GRAY));
            }
            meta.lore(lines);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        });
        return item;
    }

    /** Whether the item is the dungeon weapon of hotbar slot 1. */
    static boolean isWeapon(@Nullable ItemStack item) {
        return item != null && !item.isEmpty() && "weapon".equals(
                item.getPersistentDataContainer().get(DungeonItems.TAG, PersistentDataType.STRING));
    }

    /** "을" after a final consonant, "를" otherwise. */
    static String objectParticle(String word) {
        char last = word.charAt(word.length() - 1);
        if (last < 0xAC00 || last > 0xD7A3) {
            return "를";
        }
        return (last - 0xAC00) % 28 == 0 ? "를" : "을";
    }

    /** Breaks a text at spaces into lines short enough for a tooltip. */
    static List<String> wrap(String text) {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!current.isEmpty() && current.length() + 1 + word.length() > LORE_WIDTH) {
                lines.add(current.toString());
                current.setLength(0);
            }
            if (!current.isEmpty()) {
                current.append(' ');
            }
            current.append(word);
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }
}
