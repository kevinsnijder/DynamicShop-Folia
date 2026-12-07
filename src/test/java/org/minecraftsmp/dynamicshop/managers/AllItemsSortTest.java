package org.minecraftsmp.dynamicshop.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.bukkit.Material;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.minecraftsmp.dynamicshop.category.ItemCategory;

/** All Items lists the shop alphabetically by visible name. */
public class AllItemsSortTest {
    private static final List<Material> ITEMS =
            List.of(Material.STONE, Material.ACACIA_LOG, Material.OAK_PLANKS, Material.BONE);

    @Before
    public void setUp() {
        for (Material mat : ITEMS) {
            ShopDataManager.itemConfigs.put(mat, config());
        }
    }

    @After
    public void tearDown() {
        for (Material mat : ITEMS) {
            ShopDataManager.itemConfigs.remove(mat);
        }
    }

    @Test
    public void allItemsAreSortedByName() {
        List<Material> items = ShopDataManager.getBrowsableItemsInCategory(ItemCategory.MISC);
        assertTrue(items.containsAll(ITEMS));
        List<Material> ours = items.stream().filter(ITEMS::contains).toList();
        assertEquals(
                List.of(Material.ACACIA_LOG, Material.BONE, Material.OAK_PLANKS, Material.STONE),
                ours);
    }

    private static ShopDataManager.ShopItemConfig config() {
        return new ShopDataManager.ShopItemConfig(
                1.0, null, null, null, null, false, false, null, null);
    }
}
