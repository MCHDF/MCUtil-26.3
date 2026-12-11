package moe.mchdf.util.command;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * /restart (/재시작) &lt;시간|cancel&gt;: counts down on a boss bar shown to every player, then saves and stops the server,
 * leaving a ".restart" flag file that tells start.sh to start it again.
 * The time accepts h/m/s or 시간/분/초 parts, e.g. "1h30m", "5m 30s", "10분"; a bare number means seconds.
 */
public final class RestartCommand implements TabExecutor, Listener {

    private static final Pattern FORMAT = Pattern.compile("(\\d+(h|m|s|시간|분|초)?)+");
    private static final Pattern PART = Pattern.compile("(\\d+)(h|m|s|시간|분|초)?");
    private static final List<String> SUGGESTIONS = List.of("30s", "1m", "5m", "10m", "cancel");
    /** Relative to the server's working directory, where start.sh runs. */
    private static final Path RESTART_FLAG = Path.of(".restart");
    private static final Sound DING = Sound.sound(Key.key("block.note_block.pling"), Sound.Source.MASTER, 1f, 2f);

    private final Plugin plugin;
    private BossBar bar;
    private BukkitTask task;
    private long total;
    private long remaining;

    public RestartCommand(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player player && !player.isOp()) {
            player.sendMessage("OP만 사용할 수 있습니다.");
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(Component.text("사용법: /" + label + " <시간|cancel>  (예: 30s, 5m, 1h30m, 10분)",
                    NamedTextColor.RED));
            return true;
        }
        if (args.length == 1 && (args[0].equalsIgnoreCase("cancel") || args[0].equals("취소"))) {
            if (bar == null) {
                sender.sendMessage(Component.text("예약된 재시작이 없습니다.", NamedTextColor.RED));
            } else {
                stop();
                Bukkit.broadcast(Component.text("서버 재시작이 취소되었습니다.", NamedTextColor.GREEN));
            }
            return true;
        }

        long seconds = parseSeconds(String.join("", args));
        if (seconds <= 0) {
            sender.sendMessage(Component.text("시간 형식이 올바르지 않습니다. (예: 30s, 5m, 1h30m, 10분)",
                    NamedTextColor.RED));
            return true;
        }

        boolean replacing = bar != null;
        stop();
        total = seconds;
        remaining = seconds;
        bar = BossBar.bossBar(title(), 1f, color(), BossBar.Overlay.PROGRESS);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.showBossBar(bar);
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        announce(seconds);
        sender.sendMessage(Component.text((replacing ? "재시작 예약을 바꿨습니다: " : "재시작을 예약했습니다: ")
                + format(seconds) + " 후", NamedTextColor.GREEN));
        return true;
    }

    /** Tells everyone in chat when the restart will happen and plays a "ding". */
    private void announce(long seconds) {
        Bukkit.broadcast(Component.text("[알림] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(format(seconds), NamedTextColor.YELLOW, TextDecoration.BOLD))
                .append(Component.text(" 후 서버가 재시작됩니다.", NamedTextColor.WHITE)
                        .decoration(TextDecoration.BOLD, false)));
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.playSound(DING, Sound.Emitter.self());
        }
    }

    private void tick() {
        remaining--;
        if (remaining <= 0) {
            stop();
            shutdown();
            return;
        }
        bar.name(title());
        bar.progress(Math.clamp((float) remaining / total, 0f, 1f));
        bar.color(color());
    }

    private void shutdown() {
        // start.sh starts the server again only when this flag exists, so a plain /stop still stops it for good.
        try {
            Files.writeString(RESTART_FLAG, "");
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not write " + RESTART_FLAG.toAbsolutePath(), e);
        }
        for (World world : Bukkit.getWorlds()) {
            world.save();
        }
        Component reason = Component.text("서버가 재시작됩니다. 잠시 후 다시 접속해 주세요.", NamedTextColor.YELLOW);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.kick(reason);
        }
        Bukkit.shutdown();
    }

    /** Hides the boss bar and cancels the countdown, if any. */
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (bar != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                player.hideBossBar(bar);
            }
            bar = null;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (bar != null) {
            event.getPlayer().showBossBar(bar);
        }
    }

    private Component title() {
        return Component.text("서버 재시작까지 ", NamedTextColor.WHITE)
                .append(Component.text(format(remaining), NamedTextColor.YELLOW, TextDecoration.BOLD));
    }

    private BossBar.Color color() {
        if (remaining <= 10) return BossBar.Color.RED;
        if (remaining <= 60) return BossBar.Color.YELLOW;
        return BossBar.Color.GREEN;
    }

    /** Parses "1h30m", "5m30s", "10분", "90" (seconds) into seconds; returns -1 when the format is wrong. */
    static long parseSeconds(String input) {
        String s = input.replace(" ", "").toLowerCase(Locale.ROOT);
        if (!FORMAT.matcher(s).matches()) {
            return -1;
        }
        long sum = 0;
        Matcher m = PART.matcher(s);
        try {
            while (m.find()) {
                long n = Long.parseLong(m.group(1));
                String unit = m.group(2) == null ? "s" : m.group(2);
                long mul = switch (unit) {
                    case "h", "시간" -> 3600;
                    case "m", "분" -> 60;
                    default -> 1;
                };
                sum = Math.addExact(sum, Math.multiplyExact(n, mul));
            }
        } catch (ArithmeticException | NumberFormatException e) {
            return -1;
        }
        return sum;
    }

    private static String format(long seconds) {
        long h = seconds / 3600;
        long m = seconds % 3600 / 60;
        long s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (h > 0) sb.append(h).append("시간 ");
        if (m > 0) sb.append(m).append("분 ");
        if (s > 0 || sb.isEmpty()) sb.append(s).append("초");
        return sb.toString().trim();
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return SUGGESTIONS.stream().filter(s -> s.startsWith(prefix)).toList();
    }
}
