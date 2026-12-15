package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 피의 제단: each player may make one offering. A heart of max health buys a power-up pick; half of the
 * health they have right now buys silver.
 */
final class SecretAltarRoom extends SecretRoom {

    /** Max health given for the pick, and what the abyss asks instead. */
    private static final double HEART_COST = 2;
    private static final double ABYSS_HEART_COST = 3;
    /** The heart offering is closed at this max health or less. */
    private static final double HEART_LOCK = 8;
    /** The blood offering is closed at this health or less. */
    private static final double BLOOD_LOCK = 4;
    private static final double BLOOD_SILVER = 30;

    private static final int HEART = 0;
    private static final int BLOOD = 1;

    private final Set<UUID> used = new HashSet<>();
    /** Players who gave a heart; their pick stays open at the altar until they have taken it. */
    private final Set<UUID> owed = new HashSet<>();
    private TextDisplay label;

    SecretAltarRoom(SecretModule module, DungeonRun run, Room room) {
        super(module, run, room, SecretKind.BLOOD_ALTAR);
    }

    @Override
    void placeBlocks() {
        block(0, 0, 1).setType(Material.POLISHED_BLACKSTONE, false);
        block(0, 0, 2).setType(Material.RED_CARPET, false);
        block(-2, 0, 1).setType(Material.RED_CANDLE, false);
        block(2, 0, 1).setType(Material.RED_CANDLE, false);
    }

    @Override
    void furnish() {
        label = label(spot(0, 0, 3.5), labelText());
        item(spot(0, 0, 2.7), new ItemStack(Material.NETHER_WART), 0.7f);
        clickBox(spot(0, 0, 1), 1.4f, 2.2f, 0);
    }

    private Component labelText() {
        return windowLabel(kind.label, "우클릭해서 바칠 것을 골라요");
    }

    @Override
    void refresh() {
        if (label != null && label.isValid()) {
            label.text(labelText());
        }
    }

    @Override
    @Nullable Component personalNote(Player player) {
        return used.contains(player.getUniqueId()) ? USED : null;
    }

    @Override
    Location noteSpot() {
        return spot(0, 0, 3.1);
    }

    private double heartCost() {
        return zone == Depth.Zone.ABYSS ? ABYSS_HEART_COST : HEART_COST;
    }

    /** From the deep zone on, one slot of the pick is a rarity higher. */
    private Services.PickSpec pick() {
        return new Services.PickSpec("altar:" + key, 3, 1, 0, 0, deep(), true, true, null);
    }

    /** Why the heart can't be offered, or null. Max health must stay above the dungeon's floor after the offering. */
    private @Nullable String heartLock(Player player) {
        if (Services.powerUps == null) {
            return "지금은 파워업을 고를 수 없어요.";
        }
        double max = api.maxHealth(player);
        if (max <= HEART_LOCK || max - heartCost() < Stats.MIN_MAX_HEALTH) {
            return "최대 체력이 너무 낮아요.";
        }
        return null;
    }

    private @Nullable String bloodLock(Player player) {
        return player.getHealth() <= BLOOD_LOCK ? "지금 체력이 너무 낮아요." : null;
    }

    @Override
    void click(Player player, int object) {
        UUID id = player.getUniqueId();
        if (owed.contains(id) && Services.powerUps != null) {
            if (!Services.powerUps.picked(player, pick().key())) {
                Services.powerUps.openPick(player, pick(), spot(0, 0, 1));
                return;
            }
            owed.remove(id);
        }
        if (used.contains(id)) {
            module.deny(player, "이미 썼어요. 제단에는 한 사람당 한 번만 바칠 수 있어요.");
            return;
        }
        if (lockedFor(player)) {
            return;
        }
        lock(player);
        String heartName = "하트를 바치기 (최대 체력 −" + trim(heartCost()) + ")";
        String bloodName = "피를 바치기 (지금 체력의 절반)";
        String heartLock = heartLock(player);
        String bloodLock = bloodLock(player);
        SecretMenu.open(this, player, kind.label,
                heartLock != null ? SecretMenu.locked(heartName, heartLock)
                        : SecretMenu.icon(Material.REDSTONE, heartName, NamedTextColor.RED,
                        deep() ? "파워업 3개 중 1개를 골라요. 한 칸은 희귀도가 한 단계 높아요." : "파워업 3개 중 1개를 골라요.",
                        "최대 체력은 던전을 나갈 때까지 줄어 있어요.", "한 사람당 한 번만 바칠 수 있어요."),
                bloodLock != null ? SecretMenu.locked(bloodName, bloodLock)
                        : SecretMenu.icon(Material.IRON_NUGGET, bloodName, NamedTextColor.WHITE,
                        "은화 " + silver(BLOOD_SILVER) + "개를 받아요.", "최대 체력은 그대로라 회복하면 돼요.",
                        "한 사람당 한 번만 바칠 수 있어요."),
                SecretMenu.icon(Material.OAK_DOOR, "그냥 나가기", NamedTextColor.GRAY, "아무것도 바치지 않아요."));
    }

    @Override
    void menuClick(Player player, int option) {
        UUID id = player.getUniqueId();
        if (used.contains(id) || (option != HEART && option != BLOOD)) {
            close(player);
            return;
        }
        if (option == HEART) {
            PlayerState state = api.state(player);
            if (heartLock(player) != null || state == null) {
                return;
            }
            used.add(id);
            owed.add(id);
            module.takeMaxHealth(player, state, heartCost());
            offered(player);
            api.info(player, "최대 체력을 " + trim(heartCost()) + "만큼 바쳤어요. 파워업을 골라요.");
            log(player, "heart", "max health -" + trim(heartCost()) + ", power-up pick", 0);
            // The pick is another window: open it once this click is over.
            Bukkit.getScheduler().runTask(api.plugin(), () -> {
                if (!gone && present(player) && Services.powerUps != null) {
                    player.closeInventory();
                    Services.powerUps.openPick(player, pick(), spot(0, 0, 1));
                }
            });
        } else {
            if (bloodLock(player) != null) {
                return;
            }
            used.add(id);
            int silver = silver(BLOOD_SILVER);
            player.setHealth(player.getHealth() / 2);
            api.addSilver(player, silver);
            offered(player);
            api.info(player, "체력의 절반을 바치고 은화 " + silver + "개를 받았어요.");
            log(player, "blood", "half health", silver);
            close(player);
        }
    }

    private void offered(Player player) {
        sound(spot(0, 0, 2), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.6f);
        world.spawnParticle(Particle.DAMAGE_INDICATOR, player.getLocation().add(0, 1, 0), 10, 0.3, 0.4, 0.3, 0.05);
        showNote(player);
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }
}
