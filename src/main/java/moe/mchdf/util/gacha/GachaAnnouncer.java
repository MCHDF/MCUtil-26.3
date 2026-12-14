package moe.mchdf.util.gacha;

import moe.mchdf.util.custom.CustomItem;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Tells players about a gacha result, following the "가챠 알림" page of the shop editor design.
 *
 * <pre>
 * tier       action bar  chat          title                       sound            firework
 * common     self        -             -                           pickup, self     -
 * rare       self        self          -                           orb, self        -
 * epic       self        self          self                        level up, self   -
 * legendary  self        whole server  self                        toast, self      over the vault
 * mythic     self        whole server  whole server ("신화 등장")  toast, everyone  over the vault
 * </pre>
 *
 * Messages are MiniMessage templates. Item pictures ({@code <sprite>}) and player faces ({@code <head>})
 * render on 26.3 clients without a resource pack. Vanilla item names are translation keys, so each player
 * sees them in their own game language.
 */
final class GachaAnnouncer {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    // ---- templates (from the "알림 문구 명세" board) ---------------------------------

    private static final String PREFIX = "<click:run_command:/gacha info><hover:show_text:'<gray>전설 확정까지 <white><pity>회</white>"
            + "<newline>신화 확정까지 <white><mythic_pity>회</white><newline>클릭하면 확률표를 열어요</gray>'>"
            + "<dark_gray>[가챠]</dark_gray></hover></click>";
    /** Every pull, so the player always sees how far the certain legendary is. */
    private static final String ACTION_BAR = "<tag> <icon> <white><item></white>  <dark_gray>|</dark_gray>  <pity_left>";
    private static final String PITY_LEFT = "<gray>전설 확정까지 <white><left>회</white></gray>";
    private static final String PITY_RESET = "<gold>전설 천장 초기화</gold> <gray>· 다음 확정까지 <white><left>회</white></gray>";
    /** Shown from the pull after which the normal pool's legendary odds are raised. */
    private static final String RISING = " <dark_gray>·</dark_gray> <gold>전설 확률 상승 중 · <chance>%</gold>";
    private static final String MYTHIC_PITY_LEFT = "<gray>신화 <white><left>회</white></gray>";
    private static final String MYTHIC_PITY_RESET = "<red>신화 천장 초기화</red> <gray>· 다음 <white><left>회</white></gray>";
    private static final String SELF_CHAT = "<prefix> <tag> <icon> <item><gray><josa> 뽑았어요</gray>";
    private static final String LEGENDARY_CHAT = "<prefix> <head> <yellow><player></yellow><gray>님이 <vault>에서</gray> <tag> <icon> "
            + "<gold><item></gold><gray><josa> 뽑았어요!</gray><newline><buttons>";
    private static final String MYTHIC_CHAT = "<line><newline><tag> <head> <yellow><player></yellow><gray>님이 <vault>에서</gray> <icon> "
            + "<gradient:#FF5555:#FFAA00:#FFFF55><bold><item></bold></gradient><gray><josa> 뽑았어요!</gray><newline><buttons>"
            + "<newline><line>";
    private static final String LINE = "<gradient:#FF5555:#FFFF55><st>" + " ".repeat(40) + "</st></gradient>";
    private static final String SUBTITLE_SELF = "<icon> <white><item></white>";
    private static final String SUBTITLE_OTHERS = "<head> <yellow><player></yellow> <gray>·</gray> <icon> <white><item></white>";

    private static final Map<Tier, String> TAGS = Map.of(
            Tier.COMMON, "<gray>[일반]</gray>",
            Tier.RARE, "<gradient:#55FFFF:#00AAAA>[희귀]</gradient>",
            Tier.EPIC, "<gradient:#FF55FF:#AA00AA>[영웅]</gradient>",
            Tier.LEGENDARY, "<gradient:#FFAA00:#FFFF55><bold>[전설]</bold></gradient>",
            Tier.MYTHIC, "<gradient:#FF5555:#FFAA00:#FFFF55><bold>[신화]</bold></gradient>");

    /** Title while the grade is hidden, then once revealed. {@code <word>} is the grade or "신화 등장". */
    private static final Map<Tier, String> TITLE_HIDDEN = Map.of(
            Tier.EPIC, "<light_purple><obf><word></obf></light_purple>",
            Tier.LEGENDARY, "<gold><obf><word></obf></gold>",
            Tier.MYTHIC, "<red><obf><word></obf></red>");
    private static final Map<Tier, String> TITLE_SHOWN = Map.of(
            Tier.EPIC, "<shadow:#3F153F:0.8><gradient:#FF55FF:#AA00AA><bold><word></bold></gradient></shadow>",
            Tier.LEGENDARY, "<shadow:#4A3000:0.8><gradient:#FFAA00:#FFFF55><bold><word></bold></gradient></shadow>",
            // {phase} is written into the text before parsing: MiniMessage doesn't resolve a <placeholder> that sits
            // inside another tag's arguments, and the whole gradient tag would then show up as plain text.
            Tier.MYTHIC, "<shadow:#4A1010:0.8><gradient:#FF5555:#FFAA00:#FFFF55:{phase}><bold><word></bold></gradient></shadow>");

    private static final Map<Tier, Sound> SOUNDS = Map.of(
            Tier.COMMON, sound("entity.item.pickup", 0.5f),
            Tier.RARE, sound("entity.experience_orb.pickup", 1f),
            Tier.EPIC, sound("entity.player.levelup", 1f),
            Tier.LEGENDARY, sound("ui.toast.challenge_complete", 0.8f),
            Tier.MYTHIC, sound("ui.toast.challenge_complete", 1f));

    /** Title timing: 0.5 s in, 2 s on screen, 0.5 s out (10 · 40 · 10 ticks). */
    private static final Title.Times HIDDEN_TIMES = times(10, 40, 0);
    private static final Title.Times SHOWN_TIMES = times(0, 40, 10);
    /** Grade stays scrambled for 0.5 s; the mythic one for 1 s, then its colors flow for 2 s. */
    private static final int REVEAL_TICKS = 10;
    private static final int MYTHIC_REVEAL_TICKS = 20;
    private static final int MYTHIC_FLOW_FRAMES = 20;

    /** Items whose picture is a block texture rather than an item texture (logs: their bark). */
    private static final Set<Material> BLOCK_SPRITES = Set.of(Material.ANVIL);
    /** Items drawn with another item's picture. */
    private static final Map<Material, Material> SPRITE_OF = Map.of(Material.ENCHANTED_GOLDEN_APPLE, Material.GOLDEN_APPLE);
    /** Korean names of single-count prizes, only to pick 을/를; players still see their own language. */
    private static final Map<Material, String> KOREAN = Map.of(
            Material.GOLDEN_APPLE, "황금 사과",
            Material.ENCHANTED_GOLDEN_APPLE, "마법이 부여된 황금 사과",
            Material.NAME_TAG, "이름표",
            Material.POTION, "물약");

    private final Plugin plugin;
    private final GachaManager gacha;

    GachaAnnouncer(Plugin plugin, GachaManager gacha) {
        this.plugin = plugin;
        this.gacha = gacha;
    }

    void announce(Player player, GachaPool pool, Prize prize, ItemStack item) {
        Tier tier = prize.tier();
        TagResolver base = TagResolver.resolver(
                Placeholder.parsed("tag", TAGS.get(tier)),
                Placeholder.parsed("icon", icon(item)),
                Placeholder.component("item", itemName(item)),
                Placeholder.unparsed("josa", josa(item)),
                Placeholder.unparsed("player", player.getName()),
                Placeholder.parsed("head", "<head:" + player.getUniqueId() + ">"),
                Placeholder.unparsed("vault", pool.vaultName),
                Placeholder.parsed("line", LINE),
                Placeholder.component("buttons", buttons(player)));

        // The count was already updated for this pull; a legendary has just reset it.
        String left = String.valueOf(pool.pity - gacha.pityCount(player, pool));
        String mythicLeft = String.valueOf(pool.mythicPity - gacha.mythicPityCount(player, pool));
        int next = gacha.pityCount(player, pool) + 1;
        Component pityLeft = MM.deserialize(tier == Tier.LEGENDARY ? PITY_RESET : PITY_LEFT, Placeholder.unparsed("left", left))
                .append(pool.rising(next) ? MM.deserialize(RISING, Placeholder.unparsed("chance",
                        String.format(Locale.ROOT, "%.1f", pool.legendaryWeight(next) / 1000.0))) : Component.empty())
                .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
                .append(MM.deserialize(tier == Tier.MYTHIC ? MYTHIC_PITY_RESET : MYTHIC_PITY_LEFT,
                        Placeholder.unparsed("left", mythicLeft)));
        player.sendActionBar(MM.deserialize(ACTION_BAR, base, Placeholder.component("pity_left", pityLeft)));
        switch (tier) {
            case COMMON -> {
            }
            case RARE, EPIC -> player.sendMessage(MM.deserialize(SELF_CHAT, base, prefix(player, pool)));
            case LEGENDARY -> broadcast(LEGENDARY_CHAT, base, pool);
            case MYTHIC -> broadcast(MYTHIC_CHAT, base, pool);
        }

        Sound sound = SOUNDS.get(tier);
        if (tier == Tier.MYTHIC) {
            Bukkit.getOnlinePlayers().forEach(p -> p.playSound(sound, Sound.Emitter.self()));
        } else {
            player.playSound(sound, Sound.Emitter.self());
        }

        if (tier == Tier.EPIC || tier == Tier.LEGENDARY) {
            revealTitle(player, tier, tier.label, MM.deserialize(SUBTITLE_SELF, base));
        } else if (tier == Tier.MYTHIC) {
            Component others = MM.deserialize(SUBTITLE_OTHERS, base);
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                boolean self = viewer.equals(player);
                revealTitle(viewer, tier, self ? "신화" : "신화 등장", self ? MM.deserialize(SUBTITLE_SELF, base) : others);
            }
        }
    }

    /** Sends a server-wide line; each player's [가챠] prefix shows their own pity count. */
    private void broadcast(String template, TagResolver base, GachaPool pool) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            viewer.sendMessage(MM.deserialize(template, base, prefix(viewer, pool)));
        }
        Bukkit.getConsoleSender().sendMessage(MM.deserialize(template, base, prefix(null, pool)));
    }

    private TagResolver prefix(Player viewer, GachaPool pool) {
        String left = viewer == null ? "-" : String.valueOf(pool.pity - gacha.pityCount(viewer, pool));
        String mythicLeft = viewer == null ? "-" : String.valueOf(pool.mythicPity - gacha.mythicPityCount(viewer, pool));
        return Placeholder.component("prefix", MM.deserialize(PREFIX, Placeholder.unparsed("pity", left),
                Placeholder.unparsed("mythic_pity", mythicLeft)));
    }

    private static Component buttons(Player player) {
        return Component.text("[축하하기]", NamedTextColor.GREEN, TextDecoration.BOLD)
                .clickEvent(ClickEvent.suggestCommand("/msg " + player.getName() + " 축하해!"))
                .append(Component.text(" "))
                .append(Component.text("[확률표]", NamedTextColor.AQUA, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/gacha info")));
    }

    // ---- titles ----------------------------------------------------------------------

    /**
     * Shows the grade scrambled, then revealed. A mythic title keeps being re-sent every 2 ticks with the
     * gradient's phase moving from -1 to 1, so its colors appear to flow.
     */
    private void revealTitle(Player viewer, Tier tier, String word, Component subtitle) {
        TagResolver wordResolver = Placeholder.unparsed("word", word);
        viewer.showTitle(Title.title(MM.deserialize(TITLE_HIDDEN.get(tier), wordResolver), subtitle, HIDDEN_TIMES));
        boolean mythic = tier == Tier.MYTHIC;
        new BukkitRunnable() {
            int frame = 0;

            @Override
            public void run() {
                if (!viewer.isOnline()) {
                    cancel();
                    return;
                }
                if (!mythic) {
                    viewer.showTitle(Title.title(MM.deserialize(TITLE_SHOWN.get(tier), wordResolver), subtitle, SHOWN_TIMES));
                    cancel();
                    return;
                }
                double phase = -1 + 2.0 * frame / (MYTHIC_FLOW_FRAMES - 1);
                boolean last = frame == MYTHIC_FLOW_FRAMES - 1;
                Component title = MM.deserialize(TITLE_SHOWN.get(tier)
                        .replace("{phase}", String.format(Locale.ROOT, "%.2f", phase)), wordResolver);
                viewer.showTitle(Title.title(title, subtitle, last ? times(0, 20, 10) : times(0, 10, 0)));
                if (++frame >= MYTHIC_FLOW_FRAMES) {
                    cancel();
                }
            }
        }.runTaskTimer(plugin, mythic ? MYTHIC_REVEAL_TICKS : REVEAL_TICKS, 2L);
    }

    // ---- prize pieces ----------------------------------------------------------------

    /** The prize's picture as a {@code <sprite>} tag. Custom items use their vanilla base item's picture. */
    static String icon(ItemStack item) {
        Material material = SPRITE_OF.getOrDefault(item.getType(), item.getType());
        String id = material.getKey().getKey();
        return BLOCK_SPRITES.contains(material)
                ? "<sprite:blocks:block/" + id + ">"
                : "<sprite:items:item/" + id + ">";
    }

    /**
     * The prize's name and count, with the item's tooltip on hover. Vanilla names are translation keys;
     * enchanted books read "인챈트 책: 효율 V"; custom items use their own name.
     */
    static Component itemName(ItemStack item) {
        CustomItem custom = CustomItem.of(item);
        Component name;
        if (custom != null) {
            name = Component.text(custom.label);
        } else if (item.getItemMeta() instanceof EnchantmentStorageMeta book && book.hasStoredEnchants()) {
            var entry = book.getStoredEnchants().entrySet().iterator().next();
            name = Component.text("인챈트 책: ").append(entry.getKey().displayName(entry.getValue()).color(null));
        } else {
            name = Component.translatable(item.translationKey());
        }
        if (item.getAmount() > 1) {
            name = name.append(Component.text(" ×" + item.getAmount()));
        }
        return name.hoverEvent(item.asHoverEvent());
    }

    /** 을 or 를 for the name as a Korean player reads it, or 을(를) when it can't be told. */
    static String josa(ItemStack item) {
        String reading;
        CustomItem custom = CustomItem.of(item);
        if (item.getAmount() > 1) {
            reading = String.valueOf(item.getAmount());
        } else if (custom != null) {
            reading = custom.label;
        } else if (item.getItemMeta() instanceof EnchantmentStorageMeta book && book.hasStoredEnchants()) {
            var entry = book.getStoredEnchants().entrySet().iterator().next();
            Enchantment enchantment = entry.getKey();
            if (enchantment.getMaxLevel() == 1) {
                // One-level enchantments show no number; the prize ones (수선, 무한, 섬세한 손길) end in a consonant.
                return "을";
            }
            // "효율 V" is read 효율 오.
            reading = String.valueOf(entry.getValue());
        } else {
            reading = KOREAN.getOrDefault(item.getType(), "");
        }
        if (reading.isEmpty()) {
            return "을(를)";
        }
        char last = reading.charAt(reading.length() - 1);
        if (Character.isDigit(last)) {
            // 영 일 이 삼 사 오 육 칠 팔 구: 2, 4, 5, 9 end in a vowel.
            return "2459".indexOf(last) >= 0 ? "를" : "을";
        }
        if (last >= '가' && last <= '힣') {
            return (last - '가') % 28 == 0 ? "를" : "을";
        }
        return "을(를)";
    }

    private static Sound sound(String key, float volume) {
        return Sound.sound(Key.key(key), Sound.Source.MASTER, volume, 1f);
    }

    private static Title.Times times(int in, int stay, int out) {
        return Title.Times.times(Duration.ofMillis(in * 50L), Duration.ofMillis(stay * 50L), Duration.ofMillis(out * 50L));
    }
}
