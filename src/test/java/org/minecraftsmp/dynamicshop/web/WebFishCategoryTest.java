package org.minecraftsmp.dynamicshop.web;

import static org.junit.Assert.*;

import org.junit.Test;

public class WebFishCategoryTest {
    @Test
    public void onlyTheFishSettingMovesACustomItemToFish() {
        assertTrue(WebServer.isFishWebsiteCategory("FISH"));
        assertTrue(WebServer.isFishWebsiteCategory(" fish "));
        assertFalse(WebServer.isFishWebsiteCategory(null));
        assertFalse(WebServer.isFishWebsiteCategory(""));
        assertFalse(WebServer.isFishWebsiteCategory("CUSTOM_8"));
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
