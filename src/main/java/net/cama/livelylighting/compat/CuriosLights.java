package net.cama.livelylighting.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Curios, by reflection (Lively Lighting compiles against no Curios): the items an entity wears in its curio slots, in
 * a fixed order (Curios' slot map order, then slot index) that server and client walk the same way. A torch or
 * lantern on a belt lights the way like one in the off hand: the server takes the brightest curio into the entity's
 * light ({@code LightCalculator}, the cluster path's {@code curios} source), and clients colour that light from the
 * first curio Colorful Lighting knows a colour for ({@code LightSourceColors}). Nothing without Curios.
 *
 * <p>0.12.2: both sides ask this for every living entity every tick, and it went through Curios' capability (the entity's
 * whole capability dispatcher) with six reflective calls each time, 0.4% of a client frame in a busy area (a profile of
 * 2026-11-30). An entity whose type has no curio slots (Curios' own test before it hands out its inventory) is answered at
 * once, and Curios is called through method handles.
 */
public final class CuriosLights {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private static final boolean LOADED = ModList.get().isLoaded("curios");
    private static volatile boolean broken;

    private CuriosLights() {
    }

    public static boolean loaded() {
        return LOADED && !broken;
    }

    /** Curios' API as method handles, looked up when first needed. */
    private static final class Api {
        /** {@code CuriosApi.getEntitySlots(EntityType, boolean client)} as (Object, boolean) -> Object, or null. */
        static final MethodHandle TYPE_SLOTS;
        /** {@code CuriosApi.getEntitySlots(LivingEntity)} as (Object) -> Object, or null: older Curios. */
        static final MethodHandle ENTITY_SLOTS;
        static final MethodHandle INVENTORY, RESOLVE, CURIOS, STACKS, SLOTS, STACK_IN_SLOT;
        static final boolean OK;

        static {
            MethodHandle typeSlots = null, entitySlots = null, inventory = null, resolve = null, curios = null, stacks = null, slots = null, stackInSlot = null;
            boolean ok = false;
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> api = Class.forName("top.theillusivec4.curios.api.CuriosApi");
                MethodType toObject = MethodType.methodType(Object.class, Object.class);
                try {
                    typeSlots = lookup.unreflect(api.getMethod("getEntitySlots", net.minecraft.world.entity.EntityType.class, boolean.class))
                            .asType(MethodType.methodType(Object.class, Object.class, boolean.class));
                } catch (NoSuchMethodException e) {
                    try {
                        entitySlots = lookup.unreflect(api.getMethod("getEntitySlots", LivingEntity.class)).asType(toObject);
                    } catch (NoSuchMethodException ignored) {
                        // no test before the capability: every living entity is asked as before
                    }
                }
                java.lang.reflect.Method getInventory = api.getMethod("getCuriosInventory", LivingEntity.class);
                inventory = lookup.unreflect(getInventory).asType(toObject);
                resolve = lookup.unreflect(getInventory.getReturnType().getMethod("resolve")).asType(toObject);
                Class<?> handler = Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
                curios = lookup.unreflect(handler.getMethod("getCurios")).asType(toObject);
                Class<?> stacksHandler = Class.forName("top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler");
                stacks = lookup.unreflect(stacksHandler.getMethod("getStacks")).asType(toObject);
                Class<?> dynamic = Class.forName("top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler");
                slots = lookup.unreflect(dynamic.getMethod("getSlots")).asType(MethodType.methodType(int.class, Object.class));
                stackInSlot = lookup.unreflect(dynamic.getMethod("getStackInSlot", int.class))
                        .asType(MethodType.methodType(Object.class, Object.class, int.class));
                ok = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                LOGGER.warn("[LivelyLighting] Curios' API isn't the one expected; curio slots give no light: {}", e.toString());
            }
            TYPE_SLOTS = typeSlots;
            ENTITY_SLOTS = entitySlots;
            INVENTORY = inventory;
            RESOLVE = resolve;
            CURIOS = curios;
            STACKS = stacks;
            SLOTS = slots;
            STACK_IN_SLOT = stackInSlot;
            OK = ok;
        }
    }

    /** Every non-empty stack in the entity's curio slots, in Curios' own order; empty without Curios. */
    public static List<ItemStack> worn(LivingEntity entity) {
        if (!LOADED || broken) return Collections.emptyList();
        if (!Api.OK) {
            broken = true;
            return Collections.emptyList();
        }
        try {
            // Curios hands out an inventory only to entities whose type has slots (most mobs have none): asked first, cheaply
            if (Api.TYPE_SLOTS != null) {
                Map<?, ?> types = (Map<?, ?>) (Object) Api.TYPE_SLOTS.invokeExact((Object) entity.getType(), entity.level().isClientSide());
                if (types == null || types.isEmpty()) return Collections.emptyList();
            } else if (Api.ENTITY_SLOTS != null) {
                Map<?, ?> types = (Map<?, ?>) (Object) Api.ENTITY_SLOTS.invokeExact((Object) entity);
                if (types == null || types.isEmpty()) return Collections.emptyList();
            }
            Object lazy = (Object) Api.INVENTORY.invokeExact((Object) entity);
            Optional<?> handler = (Optional<?>) (Object) Api.RESOLVE.invokeExact(lazy);
            if (handler.isEmpty()) return Collections.emptyList();
            Map<?, ?> curios = (Map<?, ?>) (Object) Api.CURIOS.invokeExact((Object) handler.get());
            List<ItemStack> out = null;
            for (Object stacksHandler : curios.values()) {
                Object stacks = (Object) Api.STACKS.invokeExact(stacksHandler);
                int slots = (int) Api.SLOTS.invokeExact(stacks);
                for (int i = 0; i < slots; i++) {
                    ItemStack stack = (ItemStack) (Object) Api.STACK_IN_SLOT.invokeExact(stacks, i);
                    if (stack.isEmpty()) continue;
                    if (out == null) out = new ArrayList<>(2);
                    out.add(stack);
                }
            }
            return out == null ? Collections.emptyList() : out;
        } catch (Throwable e) {
            broken = true;
            LOGGER.warn("[LivelyLighting] Curios' API isn't the one expected; curio slots give no light: {}", e.toString());
            return Collections.emptyList();
        }
    }

    /**
     * What the entity wears as a number both sides work out the same way (registry ids are synced): the worn items'
     * ids folded in Curios' order. 0 for no curios.
     */
    public static int token(LivingEntity entity) {
        int mix = 0;
        for (ItemStack stack : worn(entity)) mix = mix * 31 + BuiltInRegistries.ITEM.getId(stack.getItem()) + 1;
        return mix;
    }
}
