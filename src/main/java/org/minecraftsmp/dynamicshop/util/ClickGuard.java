package org.minecraftsmp.dynamicshop.util;

import org.bukkit.event.inventory.ClickType;

/**
 * Lets only plain left, right and shift clicks act in shop menus. The client follows two quick clicks on the
 * same slot with an extra double-click packet, and number keys, drop, offhand swap and middle click arrive as
 * their own click types; treating those as a normal click bought items the player never asked for.
 */
public final class ClickGuard {

    private ClickGuard() {
    }

    /** Returns true for the click types a shop menu acts on: left, right, shift-left and shift-right. */
    public static boolean isPlainClick(ClickType click) {
        return click == ClickType.LEFT
                || click == ClickType.RIGHT
                || click == ClickType.SHIFT_LEFT
                || click == ClickType.SHIFT_RIGHT;
    }
}
