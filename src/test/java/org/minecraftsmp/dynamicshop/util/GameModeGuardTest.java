package org.minecraftsmp.dynamicshop.util;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.minecraftsmp.dynamicshop.DynamicShop;
import org.minecraftsmp.dynamicshop.commands.SellCommand;
import org.minecraftsmp.dynamicshop.commands.ShopCommand;
import org.minecraftsmp.dynamicshop.managers.PlayerShopManager;
import org.minecraftsmp.dynamicshop.managers.SellMenuManager;
import org.minecraftsmp.dynamicshop.support.PlainTestStack;
import org.minecraftsmp.dynamicshop.support.PluginTestFixture;
import static org.junit.Assert.*;

public class GameModeGuardTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    /** Builds a player in the given game mode that records its messages and fails on any other call. */
    private static Player player(GameMode mode, List<String> messages) {
        return PluginTestFixture.proxy(Player.class, (object, method, args) -> switch (method.getName()) {
            case "getGameMode" -> mode;
            case "hasPermission" -> true;
            case "sendMessage" -> {
                messages.add(String.valueOf(args[0]));
                yield null;
            }
            default -> throw new AssertionError("Refused player must not reach " + method.getName());
        });
    }

    @Test
    public void onlySurvivalAndAdventureMayTrade() {
        List<String> messages = new ArrayList<>();
        assertTrue(GameModeGuard.canTrade(player(GameMode.SURVIVAL, messages)));
        assertTrue(GameModeGuard.canTrade(player(GameMode.ADVENTURE, messages)));
        assertFalse(GameModeGuard.canTrade(player(GameMode.CREATIVE, messages)));
        assertFalse(GameModeGuard.canTrade(player(GameMode.SPECTATOR, messages)));
    }

    @Test
    public void creativeAndSpectatorPlayersAreRefusedEveryShopEntry() throws Exception {
        DynamicShop plugin = PluginTestFixture.plugin(directory.getRoot());
        PlayerShopManager manager = new PlayerShopManager(plugin);
        PluginTestFixture.set(plugin, DynamicShop.class, "playerShopManager", manager);
        PluginTestFixture.set(plugin, DynamicShop.class, "sellMenuManager", new SellMenuManager(plugin));
        ShopCommand shop = new ShopCommand(plugin);
        SellCommand sell = new SellCommand(plugin);
        for (GameMode mode : List.of(GameMode.CREATIVE, GameMode.SPECTATOR)) {
            List<String> messages = new ArrayList<>();
            Player player = player(mode, messages);
            assertTrue(shop.onCommand(player, null, "shop", new String[0]));
            assertTrue(shop.onCommand(player, null, "shop", new String[] {"sellhand"}));
            assertTrue(shop.onCommand(player, null, "shop", new String[] {"sellall"}));
            assertTrue(shop.onCommand(player, null, "shop", new String[] {"sell"}));
            assertTrue(shop.onCommand(player, null, "shop", new String[] {"sell", "10"}));
            assertTrue(sell.onCommand(player, null, "sell", new String[0]));
            assertFalse(manager.addListing(player, new PlainTestStack(Material.DIAMOND, 1), 10));
            assertEquals(6, messages.size());
            for (String message : messages) assertEquals(plugin.getMessageManager().wrongGameMode(), message);
        }
    }
}
