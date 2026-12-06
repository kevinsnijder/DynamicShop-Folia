package org.minecraftsmp.dynamicshop.commands;

import org.bukkit.Material;
import org.minecraftsmp.dynamicshop.util.GameModeGuard;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.minecraftsmp.dynamicshop.DynamicShop;
import org.minecraftsmp.dynamicshop.category.ItemCategory;
import org.minecraftsmp.dynamicshop.gui.CategorySelectionGUI;
import org.minecraftsmp.dynamicshop.gui.ShopGUI;
import org.minecraftsmp.dynamicshop.managers.CategoryConfigManager;
import org.minecraftsmp.dynamicshop.managers.EvenMoreFishWrapper;
import org.minecraftsmp.dynamicshop.managers.MessageManager;
import org.minecraftsmp.dynamicshop.managers.ShopDataManager;
import org.minecraftsmp.dynamicshop.transactions.Transaction;
import org.minecraftsmp.dynamicshop.util.ShopItemNames;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * /shop command
 *
 * <p>Supported: /shop /shop <category>
 *
 * <p>If no category is provided, opens the CategorySelectionGUI. If category is provided, skip
 * category GUI and go straight to ShopGUI.
 */
public class ShopCommand implements CommandExecutor, TabCompleter {

    private final DynamicShop plugin;

    public ShopCommand(DynamicShop plugin) {
        this.plugin = plugin;
    }

    // --------------------------------------------------------------------
    // COMMAND EXECUTION
    // --------------------------------------------------------------------
    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {

        if (!(sender instanceof Player p)) {
            sender.sendMessage("§cOnly players can open the shop.");
            return true;
        }

        if (!p.hasPermission("dynamicshop.use")) {
            p.sendMessage(plugin.getMessageManager().noPermission());
            return true;
        }

        // Handle /shop sellhand
        if (args.length >= 1 && args[0].equalsIgnoreCase("sellhand")) {
            if (!p.hasPermission("dynamicshop.use.sellhand")) {
                p.sendMessage(plugin.getMessageManager().noPermission());
                return true;
            }
            return handleSellHand(p);
        }

        // Handle /shop sellall [hand]
        if (args.length >= 1 && args[0].equalsIgnoreCase("sellall")) {
            if (!p.hasPermission("dynamicshop.use.sellall")) {
                p.sendMessage(plugin.getMessageManager().noPermission());
                return true;
            }
            return handleSellAll(p, args);
        }

        // Deposit menu; /shop sell <price> still creates a player-shop listing.
        if (args.length >= 1 && args[0].equalsIgnoreCase("sell")
                && (args.length == 1 || (args.length == 2 && args[1].equalsIgnoreCase("gui")))) {
            plugin.getSellMenuManager().open(p);
            return true;
        }

        // Handle /shop sell <price> (player shop listing)
        if (args.length >= 2 && args[0].equalsIgnoreCase("sell")) {
            return handleSellCommand(p, args);
        }

        // /shop
        if (args.length == 0) {
            openCategoryGUI(p);
            return true;
        }

        return openNamedCategory(p, args[0]);
    }

    // --------------------------------------------------------------------
    // GUI OPENING HELPERS
    // --------------------------------------------------------------------
    private void openCategoryGUI(Player p) {
        if (GameModeGuard.deny(plugin, p)) return;
        CategorySelectionGUI gui = new CategorySelectionGUI(plugin, p);
        plugin.getShopListener().registerCategory(p, gui);
        gui.open();
    }

    private void openCategoryDirect(Player p, ItemCategory cat) {
        // Check if category has items
        List<org.bukkit.Material> items = ShopDataManager.getBrowsableItemsInCategory(cat);
        boolean hasSpecialItems =
                plugin.getSpecialShopManager().getAllSpecialItems().values().stream()
                        .anyMatch(item -> item.getCategory() == cat);

        if (items.isEmpty() && !hasSpecialItems) {
            p.sendMessage(plugin.getMessageManager().categoryEmpty());
            return;
        }

        ShopGUI gui = new ShopGUI(plugin, p, cat, true);
        plugin.getShopListener().registerShop(p, gui);
        gui.open();
    }

    // --------------------------------------------------------------------
    // CATEGORY MATCHER
    // --------------------------------------------------------------------
    private ItemCategory matchCategory(String raw) {
        raw = raw.trim().toUpperCase();
        for (ItemCategory c : ItemCategory.values()) {
            if (c.name().equalsIgnoreCase(raw)) return c;
        }
        return null;
    }

    // --------------------------------------------------------------------
    // TAB COMPLETION
    // --------------------------------------------------------------------
    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();

        if (args.length == 2 && args[0].equalsIgnoreCase("sell")
                && s.hasPermission("dynamicshop.use") && s.hasPermission("dynamicshop.use.sellgui")
                && "gui".startsWith(args[1].toLowerCase(java.util.Locale.ROOT))) out.add("gui");

        if (args.length == 2
                && args[0].equalsIgnoreCase("sellall")
                && s.hasPermission("dynamicshop.use")
                && s.hasPermission("dynamicshop.use.sellall")
                && "hand".startsWith(args[1].toLowerCase(java.util.Locale.ROOT))) {
            out.add("hand");
        }

        // /shop <tab>
        if (args.length == 1) {
            // Add sell commands
            if ("sellhand".startsWith(args[0].toLowerCase())) {
                out.add("sellhand");
            }
            if ("sellall".startsWith(args[0].toLowerCase())) {
                out.add("sellall");
            }
            if ("sell".startsWith(args[0].toLowerCase())) {
                out.add("sell");
            }

            for (ItemCategory c : ItemCategory.values()) {
                // Don't suggest special or hidden categories
                if (c == ItemCategory.PERMISSIONS
                        || c == ItemCategory.SERVER_SHOP
                        || c == ItemCategory.PLAYER_SHOPS) {
                    continue;
                }
                // Don't suggest hidden categories
                if (CategoryConfigManager.getSlot(c) < 0) {
                    continue;
                }

                if (c.name().toLowerCase().startsWith(args[0].toLowerCase())) {
                    out.add(c.name().toLowerCase());
                }
            }
        }

        return out;
    }

    // --------------------------------------------------------------------
    // SELL HAND: sell entire held stack to the dynamic shop
    // --------------------------------------------------------------------
    /** Sells the held stack under the shop lock so concurrent regions cannot race. */
    private boolean handleSellHand(Player p) {
        synchronized (ShopDataManager.class) {
            return handleSellHandUnlocked(p);
        }
    }

    private boolean handleSellHandUnlocked(Player p) {
        if (GameModeGuard.deny(plugin, p)) return true;
        if (!plugin.getShopListener().checkTransactionCooldown(p)) return true;
        ItemStack held = p.getInventory().getItemInMainHand();
        EvenMoreFishWrapper.Fish fish = EvenMoreFishWrapper.find(held);
        if (fish != null) return sellHeldFish(p, held, fish);
        SaleTarget custom = customSaleTarget(p, held);
        if (custom == null && !canSellHeldItem(p, held)) return true;
        SaleTarget target =
                custom != null
                        ? custom
                        : new SaleTarget(
                                held.getType(),
                                null,
                                null,
                                ShopDataManager.getBasePrice(held.getType()));
        Material mat = held.getType();
        int amount = held.getAmount();

        if (!(target.variantId() == null
                ? ShopDataManager.canSell(mat, amount)
                : ShopDataManager.canSellVariant(target.variantId(), mat, amount))) {
            int limit =
                    (target.variantId() == null
                            ? ShopDataManager.getSellLimit(mat)
                            : ShopDataManager.getVariantSellLimit(target.variantId(), mat));
            if (limit <= 0) {
                p.sendMessage("§cShop storage is full for this item.");
                return true;
            }
            amount = Math.min(amount, limit);
        }

        double payout = saleValue(target, amount);
        if (!Double.isFinite(payout) || payout < 0) {
            p.sendMessage(plugin.getMessageManager().cannotSell());
            return true;
        }

        // Remove items from hand
        int remaining = held.getAmount() - amount;
        if (remaining <= 0) {
            p.getInventory().setItemInMainHand(null);
        } else {
            held.setAmount(remaining);
        }

        if (target.variantId() == null) ShopDataManager.updateStock(mat, amount);
        else ShopDataManager.updateVariantStock(target.variantId(), amount);
        String currency = plugin.getEconomyManager().getCurrency(mat);
        plugin.getShopListener().recordTransaction(p);
        String itemName = saleName(target.key());
        if (!plugin.getEconomyManager()
                .depositSale(
                        p, payout, currency, amount + "x " + itemName + " [" + target.key() + "]"))
            return true;

        Map<String, String> ph = new HashMap<>();
        ph.put("amount", String.valueOf(amount));
        ph.put("item", itemName);
        ph.put("price", plugin.getEconomyManager().format(payout, currency));
        p.sendMessage(plugin.getMessageManager().getMessage("sold-item-success", ph));

        plugin.getTransactionLogger()
                .log(
                        Transaction.now(
                                p.getName(),
                                Transaction.TransactionType.SELL,
                                target.key(),
                                amount,
                                payout,
                                (target.variantId() == null
                                                ? ShopDataManager.detectCategory(mat)
                                                : plugin.getSpecialShopManager()
                                                        .getSpecialItem(target.variantId())
                                                        .getCategory())
                                        .name(),
                                ""));

        return true;
    }

    /** Sells a held EvenMoreFish fish at its fixed worth; fish never change shop stock or prices. */
    private boolean sellHeldFish(Player p, ItemStack held, EvenMoreFishWrapper.Fish fish) {
        int amount = held.getAmount();
        double payout = fish.value(amount);
        p.getInventory().setItemInMainHand(null);
        String currency = plugin.getEconomyManager().getCurrency(held.getType());
        plugin.getShopListener().recordTransaction(p);
        if (!plugin.getEconomyManager()
                .depositSale(p, payout, currency, amount + "x " + fish.name() + " [" + fish.key() + "]"))
            return true;
        Map<String, String> ph = new HashMap<>();
        ph.put("amount", String.valueOf(amount));
        ph.put("item", fish.name());
        ph.put("price", plugin.getEconomyManager().format(payout, currency));
        p.sendMessage(plugin.getMessageManager().getMessage("sold-item-success", ph));
        return true;
    }

    /** One species of EvenMoreFish fish taken from the inventory during a sell-all. */
    private record FishSale(String key, String name, int amount) {}

    /** Removes every sellable fish (optionally only one species) and adds its worth to the payouts. */
    private int sellInventoryFish(
            Player p,
            String onlyItem,
            Map<String, Double> payoutsByCurrency,
            Map<String, List<FishSale>> fishByCurrency) {
        int sold = 0;
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            ItemStack item = p.getInventory().getItem(i);
            EvenMoreFishWrapper.Fish fish = EvenMoreFishWrapper.find(item);
            if (fish == null || (onlyItem != null && !onlyItem.equals(fish.key()))) continue;
            String currency = plugin.getEconomyManager().getCurrency(item.getType());
            double payout = fish.value(item.getAmount());
            if (!Double.isFinite(payoutsByCurrency.getOrDefault(currency, 0.0) + payout)) continue;
            p.getInventory().setItem(i, null);
            payoutsByCurrency.merge(currency, payout, Double::sum);
            fishByCurrency
                    .computeIfAbsent(currency, key -> new ArrayList<>())
                    .add(new FishSale(fish.key(), fish.name(), item.getAmount()));
            sold += item.getAmount();
        }
        return sold;
    }

    // --------------------------------------------------------------------
    // SELL ALL: sell every sellable item, optionally restricted to the held type
    // --------------------------------------------------------------------
    private boolean handleSellAll(Player p, String[] args) {
        if (args.length > 2 || (args.length == 2 && !args[1].equalsIgnoreCase("hand"))) {
            p.sendMessage(plugin.getMessageManager().getMessage("sellall-usage"));
            return true;
        }
        if (GameModeGuard.deny(plugin, p)) return true;
        if (!plugin.getShopListener().checkTransactionCooldown(p)) return true;
        String onlyItem = null;
        if (args.length == 2) {
            ItemStack held = p.getInventory().getItemInMainHand();
            EvenMoreFishWrapper.Fish fish = EvenMoreFishWrapper.find(held);
            if (fish != null) return sellAllMatchingItems(p, fish.key());
            SaleTarget custom = customSaleTarget(p, held);
            if (custom == null && !canSellHeldItem(p, held)) return true;
            onlyItem = custom != null ? custom.key() : held.getType().name();
        }
        return sellAllMatchingItems(p, onlyItem);
    }

    private boolean sellAllMatchingItems(Player p, String onlyItem) {
        Map<String, Integer> sellable =
                EvenMoreFishWrapper.isFishKey(onlyItem) ? Map.of() : findSellableItems(p, onlyItem);
        boolean hasFish = false;
        for (ItemStack item : p.getInventory().getContents()) {
            EvenMoreFishWrapper.Fish fish = EvenMoreFishWrapper.find(item);
            if (fish != null && (onlyItem == null || onlyItem.equals(fish.key()))) {
                hasFish = true;
                break;
            }
        }

        if (sellable.isEmpty() && !hasFish) {
            p.sendMessage("§c✗ §7You don't have any items to sell!");
            return true;
        }

        Map<String, Double> payoutsByCurrency = new java.util.LinkedHashMap<>();
        Map<String, List<Transaction>> salesByCurrency = new java.util.LinkedHashMap<>();
        Map<String, List<FishSale>> fishByCurrency = new java.util.LinkedHashMap<>();
        int totalItems = 0;

        for (Map.Entry<String, Integer> entry : sellable.entrySet()) {
            totalItems += sellMaterial(p, entry, payoutsByCurrency, salesByCurrency);
        }
        totalItems += sellInventoryFish(p, onlyItem, payoutsByCurrency, fishByCurrency);

        if (totalItems == 0) {
            p.sendMessage("§c✗ §7No items could be sold (shop storage may be full).");
            return true;
        }

        StringBuilder payoutSummary = new StringBuilder();
        int paidItems = 0;
        int paidTypes = 0;
        plugin.getShopListener().recordTransaction(p);
        for (Map.Entry<String, Double> payoutEntry : payoutsByCurrency.entrySet()) {
            List<Transaction> sales = salesByCurrency.getOrDefault(payoutEntry.getKey(), List.of());
            List<FishSale> fishSales = fishByCurrency.getOrDefault(payoutEntry.getKey(), List.of());
            java.util.StringJoiner items = new java.util.StringJoiner(", ");
            for (Transaction sale : sales) {
                items.add(
                        sale.getAmount()
                                + "x "
                                + saleName(sale.getItem())
                                + " ["
                                + sale.getItem()
                                + "]");
            }
            for (FishSale fish : fishSales) {
                items.add(fish.amount() + "x " + fish.name() + " [" + fish.key() + "]");
            }
            if (!plugin.getEconomyManager()
                    .depositSale(p, payoutEntry.getValue(), payoutEntry.getKey(), items.toString()))
                continue;
            for (Transaction sale : sales) {
                plugin.getTransactionLogger().log(sale);
                paidItems += sale.getAmount();
                paidTypes++;
            }
            for (FishSale fish : fishSales) {
                paidItems += fish.amount();
            }
            paidTypes += (int) fishSales.stream().map(FishSale::key).distinct().count();
            if (payoutSummary.length() > 0) {
                payoutSummary.append(", ");
            }
            payoutSummary.append(
                    plugin.getEconomyManager()
                            .format(payoutEntry.getValue(), payoutEntry.getKey()));
        }

        if (paidTypes == 0) return true;
        p.sendMessage(
                "§a✓ §7Sold §f"
                        + paidItems
                        + " items §7(§e"
                        + paidTypes
                        + " types§7) for §a"
                        + MessageManager.toLegacy(payoutSummary.toString()));

        return true;
    }

    private boolean handleSellCommand(Player player, String[] args) {
        if (!plugin.getPlayerShopManager().isEnabled()) {
            player.sendMessage("§cPlayer shops are currently disabled.");
            return true;
        }
        // Check permission
        if (!player.hasPermission("dynamicshop.playershop.sell")) {
            player.sendMessage(
                    plugin.getMessageManager().getMessage("playershop-no-permission-sell"));
            return true;
        }

        // Parse price
        double price;
        try {
            price = Double.parseDouble(args[1]);
        } catch (NumberFormatException e) {
            player.sendMessage(plugin.getMessageManager().getMessage("playershop-invalid-price"));
            player.sendMessage(plugin.getMessageManager().getMessage("playershop-price-example"));
            return true;
        }

        if (!Double.isFinite(price) || price <= 0) {
            player.sendMessage(
                    plugin.getMessageManager().getMessage("playershop-price-must-be-positive"));
            return true;
        }
        if (GameModeGuard.deny(plugin, player)) return true;

        // Get held item
        ItemStack heldItem = player.getInventory().getItemInMainHand();

        if (heldItem == null || heldItem.getType() == Material.AIR) {
            player.sendMessage(plugin.getMessageManager().getMessage("playershop-hold-item"));
            return true;
        }

        if (isDamaged(heldItem)) {
            player.sendMessage(plugin.getMessageManager().cannotSellDamaged());
            return true;
        }

        // Check max listings
        int maxListings = plugin.getConfig().getInt("player-shops.max-listings-per-player", 27);
        int currentListings = plugin.getPlayerShopManager().getListingCount(player.getUniqueId());

        if (currentListings >= maxListings) {
            Map<String, String> ph1 = new HashMap<>();
            ph1.put("max", String.valueOf(maxListings));
            player.sendMessage(
                    plugin.getMessageManager().getMessage("playershop-max-listings", ph1));
            player.sendMessage(
                    plugin.getMessageManager().getMessage("playershop-remove-items-first"));
            return true;
        }

        // Clone item and remove from hand
        ItemStack itemToList = heldItem.clone();
        player.getInventory().setItemInMainHand(null);

        // Add to shop
        boolean success = plugin.getPlayerShopManager().addListing(player, itemToList, price);

        if (success) {
            String itemName = itemToList.getType().toString().toLowerCase().replace("_", " ");
            Map<String, String> ph2 = new HashMap<>();
            ph2.put("item", itemName);
            ph2.put("amount", String.valueOf(itemToList.getAmount()));
            ph2.put("price", plugin.getEconomyManager().format(price));
            player.sendMessage(plugin.getMessageManager().getMessage("playershop-listed", ph2));
            player.sendMessage(plugin.getMessageManager().getMessage("playershop-listed-success"));
        } else {
            // Return item if failed
            player.getInventory().addItem(itemToList);
            player.sendMessage(plugin.getMessageManager().getMessage("playershop-listing-failed"));
        }

        return true;
    }

    private boolean isDamaged(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (meta instanceof org.bukkit.inventory.meta.Damageable damageable) {
            return damageable.hasDamage();
        }
        return false;
    }

    private boolean canSellHeldItem(Player p, ItemStack held) {
        if (held == null || held.getType() == Material.AIR) {
            p.sendMessage("§c✗ §7You're not holding anything!");
            return false;
        }
        if (isDamaged(held)) {
            p.sendMessage(plugin.getMessageManager().cannotSellDamaged());
            return false;
        }
        Material mat = held.getType();
        if (!isShopSellMatch(held, mat) || ShopDataManager.getBasePrice(mat) < 0) {
            p.sendMessage(plugin.getMessageManager().cannotSell());
            return false;
        }
        if (ShopDataManager.isSellDisabled(mat)) {
            p.sendMessage("§cSelling this item is disabled.");
            return false;
        }
        return true;
    }

    private boolean isShopSellMatch(ItemStack item, Material mat) {
        if (item == null || item.getType() != mat) {
            return false;
        }

        ItemStack template = ShopDataManager.getTemplate(mat);
        if (template == null) {
            template = new ItemStack(mat, 1);
        }

        ItemStack oneItem = item.clone();
        oneItem.setAmount(1);
        ItemStack oneTemplate = template.clone();
        oneTemplate.setAmount(1);
        return oneItem.isSimilar(oneTemplate);
    }

    private boolean openNamedCategory(Player p, String categoryName) {
        // /shop <category>
        ItemCategory cat = matchCategory(categoryName);
        if (cat == null) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("category", categoryName);
            p.sendMessage(plugin.getMessageManager().getMessage("unknown-category", placeholders));
            p.sendMessage(plugin.getMessageManager().getMessage("list-categories"));
            for (ItemCategory c : ItemCategory.values()) {
                // Don't show special categories
                if (c == ItemCategory.PERMISSIONS
                        || c == ItemCategory.SERVER_SHOP
                        || c == ItemCategory.PLAYER_SHOPS) {
                    continue;
                }
                p.sendMessage("  §e" + c.name().toLowerCase());
            }
            return true;
        }

        // Don't allow direct access to special categories
        if (cat == ItemCategory.PERMISSIONS
                || cat == ItemCategory.SERVER_SHOP
                || cat == ItemCategory.PLAYER_SHOPS) {
            p.sendMessage(plugin.getMessageManager().getMessage("cannot-access-special-category"));
            return true;
        }
        if (GameModeGuard.deny(plugin, p)) return true;

        // Don't allow access to hidden categories
        if (CategoryConfigManager.getSlot(cat) < 0) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("category", categoryName);
            p.sendMessage(plugin.getMessageManager().getMessage("unknown-category", placeholders));
            return true;
        }

        openCategoryDirect(p, cat);
        return true;
    }

    private record SaleTarget(Material mat, String variantId, ItemStack template, double price) {
        String key() {
            return variantId == null ? mat.name() : "VARIANT:" + variantId;
        }
    }

    private SaleTarget customSaleTarget(Player p, ItemStack stack) {
        if (stack == null || isDamaged(stack) || plugin.getSpecialShopManager() == null)
            return null;
        var item = plugin.getSpecialShopManager().findTradeItem(stack);
        if (item == null || !plugin.getSpecialShopManager().canTrade(p, item.getId(), false))
            return null;
        return new SaleTarget(
                stack.getType(),
                item.getId(),
                plugin.getSpecialShopManager().getTradeTemplate(item),
                item.getPrice());
    }

    private SaleTarget saleTarget(String key) {
        if (key.startsWith("VARIANT:")) {
            var item = plugin.getSpecialShopManager().getSpecialItem(key.substring(8));
            ItemStack template = plugin.getSpecialShopManager().getTradeTemplate(item);
            return new SaleTarget(template.getType(), item.getId(), template, item.getPrice());
        }
        Material mat = Material.valueOf(key);
        return new SaleTarget(mat, null, null, ShopDataManager.getBasePrice(mat));
    }

    private String saleName(String key) {
        return key.startsWith("VARIANT:")
                ? plugin.getSpecialShopManager().getSpecialItem(key.substring(8)).getName()
                : ShopItemNames.getDisplayName(Material.valueOf(key));
    }

    private boolean isTargetMatch(ItemStack item, SaleTarget target) {
        return target.variantId() == null
                ? isShopSellMatch(item, target.mat())
                : item != null
                        && target.template().isSimilar(item)
                        && item.isSimilar(target.template());
    }

    private double saleValue(SaleTarget target, int amount) {
        return target.variantId() == null
                ? ShopDataManager.getTotalSellValue(target.mat(), amount)
                : ShopDataManager.getTotalVariantSellValue(
                        target.variantId(), target.mat(), target.price(), amount);
    }

    private Map<String, Integer> findSellableItems(Player p, String onlyItem) {
        Map<String, Integer> sellable = new java.util.LinkedHashMap<>();
        for (ItemStack item : p.getInventory().getContents()) {
            if (item == null || item.getType() == Material.AIR || isDamaged(item)) continue;
            SaleTarget custom = customSaleTarget(p, item);
            String key;
            if (custom != null) key = custom.key();
            else {
                Material mat = item.getType();
                if (ShopDataManager.getBasePrice(mat) < 0
                        || ShopDataManager.isSellDisabled(mat)
                        || !isShopSellMatch(item, mat)) continue;
                key = mat.name();
            }
            if (onlyItem == null || onlyItem.equals(key))
                sellable.merge(key, item.getAmount(), Integer::sum);
        }
        return sellable;
    }

    /** Sells one material under the shop lock so concurrent regions cannot race. */
    private int sellMaterial(
            Player p,
            Map.Entry<String, Integer> entry,
            Map<String, Double> payoutsByCurrency,
            Map<String, List<Transaction>> salesByCurrency) {
        synchronized (ShopDataManager.class) {
            return sellMaterialUnlocked(p, entry, payoutsByCurrency, salesByCurrency);
        }
    }

    private int sellMaterialUnlocked(
            Player p,
            Map.Entry<String, Integer> entry,
            Map<String, Double> payoutsByCurrency,
            Map<String, List<Transaction>> salesByCurrency) {
        SaleTarget target = saleTarget(entry.getKey());
        Material mat = target.mat();
        int amount = entry.getValue();

        // Check stock limits
        if (!(target.variantId() == null
                ? ShopDataManager.canSell(mat, amount)
                : ShopDataManager.canSellVariant(target.variantId(), mat, amount))) {
            int limit =
                    (target.variantId() == null
                            ? ShopDataManager.getSellLimit(mat)
                            : ShopDataManager.getVariantSellLimit(target.variantId(), mat));
            if (limit <= 0) return 0;
            amount = Math.min(amount, limit);
        }

        if (amount <= 0) return 0;
        double quote = saleValue(target, amount);
        String currency = plugin.getEconomyManager().getCurrency(mat);
        if (!Double.isFinite(quote)
                || quote < 0
                || !Double.isFinite(payoutsByCurrency.getOrDefault(currency, 0.0) + quote))
            return 0;
        Map<Integer, ItemStack> originalSlots = new HashMap<>();
        // Remove items from inventory
        int actuallySold = removeSellableItems(p, target, amount, originalSlots);
        if (actuallySold <= 0) {
            return 0;
        }

        double payout = saleValue(target, actuallySold);
        if (!Double.isFinite(payout)
                || payout < 0
                || !Double.isFinite(payoutsByCurrency.getOrDefault(currency, 0.0) + payout)) {
            originalSlots.forEach((slot, original) -> p.getInventory().setItem(slot, original));
            return 0;
        }

        if (target.variantId() == null) ShopDataManager.updateStock(mat, actuallySold);
        else ShopDataManager.updateVariantStock(target.variantId(), actuallySold);
        payoutsByCurrency.merge(currency, payout, Double::sum);

        salesByCurrency
                .computeIfAbsent(currency, key -> new ArrayList<>())
                .add(
                        Transaction.now(
                                p.getName(),
                                Transaction.TransactionType.SELL,
                                target.key(),
                                actuallySold,
                                payout,
                                (target.variantId() == null
                                                ? ShopDataManager.detectCategory(mat)
                                                : plugin.getSpecialShopManager()
                                                        .getSpecialItem(target.variantId())
                                                        .getCategory())
                                        .name(),
                                ""));
        return actuallySold;
    }

    private int removeSellableItems(
            Player p, SaleTarget target, int amount, Map<Integer, ItemStack> originalSlots) {
        int toRemove = amount;
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            ItemStack item = p.getInventory().getItem(i);
            if (isTargetMatch(item, target) && !isDamaged(item) && toRemove > 0) {
                originalSlots.put(i, item.clone());
                int take = Math.min(item.getAmount(), toRemove);
                int newAmt = item.getAmount() - take;
                if (newAmt <= 0) {
                    p.getInventory().setItem(i, null);
                } else {
                    item.setAmount(newAmt);
                }
                toRemove -= take;
            }
        }

        return amount - toRemove;
    }
}
