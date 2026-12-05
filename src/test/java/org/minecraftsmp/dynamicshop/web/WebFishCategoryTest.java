package org.minecraftsmp.dynamicshop.web;

import static org.junit.Assert.*;

import org.junit.Test;
import org.minecraftsmp.dynamicshop.managers.EvenMoreFishWrapper;

public class WebFishCategoryTest {
    @Test
    public void nothingIsABaitWithoutEvenMoreFish() {
        assertFalse(EvenMoreFishWrapper.isBait(null));
    }

    @Test
    public void customItemsUseTheirOwnPictureAndVanillaItemsTheUsualOne() {
        assertEquals(
                "custom-items/emf_bait_shrimp.png", WebServer.fishImageUrl("oraxen:emf_bait_shrimp"));
        assertEquals(
                "https://mc.nerothe.com/img/1.21/minecraft_paper.png",
                WebServer.fishImageUrl("PAPER"));
    }
}
