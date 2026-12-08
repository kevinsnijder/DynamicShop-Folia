package org.minecraftsmp.dynamicshop.support;

import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

/** A tool or armour piece with damage and an optional extra (enchantment, name) marker, without a server's CraftItemStack. */
public final class GearTestStack extends ItemStack {
    private final Material material;
    private final String extra;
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
    @Override public ItemMeta getItemMeta() { return metadata(new int[] { damage }); }

    @Override
    public boolean setItemMeta(ItemMeta meta) {
        damage = ((Damageable) meta).getDamage();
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

    private static Damageable metadata(int[] state) {
        return PluginTestFixture.proxy(Damageable.class, (object, method, args) -> switch (method.getName()) {
            case "hasDamage" -> state[0] > 0;
            case "getDamage" -> state[0];
            case "setDamage" -> {
                state[0] = (Integer) args[0];
                yield null;
            }
            case "clone" -> metadata(new int[] { state[0] });
            default -> {
                if (method.getReturnType() == boolean.class) yield false;
                if (method.getReturnType().isPrimitive()) throw new AssertionError("Unexpected gear metadata operation: " + method.getName());
                yield null;
            }
        });
    }
}
