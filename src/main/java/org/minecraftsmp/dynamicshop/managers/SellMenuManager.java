package org.minecraftsmp.dynamicshop.managers;

import java.util.ArrayList;
import org.minecraftsmp.dynamicshop.util.GameModeGuard;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.minecraftsmp.dynamicshop.util.FoliaScheduler;
import org.minecraftsmp.dynamicshop.DynamicShop;
import org.minecraftsmp.dynamicshop.util.PaperCompat;
import org.minecraftsmp.dynamicshop.util.ShopItemBuilder;

/**
 * A real deposit inventory whose controls are drawn once; the sale is priced only when the player confirms,
 * so nothing in the menu or the player's inventory is ever re-sent while it is open.
 */
public final class SellMenuManager implements Listener {
    static final int ACCEPT = 47, TOTAL = 49, CANCEL = 51;
    private final DynamicShop plugin;
    private final SellBasketService sales;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public SellMenuManager(DynamicShop plugin) {
        this.plugin = plugin;
        sales = new SellBasketService(plugin);
    }

    private boolean allowed(Player player) {
        return plugin.getConfig().getBoolean("gui.sell_menu_enabled", true)
                && player.hasPermission("dynamicshop.use") && player.hasPermission("dynamicshop.use.sellgui")
                && GameModeGuard.canTrade(player);
    }

    public void open(Player player) {
        if (GameModeGuard.deny(plugin, player)) return;
        if (!allowed(player)) {
            player.sendMessage(text("sell-gui-unavailable", "&cThe sell menu is disabled or you do not have permission to use it.", Map.of()));
            return;
        }
        player.closeInventory();
        Session previous = sessions.get(player.getUniqueId());
        if (previous != null) close(previous);
        Session session = new Session(player);
        sessions.put(player.getUniqueId(), session);
        drawControls(session);
        player.openInventory(session.inventory);
    }

    private String text(String key, String fallback, Map<String, String> values) {
        String result = plugin.getMessageManager().getMessage(key, values, fallback);
        return result == null ? "" : result;
    }

    private void drawControls(Session session) {
        boolean themed = org.minecraftsmp.dynamicshop.util.GuiTheme.enabled(plugin, session.owner);
        for (int slot = SellBasketService.INPUT_SLOTS; slot < 54; slot++)
            session.inventory.setItem(slot, themed ? new ItemStack(Material.AIR) : ShopItemBuilder.navItem(" ", Material.GRAY_STAINED_GLASS_PANE));
        session.inventory.setItem(ACCEPT, org.minecraftsmp.dynamicshop.util.GuiTheme.button(plugin, session.owner,
                text("sell-gui-accept", "&a&lConfirm sale", Map.of()), "moonstone_confirm_button", Material.LIME_CONCRETE,
                text("sell-gui-accept-lore", "&7Sell the items placed above.", Map.of())));
        session.inventory.setItem(CANCEL, org.minecraftsmp.dynamicshop.util.GuiTheme.button(plugin, session.owner,
                text("sell-gui-cancel", "&c&lCancel", Map.of()), "moonstone_cancel_button", Material.RED_CONCRETE,
                text("sell-gui-cancel-lore", "&7Return your items and close.", Map.of())));
        session.inventory.setItem(TOTAL, org.minecraftsmp.dynamicshop.util.GuiTheme.button(plugin, session.owner,
                text("sell-gui-info", "&e&lHow selling works", Map.of()), "moonstone_total_button", Material.PAPER,
                text("sell-gui-info-lore", "&7The price is worked out when you confirm.", Map.of()),
                text("sell-gui-tax-note", "&7Prices include sell tax.", Map.of()),
                text("sell-gui-return-note", "&7Unsold items will be returned.", Map.of())));
    }

    private Session session(Inventory inventory) {
        if (!(inventory.getHolder() instanceof Session candidate)) return null;
        return sessions.get(candidate.owner.getUniqueId()) == candidate ? candidate : null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        Session session = session(event.getView().getTopInventory());
        if (session == null) return;
        if (!event.getWhoClicked().getUniqueId().equals(session.owner.getUniqueId()) || session.processing
                || event instanceof InventoryCreativeEvent || event.getAction() == InventoryAction.COLLECT_TO_CURSOR
                || event.getAction() == InventoryAction.CLONE_STACK) {
            event.setCancelled(true);
            return;
        }
        int slot = event.getRawSlot();
        if (slot >= SellBasketService.INPUT_SLOTS && slot < 54) {
            event.setCancelled(true);
            if (slot != ACCEPT && slot != CANCEL) return;
            session.processing = true;
            FoliaScheduler.runForEntity(plugin, session.owner, () -> {
                if (session.closed) return;
                if (slot == CANCEL) {
                    session.owner.closeInventory();
                    close(session);
                    return;
                }
                confirm(session);
            });
        } else if (slot >= 54 && event.isShiftClick()) {
            event.setCancelled(true);
            transferIntoMenu(session, event.getSlot());
        }
    }

    private void confirm(Session session) {
        var result = sales.sell(session.owner, session.inventory);
        session.processing = false;
        if (result.status() == SellBasketService.Status.SOLD) {
            if (result.paidItems() > 0) {
                String amounts = result.paidTotals().entrySet().stream()
                        .map(total -> plugin.getEconomyManager().format(total.getValue(), total.getKey()))
                        .collect(java.util.stream.Collectors.joining(", "));
                session.owner.sendMessage(text("sell-gui-sold", "&aSold &f{count} &aitems for &f{price}&a.",
                        Map.of("count", String.valueOf(result.paidItems()), "price", amounts)));
            }
        } else if (result.status() == SellBasketService.Status.DENIED) {
            session.owner.closeInventory();
            close(session);
        } else if (result.status() == SellBasketService.Status.EMPTY) {
            session.owner.sendMessage(text("sell-gui-nothing", "&cThere are no sellable items in this menu.", Map.of()));
        }
    }

    private void transferIntoMenu(Session session, int playerSlot) {
        if (playerSlot < 0 || playerSlot >= 36) return;
        ItemStack source = session.owner.getInventory().getItem(playerSlot);
        if (source == null || source.getType() == Material.AIR) return;
        int remaining = source.getAmount();
        for (int pass = 0; pass < 2; pass++) for (int slot = 0; slot < SellBasketService.INPUT_SLOTS && remaining > 0; slot++) {
            ItemStack existing = session.inventory.getItem(slot);
            boolean empty = existing == null || existing.getType() == Material.AIR;
            if ((pass == 0 && empty) || (pass == 1 && !empty) || (!empty && !existing.isSimilar(source))) continue;
            int current = empty ? 0 : existing.getAmount();
            int moved = Math.min(remaining, Math.max(0, source.getMaxStackSize() - current));
            if (moved == 0) continue;
            ItemStack placed = source.clone();
            placed.setAmount(current + moved);
            session.inventory.setItem(slot, placed);
            remaining -= moved;
        }
        ItemStack leftover = source.clone();
        leftover.setAmount(remaining);
        session.owner.getInventory().setItem(playerSlot, remaining == 0 ? null : leftover);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        Session session = session(event.getView().getTopInventory());
        if (session == null) return;
        if (session.processing || !event.getWhoClicked().getUniqueId().equals(session.owner.getUniqueId())
                || event.getRawSlots().stream().anyMatch(slot -> slot >= SellBasketService.INPUT_SLOTS && slot < 54)) event.setCancelled(true);
    }

    @EventHandler public void onClose(InventoryCloseEvent event) {
        Session session = session(event.getInventory());
        if (session != null && event.getPlayer().getUniqueId().equals(session.owner.getUniqueId())) close(session);
    }
    @EventHandler public void onQuit(PlayerQuitEvent event) {
        Session session = sessions.get(event.getPlayer().getUniqueId());
        if (session != null) close(session);
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onGameModeChange(PlayerGameModeChangeEvent event) {
        GameMode mode = event.getNewGameMode();
        if (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE) return;
        Session session = sessions.get(event.getPlayer().getUniqueId());
        if (session == null) return;
        close(session);
        if (session.owner.getOpenInventory().getTopInventory() == session.inventory) session.owner.closeInventory();
    }
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true) public void onDeath(PlayerDeathEvent event) {
        // Paper deaths can be cancelled; the surviving player still owns the deposited items.
        if (event instanceof Cancellable && ((Cancellable) event).isCancelled()) return;
        Session session = sessions.get(event.getEntity().getUniqueId());
        if (session == null) return;
        if (event.getKeepInventory()) close(session);
        else event.getDrops().addAll(drain(session));
    }

    private List<ItemStack> drain(Session session) {
        if (session.closed) return List.of();
        session.closed = true;
        sessions.remove(session.owner.getUniqueId(), session);
        List<ItemStack> items = new ArrayList<>();
        for (int slot = 0; slot < SellBasketService.INPUT_SLOTS; slot++) {
            ItemStack item = session.inventory.getItem(slot);
            if (item != null && item.getType() != Material.AIR) items.add(item.clone());
            session.inventory.setItem(slot, null);
        }
        return items;
    }

    private void close(Session session) {
        for (ItemStack item : drain(session)) {
            var leftovers = session.owner.getInventory().addItem(item);
            for (ItemStack leftover : leftovers.values()) {
                var drop = session.owner.getWorld().dropItemNaturally(session.owner.getLocation(), leftover);
                drop.setOwner(session.owner.getUniqueId());
            }
        }
    }

    public void shutdown() {
        for (Session session : List.copyOf(sessions.values())) {
            close(session);
            if (session.owner.getOpenInventory().getTopInventory() == session.inventory) session.owner.closeInventory();
        }
    }

    private final class Session implements InventoryHolder {
        final Player owner;
        final Inventory inventory;
        volatile boolean closed;
        boolean processing;
        Session(Player player) {
            owner = player;
            inventory = PaperCompat.createInventory(this, 54,
                    MessageManager.parseComponent(org.minecraftsmp.dynamicshop.util.GuiTheme.title(plugin, player,
                            "sell-gui-title", "&8Sell Items", 54, Map.of()), player));
        }
        @Override public Inventory getInventory() { return inventory; }
    }
}
