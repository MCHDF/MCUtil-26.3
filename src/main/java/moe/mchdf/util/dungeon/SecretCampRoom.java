package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 모닥불 쉼터: once per player, either rest (full health and some absorption) or take a healing potion along.
 */
final class SecretCampRoom extends SecretRoom {

    /** Absorption from resting per zone. */
    private static final double[] ABSORPTION = {4, 4, 6, 8};
    /** Absorption one level of the effect allows. */
    private static final double ABSORPTION_PER_LEVEL = 4;

    private static final int REST = 0;
    private static final int TAKE = 1;

    private final Set<UUID> used = new HashSet<>();
    private TextDisplay label;

    SecretCampRoom(SecretModule module, DungeonRun run, Room room) {
        super(module, run, room, SecretKind.CAMPFIRE);
    }

    @Override
    void placeBlocks() {
        block(0, 0, 1).setType(Material.CAMPFIRE, false);
        block(-2, 0, 1).setType(Material.SPRUCE_SLAB, false);
        block(2, 0, 1).setType(Material.SPRUCE_SLAB, false);
        block(0, -2, 1).setType(Material.SPRUCE_SLAB, false);
    }

    @Override
    void furnish() {
        label = label(spot(0, 0, 2.9), labelText());
        clickBox(spot(0, 0, 1), 1.4f, 1.4f, 0);
    }

    private Component labelText() {
        return windowLabel(kind.label, "우클릭해서 쉬어 가요");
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
        return spot(0, 0, 2.5);
    }

    private double absorption() {
        return ABSORPTION[zone.ordinal()];
    }

    private @Nullable ItemStack potion() {
        return Services.consumables == null ? null : Services.consumables.item(Services.Consumables.HEAL, 1);
    }

    private @Nullable String takeLock(Player player) {
        ItemStack potion = potion();
        if (potion == null) {
            return "지금은 물약이 없어요.";
        }
        return api.canFit(player, potion) ? null : "소모품 칸이 꽉 찼어요.";
    }

    @Override
    void click(Player player, int object) {
        if (used.contains(player.getUniqueId())) {
            module.deny(player, "이미 썼어요. 모닥불은 한 사람당 한 번만 쓸 수 있어요.");
            return;
        }
        if (lockedFor(player)) {
            return;
        }
        lock(player);
        String takeLock = takeLock(player);
        SecretMenu.open(this, player, kind.label,
                SecretMenu.icon(Material.RED_BED, "쉬기", NamedTextColor.GREEN,
                        "체력을 모두 채우고 흡수 체력을 " + (int) absorption() + "만큼 받아요.", "한 사람당 한 번만 고를 수 있어요."),
                takeLock != null ? SecretMenu.locked("챙기기", takeLock)
                        : SecretMenu.icon(Material.POTION, "챙기기", NamedTextColor.RED,
                        "회복 물약 1개를 받아요.", "한 사람당 한 번만 고를 수 있어요."),
                SecretMenu.icon(Material.OAK_DOOR, "그냥 나가기", NamedTextColor.GRAY, "나중에 다시 와도 돼요."));
    }

    @Override
    void menuClick(Player player, int option) {
        UUID id = player.getUniqueId();
        if (used.contains(id) || (option != REST && option != TAKE)) {
            close(player);
            return;
        }
        if (option == REST) {
            used.add(id);
            double healed = api.heal(player, api.maxHealth(player));
            double amount = absorption();
            double before = player.getAbsorptionAmount();
            int level = (int) Math.ceil(amount / ABSORPTION_PER_LEVEL) - 1;
            player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, PotionEffect.INFINITE_DURATION, level,
                    true, false, true));
            player.setAbsorptionAmount(Math.max(before, amount));
            module.absorbed(player);
            player.getWorld().spawnParticle(Particle.HEART, player.getLocation().add(0, 1.8, 0), 6, 0.4, 0.2, 0.4, 0);
            sound(spot(0, 0, 1.5), Sound.BLOCK_CAMPFIRE_CRACKLE, 1f);
            api.info(player, "모닥불 옆에서 쉬었어요. 체력을 채우고 흡수 체력을 " + (int) amount + "만큼 받았어요.");
            log(player, "rest", "healed " + Math.round(healed) + ", absorption " + (int) amount, 0);
        } else {
            ItemStack potion = potion();
            if (potion == null || takeLock(player) != null) {
                return;
            }
            used.add(id);
            api.giveConsumable(player, potion);
            sound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1f);
            api.info(player, "회복 물약 1개를 챙겼어요.");
            log(player, "take", "healing potion", 0);
        }
        showNote(player);
        close(player);
    }
}
