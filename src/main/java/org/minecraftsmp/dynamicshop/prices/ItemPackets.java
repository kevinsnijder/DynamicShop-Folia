package org.minecraftsmp.dynamicshop.prices;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;
import java.util.function.UnaryOperator;
import io.netty.channel.Channel;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Rebuilds the server's own item packets with changed copies of their items; the items on the server are never touched. */
final class ItemPackets {
    private static final String GAME = "net.minecraft.network.protocol.game.";
    private final Map<Class<?>, Map<String, Field>> fields = new ConcurrentHashMap<>();
    private final Class<?> content, slot, cursor, playerSlot, creativeSlot, click, hashed, hashMap;
    private final Method copy, isEmpty, mirror, asServerCopy, matches;
    private final Object emptyHash;

    ItemPackets(Player player) throws ReflectiveOperationException {
        content = Class.forName(GAME + "ClientboundContainerSetContentPacket");
        slot = Class.forName(GAME + "ClientboundContainerSetSlotPacket");
        cursor = Class.forName(GAME + "ClientboundSetCursorItemPacket");
        playerSlot = Class.forName(GAME + "ClientboundSetPlayerInventoryPacket");
        creativeSlot = Class.forName(GAME + "ServerboundSetCreativeModeSlotPacket");
        click = Class.forName(GAME + "ServerboundContainerClickPacket");
        hashed = Class.forName("net.minecraft.network.HashedStack");
        hashMap = Class.forName("it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap", true, click.getClassLoader());
        Class<?> stack = Class.forName("net.minecraft.world.item.ItemStack");
        matches = hashed.getMethod("matches", stack, Class.forName("net.minecraft.network.HashedPatchMap$HashGenerator"));
        emptyHash = hashed.getField("EMPTY").get(null);
        String craftPackage = player.getClass().getPackageName().replaceFirst("\\.entity$", "");
        Class<?> craftStack = Class.forName(craftPackage + ".inventory.CraftItemStack");
        copy = stack.getMethod("copy");
        isEmpty = stack.getMethod("isEmpty");
        mirror = mirrorMethod(craftStack, stack);
        asServerCopy = craftStack.getMethod("asNMSCopy", ItemStack.class);
    }

    private static Method mirrorMethod(Class<?> craftStack, Class<?> stack) throws NoSuchMethodException {
        try {
            return craftStack.getMethod("asBukkitMirror", stack);
        } catch (NoSuchMethodException older) {
            return craftStack.getMethod("asCraftMirror", stack);
        }
    }

    static Channel channel(Player player) throws ReflectiveOperationException {
        Object handle = player.getClass().getMethod("getHandle").invoke(player);
        Object listener = handle.getClass().getField("connection").get(handle);
        Object connection = field(listener.getClass(), "connection").get(listener);
        return (Channel) field(connection.getClass(), "channel").get(connection);
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
            for (Field field : owner.getDeclaredFields()) {
                if (!field.getName().equals(name) || Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                return field;
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    boolean isContent(Object packet) { return content.isInstance(packet); }
    boolean isSlot(Object packet) { return slot.isInstance(packet); }
    boolean isSingleItem(Object packet) { return cursor.isInstance(packet) || playerSlot.isInstance(packet); }
    boolean isCreativeSlot(Object packet) { return creativeSlot.isInstance(packet); }
    boolean isClick(Object packet) { return click.isInstance(packet); }

    int containerId(Object packet) throws ReflectiveOperationException { return (int) value(packet, "containerId"); }
    int slotIndex(Object packet) throws ReflectiveOperationException { return (int) value(packet, "slot"); }
    int contentSize(Object packet) throws ReflectiveOperationException { return ((List<?>) value(packet, "items")).size(); }

    /** Applies the change to every slot that passes the test and to the cursor; the same packet comes back when nothing changed. */
    Object mapContent(Object packet, IntPredicate slots, UnaryOperator<ItemStack> change) throws ReflectiveOperationException {
        List<?> items = (List<?>) value(packet, "items");
        List<Object> mapped = new ArrayList<>(items.size());
        boolean changed = false;
        for (int index = 0; index < items.size(); index++) {
            Object before = items.get(index);
            Object after = slots.test(index) ? map(before, change) : before;
            changed |= after != before;
            mapped.add(after);
        }
        Object carried = value(packet, "carriedItem");
        Object newCarried = map(carried, change);
        if (!changed && newCarried == carried) return packet;
        return constructor(content, 4).newInstance(value(packet, "containerId"), value(packet, "stateId"), mapped, newCarried);
    }

    /** Applies the change to the one item of a slot, cursor or creative packet. */
    Object mapItem(Object packet, UnaryOperator<ItemStack> change) throws ReflectiveOperationException {
        String name = slot.isInstance(packet) || creativeSlot.isInstance(packet) ? "itemStack" : "contents";
        Object before = value(packet, name);
        Object after = map(before, change);
        if (after == before) return packet;
        if (slot.isInstance(packet))
            return constructor(slot, 4).newInstance(value(packet, "containerId"), value(packet, "stateId"), value(packet, "slot"), after);
        if (cursor.isInstance(packet)) return constructor(cursor, 1).newInstance(after);
        if (playerSlot.isInstance(packet)) return constructor(playerSlot, 2).newInstance(value(packet, "slot"), after);
        return creativeSlot.getConstructor(short.class, before.getClass()).newInstance(value(packet, "slotNum"), after);
    }

    /**
     * Rebuilds a container click so the server also accepts the client's view of a slot when it is the real item with
     * the change applied. The client reports what it thinks each changed slot and the cursor hold; without this, every
     * click on a changed item looks out of date to the server, which then sends the slots again and can draw a moved
     * item twice for a moment.
     */
    Object acceptChanged(Object packet, UnaryOperator<ItemStack> change) throws ReflectiveOperationException {
        @SuppressWarnings("unchecked") Map<Integer, Object> slots = (Map<Integer, Object>) value(packet, "changedSlots");
        @SuppressWarnings("unchecked") Map<Integer, Object> wrapped = (Map<Integer, Object>) hashMap.getConstructor().newInstance();
        for (Map.Entry<Integer, Object> entry : slots.entrySet()) wrapped.put(entry.getKey(), lenient(entry.getValue(), change));
        return constructor(click, 7).newInstance(value(packet, "containerId"), value(packet, "stateId"), value(packet, "slotNum"),
                value(packet, "buttonNum"), value(packet, "containerInput"), wrapped, lenient(value(packet, "carriedItem"), change));
    }

    /** A reported item that matches the real item, or the real item with the change applied. */
    private Object lenient(Object reported, UnaryOperator<ItemStack> change) {
        if (reported == null || reported == emptyHash) return reported;
        return Proxy.newProxyInstance(hashed.getClassLoader(), new Class<?>[] {hashed}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "equals": return proxy == args[0];
                case "hashCode": return System.identityHashCode(proxy);
                case "toString": return reported.toString();
                default: break;
            }
            try {
                if (!method.equals(matches)) return method.invoke(reported, args);
                if ((boolean) matches.invoke(reported, args)) return true;
                Object changed = map(args[0], change);
                return changed != args[0] && (boolean) matches.invoke(reported, changed, args[1]);
            } catch (InvocationTargetException ex) {
                throw ex.getCause();
            }
        });
    }

    private Object map(Object stack, UnaryOperator<ItemStack> change) throws ReflectiveOperationException {
        if ((boolean) isEmpty.invoke(stack)) return stack;
        ItemStack changed = change.apply((ItemStack) mirror.invoke(null, copy.invoke(stack)));
        return changed == null ? stack : asServerCopy.invoke(null, changed);
    }

    private Object value(Object packet, String name) throws ReflectiveOperationException {
        Map<String, Field> known = fields.computeIfAbsent(packet.getClass(), type -> new ConcurrentHashMap<>());
        Field field = known.get(name);
        if (field == null) known.put(name, field = field(packet.getClass(), name));
        return field.get(packet);
    }

    private static Constructor<?> constructor(Class<?> type, int parameters) throws NoSuchMethodException {
        for (Constructor<?> constructor : type.getConstructors()) if (constructor.getParameterCount() == parameters) return constructor;
        throw new NoSuchMethodException(type.getName());
    }
}
