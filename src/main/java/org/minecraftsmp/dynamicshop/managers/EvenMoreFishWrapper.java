package org.minecraftsmp.dynamicshop.managers;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.minecraftsmp.dynamicshop.DynamicShop;

/**
 * Optional EvenMoreFish bridge: lets the shop buy caught fish at the worth EvenMoreFish gives
 * them. Fish are not market items, so their sales never touch stock or prices. No EvenMoreFish
 * classes are loaded unless the plugin is enabled.
 */
public final class EvenMoreFishWrapper {
    public static final String KEY_PREFIX = "EMF:";

    private static Plugin boundPlugin;
    private static Api api;
    private static boolean warned;
    private static final long SPECIES_CACHE_MILLIS = 60_000L;
    private static List<Species> speciesCache;
    private static long speciesCacheTime;

    private EvenMoreFishWrapper() {}

    /** One caught fish: its sale key, display name and payout per item. */
    public record Fish(String key, String name, double unitValue) {
        public double value(int amount) {
            return unitValue * amount;
        }
    }

    /** True when fish selling is switched on in config.yml and EvenMoreFish is running. */
    public static boolean enabled() {
        DynamicShop shop = DynamicShop.getInstance();
        return shop != null && shop.getConfig().getBoolean("evenmorefish.sell-fish", true) && plugin() != null;
    }

    /**
     * Returns the fish held in this stack with its per-item payout, or null when the stack is not
     * a sellable EvenMoreFish fish (fish worth nothing, such as junk, are not sellable). With
     * economy.whole-coins on, the payout is rounded down to a whole coin per fish, but a fish
     * worth anything pays at least 1 coin so small catches never get stuck unsellable.
     */
    public static Fish find(ItemStack stack) {
        if (stack == null || !enabled() || stack.getType() == Material.AIR) return null;
        try {
            Api bridge = api();
            if (bridge == null) return null;
            Object fish = bridge.fish(stack);
            if (fish == null) return null;
            double multiplier = DynamicShop.getInstance().getConfig().getDouble("evenmorefish.price-multiplier", 1.0);
            double unit = unitValue(bridge.worth(fish), multiplier);
            if (unit <= 0) return null;
            String rarity = bridge.rarityId(fish);
            String name = bridge.name(fish);
            return new Fish(KEY_PREFIX + rarity + ":" + name, name, unit);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
            return null;
        }
    }

    /**
     * True when this stack is an EvenMoreFish bait, as EvenMoreFish itself decides. False when
     * EvenMoreFish is not running or too old to tell.
     */
    public static boolean isBait(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR || plugin() == null) return false;
        try {
            Api bridge = api();
            return bridge != null && bridge.bait(stack);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
            return false;
        }
    }

    /**
     * Payout for one fish of the given EvenMoreFish worth, or 0 when it is not sellable. With
     * economy.whole-coins on it is rounded down, but never below 1 coin for a fish worth anything.
     */
    static double unitValue(double worth, double multiplier) {
        double value = worth * multiplier;
        if (!Double.isFinite(value) || value <= 0) return 0;
        return ConfigCacheManager.wholeCoins ? Math.max(1.0, ShopDataManager.wholeSell(value)) : value;
    }

    /**
     * A catchable fish for the website catalog: its sale key, names, length range in cm and the
     * payout range those lengths give. A fish with a fixed price (set-worth) pays the same at
     * every length and has a pricePerCm of 0. itemId is the item a caught fish uses, either a
     * material name or a custom item identifier such as "oraxen:emf_nemo".
     */
    public record Species(
            String key,
            String name,
            String rarity,
            double minLength,
            double maxLength,
            double pricePerCm,
            boolean fixedPrice,
            double minPrice,
            double maxPrice,
            String itemId) {}

    /**
     * Every sellable fish EvenMoreFish can catch, from enabled rarities, for the website. Fish
     * worth nothing, such as junk, are left out. The list is rebuilt at most once a minute and is
     * empty when fish selling is off or EvenMoreFish is not running.
     */
    public static synchronized List<Species> species() {
        if (!enabled()) return List.of();
        long now = System.currentTimeMillis();
        if (speciesCache != null && now - speciesCacheTime < SPECIES_CACHE_MILLIS) return speciesCache;
        List<Species> result = new ArrayList<>();
        try {
            Api bridge = api();
            if (bridge != null) {
                double multiplier =
                        DynamicShop.getInstance().getConfig().getDouble("evenmorefish.price-multiplier", 1.0);
                for (Object rarity : bridge.rarities()) {
                    if (bridge.rarityDisabled(rarity)) continue;
                    String rarityId = bridge.idOf(rarity);
                    String rarityName = bridge.rarityName(rarity, rarityId);
                    for (Object fish : bridge.fishOf(rarity)) {
                        String name = bridge.name(fish);
                        Species entry =
                                species(
                                        KEY_PREFIX + rarityId + ":" + name,
                                        name,
                                        rarityName,
                                        bridge.minSize(fish),
                                        bridge.maxSize(fish),
                                        bridge.setSize(fish),
                                        bridge.setWorth(fish),
                                        bridge.worthMultiplier(fish),
                                        multiplier,
                                        bridge.itemId(fish));
                        if (entry != null) result.add(entry);
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
        }
        speciesCache = List.copyOf(result);
        speciesCacheTime = now;
        return speciesCache;
    }

    /**
     * Works out the length and payout range of one fish the way EvenMoreFish prices a catch: a
     * set-worth wins at any length, otherwise worth is worth-multiplier times length, where a set
     * size fixes the length. Returns null when no catch of this fish is sellable.
     */
    static Species species(
            String key,
            String name,
            String rarity,
            double minSize,
            double maxSize,
            Double setSize,
            double setWorth,
            double worthPerCm,
            double multiplier,
            String itemId) {
        double minLength = setSize != null ? setSize : minSize;
        double maxLength = setSize != null ? setSize : Math.max(minSize, maxSize);
        if (setWorth > 0) {
            double price = unitValue(setWorth, multiplier);
            if (price <= 0) return null;
            return new Species(key, name, rarity, Math.max(0, minLength), Math.max(0, maxLength), 0, true, price, price, itemId);
        }
        if (minLength < 0 || worthPerCm <= 0) return null;
        double minPrice = unitValue(minLength * worthPerCm, multiplier);
        double maxPrice = unitValue(maxLength * worthPerCm, multiplier);
        if (maxPrice <= 0) return null;
        if (minPrice <= 0) minPrice = maxPrice;
        return new Species(key, name, rarity, minLength, maxLength, worthPerCm * multiplier, false, minPrice, maxPrice, itemId);
    }

    /** True for sale keys made by {@link #find(ItemStack)}. */
    public static boolean isFishKey(String key) {
        return key != null && key.startsWith(KEY_PREFIX);
    }

    private static Plugin plugin() {
        if (Bukkit.getServer() == null) return null;
        Plugin plugin = Bukkit.getPluginManager().getPlugin("EvenMoreFish");
        return plugin != null && plugin.isEnabled() ? plugin : null;
    }

    private static synchronized Api api() throws ReflectiveOperationException {
        Plugin plugin = plugin();
        if (plugin == null) return null;
        if (plugin != boundPlugin || api == null) {
            api = new Api(plugin);
            boundPlugin = plugin;
        }
        return api;
    }

    private static synchronized void warnOnce(Throwable error) {
        if (warned) return;
        warned = true;
        DynamicShop shop = DynamicShop.getInstance();
        if (shop != null) shop.getLogger().warning("EvenMoreFish fish could not be priced: " + error);
    }

    /** Reflection handles for the EvenMoreFish API, resolved once per plugin instance. */
    private static final class Api {
        private final Object emfApi;
        private final Method isFish;
        private final Method isBait;
        private final Method getFish;
        private final Method getValue;
        private final Method getRarity;
        private final Method getDisplayName;
        private Method rarityGetId;

        Api(Plugin plugin) throws ReflectiveOperationException {
            ClassLoader loader = plugin.getClass().getClassLoader();
            emfApi = plugin.getClass().getMethod("getApi").invoke(plugin);
            Class<?> apiClass = Class.forName("com.oheers.fish.api.EMFAPI", true, loader);
            isFish = apiClass.getMethod("isFish", ItemStack.class);
            isBait = optionalMethod(apiClass, "isBait", ItemStack.class);
            getFish = apiClass.getMethod("getFish", ItemStack.class);
            Class<?> fishInterface = Class.forName("com.oheers.fish.api.fishing.items.IFish", true, loader);
            getValue = Class.forName("com.oheers.fish.selling.WorthNBT", true, loader).getMethod("getValue", fishInterface);
            Class<?> fishClass = Class.forName("com.oheers.fish.fishing.items.Fish", true, loader);
            getRarity = fishClass.getMethod("getRarity");
            getDisplayName = fishClass.getMethod("getDisplayName");
        }

        boolean bait(ItemStack stack) throws ReflectiveOperationException {
            return emfApi != null && isBait != null && Boolean.TRUE.equals(isBait.invoke(emfApi, stack));
        }

        private static Method optionalMethod(Class<?> type, String name, Class<?>... parameters) {
            try {
                return type.getMethod(name, parameters);
            } catch (NoSuchMethodException e) {
                return null;
            }
        }

        Object fish(ItemStack stack) throws ReflectiveOperationException {
            if (emfApi == null || !Boolean.TRUE.equals(isFish.invoke(emfApi, stack))) return null;
            return getFish.invoke(emfApi, stack);
        }

        double worth(Object fish) throws ReflectiveOperationException {
            Object value = getValue.invoke(null, fish);
            if (value instanceof Optional<?> optional && optional.orElse(null) instanceof Double worth) return worth;
            return 0;
        }

        String rarityId(Object fish) throws ReflectiveOperationException {
            Object rarity = getRarity.invoke(fish);
            if (rarity == null) return "unknown";
            if (rarityGetId == null) rarityGetId = rarity.getClass().getMethod("getId");
            return String.valueOf(rarityGetId.invoke(rarity));
        }

        Collection<?> rarities() throws ReflectiveOperationException {
            ClassLoader loader = getFish.getDeclaringClass().getClassLoader();
            Class<?> manager = Class.forName("com.oheers.fish.fishing.items.FishManager", true, loader);
            Object instance = manager.getMethod("getInstance").invoke(null);
            Object map = instance == null ? null : manager.getMethod("getRarityMap").invoke(instance);
            return map instanceof Map<?, ?> rarityMap ? rarityMap.values() : List.of();
        }

        String idOf(Object rarity) throws ReflectiveOperationException {
            return String.valueOf(rarity.getClass().getMethod("getId").invoke(rarity));
        }

        boolean rarityDisabled(Object rarity) throws ReflectiveOperationException {
            return Boolean.TRUE.equals(rarity.getClass().getMethod("isDisabled").invoke(rarity));
        }

        String rarityName(Object rarity, String fallback) throws ReflectiveOperationException {
            Object name = rarity.getClass().getMethod("getDisplayName").invoke(rarity);
            String text = name instanceof Component component
                    ? PlainTextComponentSerializer.plainText().serialize(component).trim()
                    : "";
            return text.isEmpty() ? fallback : text;
        }

        List<?> fishOf(Object rarity) throws ReflectiveOperationException {
            Object list = rarity.getClass().getMethod("getFishList").invoke(rarity);
            return list instanceof List<?> fish ? fish : List.of();
        }

        double minSize(Object fish) throws ReflectiveOperationException {
            return number(fish, "getMinSize");
        }

        double maxSize(Object fish) throws ReflectiveOperationException {
            return number(fish, "getMaxSize");
        }

        double setWorth(Object fish) throws ReflectiveOperationException {
            return number(fish, "getSetWorth");
        }

        double worthMultiplier(Object fish) throws ReflectiveOperationException {
            return number(fish, "getWorthMultiplier");
        }

        Double setSize(Object fish) throws ReflectiveOperationException {
            Object value = fish.getClass().getMethod("getSetSize").invoke(fish);
            return value instanceof Optional<?> optional && optional.orElse(null) instanceof Number size
                    ? size.doubleValue()
                    : null;
        }

        String itemId(Object fish) throws ReflectiveOperationException {
            Object factory = fish.getClass().getMethod("getFactory").invoke(fish);
            if (factory == null) return Material.COD.name();
            Object item = factory.getClass().getMethod("getBaseItem").invoke(factory);
            if (!(item instanceof ItemStack stack)) return Material.COD.name();
            String custom = CustomItemSupport.getItemIdentifier(stack);
            return custom != null ? custom : stack.getType().name();
        }

        private static double number(Object target, String method) throws ReflectiveOperationException {
            Object value = target.getClass().getMethod(method).invoke(target);
            return value instanceof Number number ? number.doubleValue() : 0;
        }

        String name(Object fish) throws ReflectiveOperationException {
            Object name = getDisplayName.invoke(fish);
            return name instanceof Component component
                    ? PlainTextComponentSerializer.plainText().serialize(component)
                    : "Fish";
        }
    }
}
