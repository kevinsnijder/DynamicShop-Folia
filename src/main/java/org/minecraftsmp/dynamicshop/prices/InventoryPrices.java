package org.minecraftsmp.dynamicshop.prices;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.minecraftsmp.dynamicshop.DynamicShop;
import org.minecraftsmp.dynamicshop.managers.MessageManager;
import org.minecraftsmp.dynamicshop.managers.SellBasketService;
import org.minecraftsmp.dynamicshop.util.FoliaScheduler;

/**
 * Shows a shop price in the tooltip of every sellable item a player holds or sees in a container. Every item packet
 * gets the price line on its way out, so the client never sees the same item with and without it and nothing flickers.
 * The line depends only on the item and the configured base price, never on stock, so equal items always look equal.
 */
public final class InventoryPrices implements Listener {
    private static final String HANDLER = "dynamicshop_prices";
    private static final int PLAYER_SLOTS = 36;
    private final DynamicShop plugin;
    private final SellBasketService sales;
    private final Map<UUID, PriceHandler> handlers = new ConcurrentHashMap<>();
    private final Map<SellBasketService.UnitPrice, Component> lines = new ConcurrentHashMap<>();
    private volatile ItemPackets packets;
    private volatile boolean enabled;
    private volatile boolean broken;

    public InventoryPrices(DynamicShop plugin) {
        this.plugin = plugin;
        sales = new SellBasketService(plugin);
        enabled = plugin.getConfig().getBoolean("gui.inventory-prices", false);
    }

    /** Applies changed prices and settings, and sends every inventory once so it shows them. */
    public void reload() {
        boolean before = enabled;
        enabled = plugin.getConfig().getBoolean("gui.inventory-prices", false);
        lines.clear();
        if (!enabled && !before) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (enabled) inject(player);
            resend(player);
        }
    }

    public void shutdown() {
        enabled = false;
        for (UUID id : handlers.keySet()) remove(id);
    }

    @EventHandler(priority = EventPriority.MONITOR) public void onJoin(PlayerJoinEvent event) {
        if (!enabled) return;
        inject(event.getPlayer());
        resend(event.getPlayer());
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { remove(event.getPlayer().getUniqueId()); }

    /** Creative clients send whole items back, so they only get the real ones. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onGameMode(PlayerGameModeChangeEvent event) {
        PriceHandler handler = handlers.get(event.getPlayer().getUniqueId());
        if (handler == null) return;
        boolean creative = event.getNewGameMode() == GameMode.CREATIVE;
        if (handler.creative == creative) return;
        handler.creative = creative;
        resend(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onOpen(InventoryOpenEvent event) {
        PriceHandler handler = handlers.get(event.getPlayer().getUniqueId());
        if (handler != null) handler.topSlots = pricedTopSlots(event.getInventory());
    }

    /** How many of the container's own slots may show prices: none in plugin menus, whose items are buttons. */
    private int pricedTopSlots(Inventory top) {
        if (plugin.getSellMenuManager() != null && plugin.getSellMenuManager().isSellMenu(top)) return SellBasketService.INPUT_SLOTS;
        if (top.getClass().getSimpleName().startsWith("CraftInventoryCustom")) return 0;
        if (top.getType() == InventoryType.CHEST && top.getLocation() == null && !(top.getHolder(false) instanceof Entity)) return 0;
        return Integer.MAX_VALUE;
    }

    private void resend(Player player) {
        FoliaScheduler.runForEntityLater(plugin, player, player::updateInventory, 1L);
    }

    private void inject(Player player) {
        if (broken || handlers.containsKey(player.getUniqueId())) return;
        try {
            if (packets == null) packets = new ItemPackets(player);
            PriceHandler handler = new PriceHandler(ItemPackets.channel(player), player.getGameMode() == GameMode.CREATIVE);
            handler.channel.pipeline().addBefore("packet_handler", HANDLER, handler);
            handlers.put(player.getUniqueId(), handler);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            fail(ex);
        }
    }

    private void remove(UUID id) {
        PriceHandler handler = handlers.remove(id);
        if (handler == null) return;
        handler.channel.eventLoop().execute(() -> {
            if (handler.channel.pipeline().get(HANDLER) == handler) handler.channel.pipeline().remove(handler);
        });
    }

    /** One failure switches the prices off for everyone: half the items with a price would flicker. */
    private void fail(Throwable cause) {
        if (broken) return;
        broken = true;
        plugin.getLogger().log(Level.WARNING, "Inventory prices don't work on this server version and are now off.", cause);
    }

    private ItemStack withPrice(ItemStack stack) {
        SellBasketService.UnitPrice price = sales.unitPrice(stack);
        return price == null ? null : PriceLore.add(stack, lines.computeIfAbsent(price, this::line));
    }

    private Component line(SellBasketService.UnitPrice price) {
        String amount = plugin.getEconomyManager().format(price.value(), price.currency());
        String text = price.fixed()
                ? plugin.getMessageManager().getMessage("item-price-fixed", Map.of("price", amount), "&7Sells for &f{price}")
                : plugin.getMessageManager().getMessage("item-price", Map.of("price", amount), "&7Sells for up to &f{price}");
        return PriceLore.mark(MessageManager.parseComponent(text == null ? "" : text).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
    }

    /** Sits next to the server's own packet handler of one connection and runs on its network thread. */
    private final class PriceHandler extends ChannelDuplexHandler {
        final Channel channel;
        volatile boolean creative;
        volatile int topSlots = Integer.MAX_VALUE;
        private int openId = -1;
        private int openTop;

        PriceHandler(Channel channel, boolean creative) {
            this.channel = channel;
            this.creative = creative;
        }

        @Override public void write(ChannelHandlerContext context, Object packet, ChannelPromise promise) throws Exception {
            Object sent = packet;
            if (enabled && !broken && !creative) {
                try {
                    sent = priced(packet);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                    fail(ex);
                }
            }
            super.write(context, sent, promise);
        }

        /**
         * A creative client may still hold an item with a price line from just before the switch; take it off again.
         * Clicks report the client's copy of each slot, price line included, so the server is told that copy is current.
         */
        @Override public void channelRead(ChannelHandlerContext context, Object packet) throws Exception {
            Object received = packet;
            try {
                if (packets.isCreativeSlot(packet)) received = packets.mapItem(packet, PriceLore::strip);
                else if (enabled && !broken && !creative && packets.isClick(packet)) received = packets.acceptChanged(packet, InventoryPrices.this::withPrice);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                fail(ex);
            }
            super.channelRead(context, received);
        }

        private Object priced(Object packet) throws ReflectiveOperationException {
            if (packets.isSingleItem(packet)) return packets.mapItem(packet, InventoryPrices.this::withPrice);
            if (packets.isSlot(packet))
                return shows(packets.containerId(packet), packets.slotIndex(packet))
                        ? packets.mapItem(packet, InventoryPrices.this::withPrice) : packet;
            if (!packets.isContent(packet)) return packet;
            int id = packets.containerId(packet);
            if (id > 0) {
                openId = id;
                openTop = packets.contentSize(packet) - PLAYER_SLOTS;
            }
            return packets.mapContent(packet, slot -> shows(id, slot), InventoryPrices.this::withPrice);
        }

        private boolean shows(int containerId, int slot) {
            if (containerId <= 0) return true;
            if (containerId != openId || openTop < 0) return false;
            return slot >= openTop || slot < topSlots;
        }
    }
}
