package org.minecraftsmp.dynamicshop.util;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.minecraftsmp.dynamicshop.DynamicShop;

/**
 * Keeps creative and spectator players out of the shop, so items spawned outside survival never reach the market.
 */
public final class GameModeGuard {

    private GameModeGuard() {
    }

    /** Returns true when the player is in survival or adventure mode. */
    public static boolean canTrade(Player player) {
        GameMode mode = player.getGameMode();
        return mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE;
    }

    /** Tells the player why the shop refused and returns true when they may not trade in their current game mode. */
    public static boolean deny(DynamicShop plugin, Player player) {
        if (canTrade(player)) return false;
        String message = plugin.getMessageManager().wrongGameMode();
        if (message != null) player.sendMessage(message);
        return true;
    }
}
