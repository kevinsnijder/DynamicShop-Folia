package org.minecraftsmp.dynamicshop.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/** EvenMoreFish fish pay their fixed worth, rounded like other sales, and never sell for nothing. */
public class EvenMoreFishWrapperTest {

    @After
    public void tearDown() {
        ConfigCacheManager.wholeCoins = false;
    }

    @Test
    public void wholeCoinsRoundDownButAFishWorthAnythingPaysAtLeastOneCoin() {
        ConfigCacheManager.wholeCoins = true;
        assertEquals(10.0, EvenMoreFishWrapper.unitValue(10.46, 1.0), 0.0);
        assertEquals(1.0, EvenMoreFishWrapper.unitValue(0.58, 1.0), 0.0);
        assertEquals(20.0, EvenMoreFishWrapper.unitValue(10.46, 2.0), 0.0);
    }

    @Test
    public void worthlessOrInvalidFishAreNotSellable() {
        ConfigCacheManager.wholeCoins = true;
        assertEquals(0.0, EvenMoreFishWrapper.unitValue(0.0, 1.0), 0.0);
        assertEquals(0.0, EvenMoreFishWrapper.unitValue(-5.0, 1.0), 0.0);
        assertEquals(0.0, EvenMoreFishWrapper.unitValue(Double.NaN, 1.0), 0.0);
        assertEquals(0.0, EvenMoreFishWrapper.unitValue(10.0, 0.0), 0.0);
    }

    @Test
    public void fractionalModeKeepsTheExactWorth() {
        assertEquals(0.58, EvenMoreFishWrapper.unitValue(0.58, 1.0), 1e-9);
    }

    @Test
    public void catalogPriceRangeFollowsTheLengthRange() {
        ConfigCacheManager.wholeCoins = true;
        var cod = EvenMoreFishWrapper.species("EMF:Common:Cod", "Cod", "Common", 1, 30, null, 0, 0.7, 1.0, "COD");
        assertEquals(1.0, cod.minPrice(), 0.0);
        assertEquals(21.0, cod.maxPrice(), 0.0);
        assertEquals(0.7, cod.pricePerCm(), 1e-9);
        assertFalse(cod.fixedPrice());
        var doubled = EvenMoreFishWrapper.species("k", "Cod", "Common", 10, 30, null, 0, 0.7, 2.0, "COD");
        assertEquals(14.0, doubled.minPrice(), 0.0);
        assertEquals(42.0, doubled.maxPrice(), 0.0);
    }

    @Test
    public void setWorthAndSetSizeGiveOneFixedPrice() {
        ConfigCacheManager.wholeCoins = true;
        var crab = EvenMoreFishWrapper.species("k", "Hermit Crab", "Epic", 5, 50, null, 115, 0.25, 1.0, "oraxen:emf_hermit_crab");
        assertTrue(crab.fixedPrice());
        assertEquals(115.0, crab.minPrice(), 0.0);
        assertEquals(115.0, crab.maxPrice(), 0.0);
        var sized = EvenMoreFishWrapper.species("k", "Snail", "Rare", 5, 50, 20.0, 0, 0.45, 1.0, "COD");
        assertEquals(20.0, sized.minLength(), 0.0);
        assertEquals(20.0, sized.maxLength(), 0.0);
        assertEquals(9.0, sized.minPrice(), 0.0);
        assertEquals(9.0, sized.maxPrice(), 0.0);
    }

    @Test
    public void junkAndLengthlessFishStayOffTheCatalog() {
        assertNull(EvenMoreFishWrapper.species("k", "Boot", "Junk", 1, 10, null, 0, 0, 1.0, "LEATHER_BOOTS"));
        assertNull(EvenMoreFishWrapper.species("k", "Shell", "Junk", -1, -1, null, 0, 0.5, 1.0, "NAUTILUS_SHELL"));
        assertTrue(EvenMoreFishWrapper.species().isEmpty());
    }

    @Test
    public void fishKeysAreRecognisedAndNothingIsAFishWithoutEvenMoreFish() {
        assertTrue(EvenMoreFishWrapper.isFishKey("EMF:Rare:Nemo"));
        assertFalse(EvenMoreFishWrapper.isFishKey("COD"));
        assertFalse(EvenMoreFishWrapper.isFishKey(null));
        assertNull(EvenMoreFishWrapper.find(null));
    }
}
