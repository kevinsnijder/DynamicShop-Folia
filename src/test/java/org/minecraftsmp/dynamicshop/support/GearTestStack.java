package org.minecraftsmp.dynamicshop.support;

import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * A tool or armour piece with damage and an optional extra marker, without a server's CraftItemStack.
 * The marker "enchanted" behaves like enchantments (removeEnchantments clears it); any other marker, such as a name, stays.
 */
public final class GearTestStack extends ItemStack {
    public static final String ENCHANTED = "enchanted";
    private final Material material;
    private String extra;
    private int damage;
    private int amount = 1;

    public GearTestStack(Material material, int damage, String extra) {
        super();
        this.material = material;
        this.damage = damage;
        this.extra = extra;
    }

    @Override public Material getType() { return material; }
    @Override public int getAmount() { return amount; }
    @Override public void setAmount(int amount) { this.amount = amount; }
    @Override public int getMaxStackSize() { return 1; }
    @Override public boolean hasItemMeta() { return true; }
    @Override public ItemMeta getItemMeta() { return metadata(new Object[] { damage, extra }); }

    @Override
    public boolean setItemMeta(ItemMeta meta) {
        damage = ((Damageable) meta).getDamage();
        extra = ((Damageable) meta).hasEnchants() ? ENCHANTED : ((Damageable) meta).hasCustomName() ? extra : null;
        return true;
    }

    @Override
    public GearTestStack clone() {
        GearTestStack result = new GearTestStack(material, damage, extra);
        result.amount = amount;
        return result;
    }

    @Override
    public boolean isSimilar(ItemStack other) {
        if (other instanceof GearTestStack gear) return material == gear.material && damage == gear.damage && Objects.equals(extra, gear.extra);
        return false;
    }

    private static Damageable metadata(Object[] state) {
        return PluginTestFixture.proxy(Damageable.class, (object, method, args) -> switch (method.getName()) {
            case "hasDamage" -> (Integer) state[0] > 0;
            case "getDamage" -> state[0];
            case "setDamage" -> {
                state[0] = (Integer) args[0];
                yield null;
            }
            case "hasEnchants" -> ENCHANTED.equals(state[1]);
            case "removeEnchantments" -> {
                if (ENCHANTED.equals(state[1])) state[1] = null;
                yield null;
            }
            case "hasCustomName" -> state[1] != null && !ENCHANTED.equals(state[1]);
            case "clone" -> metadata(new Object[] { state[0], state[1] });
            default -> {
                if (method.getReturnType() == boolean.class) yield false;
                if (method.getReturnType().isPrimitive()) throw new AssertionError("Unexpected gear metadata operation: " + method.getName());
                yield null;
            }
        });
    }
}
