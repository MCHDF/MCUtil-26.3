package moe.mchdf.util;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/**
 * Who is hidden from whom. OPs are hidden from non-OPs unless they turned /vanish off,
 * which is stored on the player so it survives relogs and restarts.
 */
public final class Stealth {

    private static final NamespacedKey REVEALED = new NamespacedKey("mcutil", "revealed");

    private Stealth() {
    }

    public static boolean isHidden(Player player) {
        return player.isOp() && !isRevealed(player);
    }

    public static boolean canSee(Player viewer, Player target) {
        return viewer.equals(target) || viewer.isOp() || !isHidden(target);
    }

    public static boolean isRevealed(Player player) {
        return player.getPersistentDataContainer().getOrDefault(REVEALED, PersistentDataType.BOOLEAN, false);
    }

    public static void setRevealed(Player player, boolean revealed) {
        if (revealed) {
            player.getPersistentDataContainer().set(REVEALED, PersistentDataType.BOOLEAN, true);
        } else {
            player.getPersistentDataContainer().remove(REVEALED);
        }
    }
}
