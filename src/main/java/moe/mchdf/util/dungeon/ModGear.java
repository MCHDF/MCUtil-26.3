package moe.mchdf.util.dungeon;

import moe.mchdf.util.custom.CustomItem;
import moe.mchdf.util.mod.ModLink;
import moe.mchdf.util.mod.Wire;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The equipment window (던전 장비창) of the MCUtil mod: it takes the place of the vanilla inventory, of the reward
 * bag and of the give-up item. While a player has it open they are sent all it shows; what the buttons in it do
 * is what the items do for everyone else.
 */
final class ModGear implements DungeonModule {

    private final DungeonApi api;
    private final Set<UUID> open = new HashSet<>();

    ModGear(DungeonApi api) {
        this.api = api;
        ModLink.on(Wire.GearOpen.class, (player, message) -> {
            if (inside(player)) {
                open.add(player.getUniqueId());
            }
        });
        ModLink.on(Wire.GearClose.class, (player, message) -> open.remove(player.getUniqueId()));
        ModLink.on(Wire.GearAction.class, (player, message) -> act(player, message.action()));
    }

    private boolean inside(Player player) {
        PlayerState state = api.state(player);
        return api.run(player) != null && state != null && state.admitted;
    }

    private void act(Player player, String action) {
        if (!inside(player) || action == null) {
            return;
        }
        boolean practice = api.run(player).practice;
        switch (action) {
            case "quit" -> {
                if (practice) {
                    // There is nothing to lose in the practice room: this leaves without asking.
                    api.openGiveUp(player);
                } else {
                    api.giveUp(player);
                }
            }
            case "practice" -> {
                if (practice) {
                    api.openPractice(player);
                }
            }
            default -> {
                // Nothing else can be pressed there.
            }
        }
    }

    @Override
    public void onLeave(DungeonRun run, Player player, PlayerState state) {
        open.remove(player.getUniqueId());
    }

    @Override
    public void view(DungeonRun run, Player player, PlayerState state) {
        if (open.contains(player.getUniqueId())) {
            ModLink.state(player, gear(run, player, state));
        }
    }

    private Wire.Gear gear(DungeonRun run, Player player, PlayerState state) {
        GearSheet sheet = new GearSheet();
        for (DungeonModule module : api.modules()) {
            module.gear(run, player, state, sheet);
        }
        return new Wire.Gear(place(run), List.of(sheet.weapon, sheet.armor, sheet.relic, sheet.boon),
                new GearStats(api, player, state, sheet).rows(), sheet.powers, sheet.held(),
                run.practice ? List.of() : bag(run, state), run.practice ? List.of() : bagNotes(run),
                run.practice ? "" : quit(run, state), run.practice);
    }

    /** "2회차 · 3/4층 · 깊은 곳 D7". */
    private static String place(DungeonRun run) {
        return (run.practice ? "연습 · " : "") + run.run + "회차 · "
                + (run.practice ? "" : run.floor + "/" + run.floorsInRun + "층 · ")
                + Depth.zone(run.depth).label + " D" + run.depth;
    }

    // ---- rewards ------------------------------------------------------------------------

    private static List<Wire.GearRow> bag(DungeonRun run, PlayerState state) {
        List<Wire.GearRow> rows = new ArrayList<>();
        rows.add(GearSheet.heading("확정된 보상"));
        if (secured(state)) {
            reward(rows, CustomItem.SEAL_NORMAL, "", state.seals);
            reward(rows, CustomItem.SEAL_UPPER, "", state.upperSeals);
            reward(rows, CustomItem.RETURN_FEATHER, "", state.feathers);
        } else {
            rows.add(new Wire.GearRow("아직 없어요", null, null, List.of()));
        }
        if (!run.runCleared) {
            rows.add(GearSheet.heading(run.run + "회차를 깨면"));
            reward(rows, CustomItem.SEAL_NORMAL, "+", DungeonManager.SEALS_PER_RUN);
            reward(rows, CustomItem.SEAL_UPPER, "+", DungeonManager.upperSeals(run.run));
            reward(rows, CustomItem.RETURN_FEATHER, "+", DungeonManager.FEATHERS_PER_RUN);
        }
        return rows;
    }

    private static boolean secured(PlayerState state) {
        return state.seals + state.upperSeals + state.feathers > 0;
    }

    private static void reward(List<Wire.GearRow> rows, CustomItem item, String sign, int amount) {
        if (amount > 0) {
            rows.add(new Wire.GearRow(item.label, sign + amount, null, List.of()));
        }
    }

    private static List<Wire.GearNote> bagNotes(DungeonRun run) {
        return List.of(GearSheet.note("보상은 던전에서 나갈 때 받아요"),
                GearSheet.note("쓰러지거나 포기하면 이번 회차 보상 대신 보스를 잡은 층마다 일반 인장 1개를 받아요. (지금 "
                        + run.bossesBeaten + "개)"));
    }

    /** What giving up costs right now; the same rule as in {@link DungeonMenus#giveUp}. */
    private static String quit(DungeonRun run, PlayerState state) {
        if (run.runCleared) {
            return "끝낸 " + run.run + "회차 보상까지 모두 지켜요.";
        }
        String now = run.bossesBeaten > 0 ? "이번 회차는 일반 인장 " + run.bossesBeaten + "개만 받아요." : "";
        if (secured(state)) {
            return "끝낸 " + (run.run - 1) + "회차 보상은 지켜요. " + (now.isEmpty() ? "이번 회차 보상은 없어요." : now);
        }
        return now.isEmpty() ? "아직 확정된 보상이 없어요. 지금 나가면 빈손이에요." : "아직 끝낸 회차가 없어요. " + now;
    }
}
