package org.minecraftsmp.dynamicshop.prices;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;

/** Adds and removes the marked price line. Only the lore component changes, so everything else stays as the server sent it. */
final class PriceLore {
    private static final String MARK = "dynamicshop:price";

    private PriceLore() {}

    static Component mark(Component line) {
        return Component.text().insertion(MARK).append(line).build();
    }

    static ItemStack add(ItemStack stack, Component marked) {
        List<Component> lines = new ArrayList<>(lines(stack));
        lines.add(marked);
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        return stack;
    }

    /** Returns the stack without price lines, or null when it has none. */
    static ItemStack strip(ItemStack stack) {
        List<Component> lines = lines(stack);
        List<Component> kept = lines.stream().filter(line -> !MARK.equals(line.insertion())).toList();
        if (kept.size() == lines.size()) return null;
        if (kept.isEmpty()) stack.resetData(DataComponentTypes.LORE);
        else stack.setData(DataComponentTypes.LORE, ItemLore.lore(kept));
        return stack;
    }

    private static List<Component> lines(ItemStack stack) {
        ItemLore lore = stack.getData(DataComponentTypes.LORE);
        return lore == null ? List.of() : lore.lines();
    }
}
