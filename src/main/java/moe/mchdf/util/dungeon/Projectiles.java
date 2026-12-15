package moe.mchdf.util.dungeon;

import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.util.Vector;

/** Small helpers for players' projectiles whose hit a module lands itself instead of vanilla. */
final class Projectiles {

    private Projectiles() {
    }

    /**
     * Ends a projectile whose hit was cancelled and dealt by hand: an arrow goes, a trident drops as after a
     * vanilla hit (and comes back if it has Loyalty) instead of flying on through the target.
     */
    static void spend(Projectile projectile) {
        if (projectile instanceof Trident trident) {
            trident.setHasDealtDamage(true);
            trident.setVelocity(trident.getVelocity().multiply(new Vector(-0.01, -0.1, -0.01)));
        } else {
            projectile.remove();
        }
    }
}
