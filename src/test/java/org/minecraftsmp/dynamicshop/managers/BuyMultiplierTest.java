package org.minecraftsmp.dynamicshop.managers;

import static org.junit.Assert.assertEquals;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Material;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** A per-item buy multiplier raises only what buying costs; selling keeps paying the base price. */
public class BuyMultiplierTest {
    private final Map<Field, Object> settings = new HashMap<>();
    private final Map<Material, ShopDataManager.ShopItemConfig> items = new HashMap<>();
    private final Map<Material, Double> stocks = new HashMap<>();
    private final Map<String, Double> variantStocks = new HashMap<>();

    @Before
    public void setUp() throws Exception {
        for (Field field : ConfigCacheManager.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && !Modifier.isFinal(field.getModifiers())) {
                settings.put(field, field.get(null));
            }
        }
        items.putAll(ShopDataManager.itemConfigs);
        stocks.putAll(ShopDataManager.stockMap);
        variantStocks.putAll(ShopDataManager.variantStockMap);
        ConfigCacheManager.dynamicPricingEnabled = true;
        ConfigCacheManager.useTimeInflation = false;
        ConfigCacheManager.useStockCurve = true;
        ConfigCacheManager.curveStrength = 0.75;
        ConfigCacheManager.maxStock = 1000;
        ConfigCacheManager.minPriceMultiplier = 0.25;
        ConfigCacheManager.maxPriceMultiplier = 3;
        ConfigCacheManager.minBuyPriceMultiplier = 0.75;
        ConfigCacheManager.negativeStockPercentPerItem = 0.1;
        ConfigCacheManager.sellTaxPercent = 0.3;
        ConfigCacheManager.wholeCoins = false;
        ShopDataManager.stockMap.put(Material.DIAMOND, 200.0);
        ShopDataManager.stockMap.put(Material.EMERALD, 200.0);
    }

    @After
    public void tearDown() throws Exception {
        for (Map.Entry<Field, Object> entry : settings.entrySet()) entry.getKey().set(null, entry.getValue());
        ShopDataManager.itemConfigs.clear();
        ShopDataManager.itemConfigs.putAll(items);
        ShopDataManager.stockMap.clear();
        ShopDataManager.stockMap.putAll(stocks);
        ShopDataManager.variantStockMap.clear();
        ShopDataManager.variantStockMap.putAll(variantStocks);
    }

    private static ShopDataManager.ShopItemConfig item(double base, double multiplier) {
        return new ShopDataManager.ShopItemConfig(base, null, null, null, null, false, false, null, null, multiplier);
    }

    @Test
    public void buyingCostsTheMultipliedPriceAndSellingPaysTheBase() {
        ShopDataManager.itemConfigs.put(Material.DIAMOND, item(400, 3));
        ShopDataManager.itemConfigs.put(Material.EMERALD, item(400, 1));
        for (double amount : new double[] {1, 64, 2304}) {
            assertEquals(
                    3 * ShopDataManager.getTotalBuyCost(Material.EMERALD, amount),
                    ShopDataManager.getTotalBuyCost(Material.DIAMOND, amount),
                    1e-6);
        }
        assertEquals(
                ShopDataManager.getTotalSellValue(Material.EMERALD, 64),
                ShopDataManager.getTotalSellValue(Material.DIAMOND, 64),
                0.0);
    }

    @Test
    public void fixedPricesAndWholeCoinsUseTheMultiplierToo() {
        ShopDataManager.itemConfigs.put(Material.DIAMOND, item(28, 1.5));
        ConfigCacheManager.dynamicPricingEnabled = false;
        assertEquals(42.0 * 10, ShopDataManager.getTotalBuyCost(Material.DIAMOND, 10), 1e-9);
        assertEquals(28.0 * 10 * 0.7, ShopDataManager.getTotalSellValue(Material.DIAMOND, 10), 1e-9);
        ConfigCacheManager.wholeCoins = true;
        ShopDataManager.itemConfigs.put(Material.DIAMOND, item(3, 1.5));
        assertEquals(5.0, ShopDataManager.getTotalBuyCost(Material.DIAMOND, 1), 0.0);
    }

    @Test
    public void storedItemVariantsUseTheirConfigMultiplier() {
        ShopDataManager.itemConfigs.put(Material.DIAMOND, item(100, 2));
        ShopDataManager.itemConfigs.put(Material.EMERALD, item(100, 1));
        ShopDataManager.variantStockMap.put("gem", 50.0);
        ShopDataManager.variantStockMap.put("plain", 50.0);
        assertEquals(
                2 * ShopDataManager.getTotalVariantBuyCost("plain", Material.EMERALD, 100, 16),
                ShopDataManager.getTotalVariantBuyCost("gem", Material.DIAMOND, 100, 16),
                1e-6);
    }

    @Test
    public void multipliersBelowOneOrInvalidMeanNoMultiplier() {
        assertEquals(1.0, item(10, 0.5).buyMultiplier(), 0.0);
        assertEquals(1.0, item(10, Double.NaN).buyMultiplier(), 0.0);
        assertEquals(1.0, item(10, Double.POSITIVE_INFINITY).buyMultiplier(), 0.0);
        assertEquals(1.0, new ShopDataManager.ShopItemConfig(10, null, null, null, null, false, false, null, null)
                .buyMultiplier(), 0.0);
        assertEquals(4.0, item(10, 4).buyMultiplier(), 0.0);
    }
}
