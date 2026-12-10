package moe.mchdf.util.listener;

import moe.mchdf.util.Stealth;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.plugin.Plugin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Server-wide chat announcements for notable enchanting, styled with MiniMessage.
 * Only strong results are announced, to keep chat clean:
 * <ul>
 *   <li>강력한 인챈트: enchanting table gave one enchantment at its max level (max level 3+).</li>
 *   <li>대박 인챈트: enchanting table gave two or more such enchantments.</li>
 *   <li>모루 강화 성공: anvil added or upgraded an enchantment to its max level (max 3+), or added Mending.</li>
 *   <li>완벽한 단조: anvil result has 4+ enchantments, all at max level and no curses.</li>
 * </ul>
 * Hidden admins are never announced. Enchantment and item names are translated by each client.
 */
public final class EnchantAnnounceListener implements Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String RULE = "<st>" + " ".repeat(64) + "</st>";

    /*
     * Layout: titles are centered on the rule (64 struck-through spaces); the leading padding was
     * measured from in-game screenshots. A bold space is 1px wider than a normal one, so mixing them
     * gives finer steps. Body lines are left-aligned with the same indent, because translated item
     * and enchantment names have a different width in every client language.
     */
    private static final String INDENT = "  ";

    private static String pad(int spaces, int boldSpaces) {
        return " ".repeat(spaces) + (boldSpaces > 0 ? "<bold>" + " ".repeat(boldSpaces) + "</bold>" : "");
    }

    private static final String STRONG = String.join("\n",
            "<gradient:#7B2FF7:#F5A3FF:#7B2FF7>" + RULE + "</gradient>",
            pad(22, 2) + "<#9B59FF>✦</#9B59FF> <bold><gradient:#B57BFF:#7B2FF7>인 챈 트</gradient></bold> <#9B59FF>✦</#9B59FF>",
            INDENT + "<white><player></white><gray>님의 </gray><item><gray>에</gray>",
            INDENT + "<enchants><gray>의 마력이 깃들었습니다!</gray>",
            "<gradient:#7B2FF7:#F5A3FF:#7B2FF7>" + RULE + "</gradient>");

    private static final String JACKPOT = String.join("\n",
            "<rainbow>" + RULE + "</rainbow>",
            pad(17, 1) + "<bold><rainbow>✦  대 박   인 챈 트  ✦</rainbow></bold>",
            INDENT + "<white><player></white><gray>님이 </gray><item><gray>에서</gray>",
            INDENT + "<enchants><gray>을(를) 뽑았습니다!</gray>",
            "<rainbow:2>" + RULE + "</rainbow>");

    private static final String ANVIL = String.join("\n",
            INDENT + "<#C9CED6>⚒  모루</#C9CED6>   <white><player></white><gray>님이 </gray><item><gray>을(를) 강화했습니다</gray>",
            INDENT + "     <dark_gray>└</dark_gray> <enchants>   <dark_gray>· <cost> 레벨 소모</dark_gray>");

    private static final String PERFECT = String.join("\n",
            "<gradient:#FF6A00:#FFE680:#FF6A00>" + RULE + "</gradient>",
            pad(19, 0) + "<#FFB347>⚒</#FFB347>  <bold><gradient:#FFD36E:#FF8C00>완 벽 한   단 조</gradient></bold>  <#FF8C00>⚒</#FF8C00>",
            INDENT + "<white><player></white><gray>님의 </gray><item><gray>이(가) 전설의 장비로 거듭났습니다</gray>",
            "<enchants>",
            "<gradient:#FF6A00:#FFE680:#FF6A00>" + RULE + "</gradient>");

    private final Plugin plugin;

    public EnchantAnnounceListener(Plugin plugin) {
        this.plugin = plugin;
    }

    // ---- enchanting table ------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent event) {
        Player player = event.getEnchanter();
        if (Stealth.isHidden(player)) {
            return;
        }
        Map<Enchantment, Integer> enchants = event.getEnchantsToAdd();
        long maxed = enchants.entrySet().stream().filter(e -> isStrongMax(e.getKey(), e.getValue())).count();
        if (maxed == 0) {
            return;
        }
        ItemStack result = enchantedCopy(event.getItem(), enchants);
        if (maxed >= 2) {
            broadcast(JACKPOT, player, result, inlineList(enchants, "#FF77E9", "<bold><#B57BFF>"), null);
        } else {
            broadcast(STRONG, player, result, inlineList(enchants, "#D59CFF", "<#9B59FF>"), null);
        }
    }

    // ---- anvil -----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAnvilTake(InventoryClickEvent event) {
        if (!(event.getInventory() instanceof AnvilInventory anvil)
                || !(event.getView() instanceof AnvilView view)
                || event.getRawSlot() != 2
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        ItemStack result = event.getCurrentItem();
        ItemStack left = anvil.getItem(0);
        if (result == null || result.isEmpty() || left == null || left.isEmpty()) {
            return;
        }
        ItemStack resultCopy = result.clone();
        Map<Enchantment, Integer> before = enchantsOf(left);
        int cost = view.getRepairCost();

        // The click may still fail (not enough levels, full cursor...). It succeeded if the
        // left input was consumed by the next tick.
        Bukkit.getScheduler().runTask(plugin, () -> {
            ItemStack leftNow = anvil.getItem(0);
            if ((leftNow == null || leftNow.isEmpty()) && !Stealth.isHidden(player)) {
                announceAnvil(player, resultCopy, before, cost);
            }
        });
    }

    private void announceAnvil(Player player, ItemStack result, Map<Enchantment, Integer> before, int cost) {
        Map<Enchantment, Integer> after = enchantsOf(result);
        Map<Enchantment, Integer> gained = new LinkedHashMap<>();
        after.forEach((enchant, level) -> {
            if (level > before.getOrDefault(enchant, 0)) {
                gained.put(enchant, level);
            }
        });
        if (gained.isEmpty()) {
            return; // rename or repair only
        }

        boolean perfect = after.size() >= 4 && after.entrySet().stream()
                .allMatch(e -> !e.getKey().isCursed() && e.getValue() >= e.getKey().getMaxLevel());
        if (perfect) {
            broadcast(PERFECT, player, result, bulletList(after), null);
            return;
        }
        boolean strong = gained.entrySet().stream()
                .anyMatch(e -> isStrongMax(e.getKey(), e.getValue()) || e.getKey().equals(Enchantment.MENDING));
        if (strong) {
            broadcast(ANVIL, player, result, inlineList(gained, "#FFB347", "<#FF8C00>"),
                    Placeholder.unparsed("cost", String.valueOf(cost)));
        }
    }

    // ---- formatting ------------------------------------------------------------------

    private static void broadcast(String template, Player player, ItemStack item, Component enchants,
                                  TagResolver extra) {
        TagResolver.Builder resolver = TagResolver.builder()
                .resolver(Placeholder.component("player", player.displayName()))
                .resolver(Placeholder.component("item", item.displayName()))
                .resolver(Placeholder.component("enchants", enchants));
        if (extra != null) {
            resolver.resolver(extra);
        }
        Bukkit.broadcast(Component.newline().append(MM.deserialize(template, resolver.build())));
    }

    /** "날카로움 V, 약탈 III" with the given name color and level style. */
    private static Component inlineList(Map<Enchantment, Integer> enchants, String nameColor, String levelStyle) {
        StringBuilder template = new StringBuilder();
        TagResolver.Builder resolver = TagResolver.builder();
        int i = 0;
        for (Map.Entry<Enchantment, Integer> entry : enchants.entrySet()) {
            if (i > 0) {
                template.append("<gray>, </gray>");
            }
            template.append("<").append(nameColor).append("><e").append(i).append("></").append(nameColor).append(">");
            String level = levelText(entry.getKey(), entry.getValue());
            if (!level.isEmpty()) {
                template.append(" ").append(levelStyle).append(level).append("<reset>");
            }
            resolver.resolver(Placeholder.component("e" + i, name(entry.getKey())));
            i++;
        }
        return MM.deserialize(template.toString(), resolver.build());
    }

    /** One "✦ 날카로움 V" line per enchantment. */
    private static Component bulletList(Map<Enchantment, Integer> enchants) {
        List<Component> lines = enchants.entrySet().stream()
                .map(e -> MM.deserialize(INDENT + "    <#FFB347>✦</#FFB347>  <#FFD36E><name> <level></#FFD36E>",
                        Placeholder.component("name", name(e.getKey())),
                        Placeholder.unparsed("level", levelText(e.getKey(), e.getValue()))))
                .toList();
        return Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), lines);
    }

    private static Component name(Enchantment enchant) {
        // The enchantment's name, translated by each client, without the level or curse coloring.
        return enchant.description().color(null);
    }

    /** Roman numeral level, or nothing for single-level enchantments like Mending. */
    private static String levelText(Enchantment enchant, int level) {
        if (enchant.getMaxLevel() == 1 && level == 1) {
            return "";
        }
        String[] roman = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return level >= 1 && level <= roman.length ? roman[level - 1] : String.valueOf(level);
    }

    // ---- helpers ---------------------------------------------------------------------

    private static boolean isStrongMax(Enchantment enchant, int level) {
        return enchant.getMaxLevel() >= 3 && level >= enchant.getMaxLevel();
    }

    private static Map<Enchantment, Integer> enchantsOf(ItemStack item) {
        if (item.getItemMeta() instanceof EnchantmentStorageMeta book) {
            return new LinkedHashMap<>(book.getStoredEnchants());
        }
        return new LinkedHashMap<>(item.getEnchantments());
    }

    /** The item as it will look after enchanting, so its hover tooltip shows the enchantments. */
    private static ItemStack enchantedCopy(ItemStack item, Map<Enchantment, Integer> enchants) {
        if (item.getType() == Material.BOOK) {
            ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
            book.editMeta(EnchantmentStorageMeta.class,
                    meta -> enchants.forEach((e, l) -> meta.addStoredEnchant(e, l, true)));
            return book;
        }
        ItemStack copy = item.clone();
        copy.addUnsafeEnchantments(enchants);
        return copy;
    }
}
