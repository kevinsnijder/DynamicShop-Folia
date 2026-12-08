package org.minecraftsmp.dynamicshop.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.EnumSet;
import java.util.Set;
import org.bukkit.event.inventory.ClickType;
import org.junit.Test;

/** Shop menus act only on plain left, right and shift clicks. */
public class ClickGuardTest {
    private static final Set<ClickType> PLAIN =
            EnumSet.of(ClickType.LEFT, ClickType.RIGHT, ClickType.SHIFT_LEFT, ClickType.SHIFT_RIGHT);

    @Test
    public void onlyPlainClicksTrade() {
        for (ClickType click : ClickType.values()) {
            assertEquals(click.name(), PLAIN.contains(click), ClickGuard.isPlainClick(click));
        }
    }

    @Test
    public void doubleClickNeverTrades() {
        assertFalse(ClickGuard.isPlainClick(ClickType.DOUBLE_CLICK));
        assertFalse(ClickGuard.isPlainClick(null));
    }
}
