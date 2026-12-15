package moe.mchdf.util.dungeon;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * What a {@link PowerStage} shows. The stage only presents candidates and reports what was chosen; rolling,
 * giving and remembering are done by whoever made the offer, through {@link Game}.
 *
 * @param candidates what can still be taken, left to right
 * @param slots      how many places the offer has, taken ones included, so the others keep their place
 * @param canReroll  whether the silver for a reroll floats beside the candidates
 * @param silver     the player's silver, to colour the reroll's price
 * @param revealed   the player has seen these candidates before: they appear without the seals
 */
record PowerStageOffer(List<Candidate> candidates, int slots, boolean canReroll, int rerollCost, int silver,
                       boolean revealed) {

    /**
     * @param index the candidate's place in the offer, 0 on the left
     * @param card  the text shown while the player looks at the candidate
     */
    record Candidate(int index, String name, PowerStageLook look, ItemStack icon, Component card) {
    }

    record Combo(String name, String effect) {
    }

    /** @param combo a combo this pick switched on, or null */
    record PickResult(Component actionBar, @Nullable Combo combo) {
    }

    /** The game's side of a stage. */
    interface Game {
        /**
         * Gives the candidate and remembers that it was taken, all of it before returning: the player may be
         * gone a tick later. Null if it can't be taken after all.
         */
        @Nullable PickResult pick(Player player, Candidate candidate);

        /**
         * Takes the silver and returns the new candidates (with {@code canReroll} false). Null, after telling
         * the player why, when they can't pay.
         */
        @Nullable PowerStageOffer reroll(Player player);

        /** Every candidate has been shown: a stage opened again starts with them revealed. */
        void revealed();

        /** Redraws hotbar slot 7 once the taken power-up has flown there. */
        void refreshHotbar(Player player);

        /** Tells the party about the 신비 or 거래 that was just taken. */
        void announce(Player player, Candidate candidate);
    }
}
