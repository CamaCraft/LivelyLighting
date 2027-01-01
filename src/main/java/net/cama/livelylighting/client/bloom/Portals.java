package net.cama.livelylighting.client.bloom;

import com.mojang.logging.LogUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;

/** Immersive Portals' portals as the {@link MovingLamps} need them. The mod is optional and reached by reflection. */
final class Portals {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Class<?> TYPE, GROUP;
    private static MethodHandle transform, origin, destination, dimension, scale, visible, world, layers, drawn, members;

    static {
        Class<?> type = null, group = null;
        if (ModList.get().isLoaded("imm_ptl_core")) {
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                type = Class.forName("qouteall.imm_ptl.core.portal.Portal");
                transform = lookup.findVirtual(type, "transformPoint", MethodType.methodType(Vec3.class, Vec3.class));
                origin = lookup.findVirtual(type, "getOriginPos", MethodType.methodType(Vec3.class));
                destination = lookup.findVirtual(type, "getDestPos", MethodType.methodType(Vec3.class));
                dimension = lookup.findVirtual(type, "getDestDim", MethodType.methodType(ResourceKey.class));
                scale = lookup.findVirtual(type, "getScale", MethodType.methodType(double.class));
                visible = lookup.findVirtual(type, "isVisible", MethodType.methodType(boolean.class));
                world = lookup.findStatic(Class.forName("qouteall.imm_ptl.core.ClientWorldLoader"), "getOptionalWorld",
                        MethodType.methodType(ClientLevel.class, ResourceKey.class));
                Class<?> rendering = Class.forName("qouteall.imm_ptl.core.render.context_management.PortalRendering");
                layers = lookup.findStatic(rendering, "getPortalLayer", MethodType.methodType(int.class));
                drawn = lookup.findStatic(rendering, "getRenderingPortal",
                        MethodType.methodType(Class.forName("qouteall.imm_ptl.core.portal.PortalLike")));
                group = Class.forName("qouteall.imm_ptl.core.render.PortalGroup");
                members = lookup.findGetter(group, "portals", List.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                type = null;
                LOGGER.warn("Lamps seen through portals have no bloom with this version of Immersive Portals ({})", e.toString());
            }
        }
        TYPE = type;
        GROUP = group;
    }

    private Portals() {}

    /**
     * What a portal shows: the level behind it, the place there that its middle leads to, and what takes a place of that level
     * to where it is seen from in front.
     */
    record View(ClientLevel level, Vec3 leadsTo, Matrix4d toWorld) {}

    static boolean available() {
        return TYPE != null;
    }

    static boolean is(Entity entity) {
        return TYPE != null && TYPE.isInstance(entity);
    }

    /** Null for one that shows nothing, a mirror, one that changes sizes, and one whose level the client doesn't hold. */
    static @Nullable View view(Entity portal) {
        try {
            if (!(boolean) visible.invoke(portal) || Math.abs((double) scale.invoke(portal) - 1.0) > 1.0e-6) return null;
            ClientLevel level = (ClientLevel) world.invoke((ResourceKey<?>) dimension.invoke(portal));
            if (level == null) return null;
            Vec3 from = (Vec3) origin.invoke(portal), to = (Vec3) destination.invoke(portal);
            Vec3 x = ((Vec3) transform.invoke(portal, from.add(1, 0, 0))).subtract(to);
            Vec3 y = ((Vec3) transform.invoke(portal, from.add(0, 1, 0))).subtract(to);
            Vec3 z = ((Vec3) transform.invoke(portal, from.add(0, 0, 1))).subtract(to);
            Matrix4d there = new Matrix4d(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, to.x, to.y, to.z, 1).translate(-from.x, -from.y, -from.z);
            // a mirror turns the world inside out
            if (Math.abs(there.determinant() - 1.0) > 1.0e-3) return null;
            return new View(level, to, there.invert());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The portals whose land is being drawn now, inside the level they stand in: one, or those Immersive Portals draws as one.
     * None while no such land is drawn, and none for a portal seen through another.
     */
    @SuppressWarnings("unchecked")
    static List<? extends Entity> beingDrawn() {
        if (TYPE == null) return List.of();
        try {
            if ((int) layers.invoke() != 1) return List.of();
            Object shown = drawn.invoke();
            if (TYPE.isInstance(shown)) return List.of((Entity) shown);
            if (GROUP.isInstance(shown)) return (List<? extends Entity>) members.invoke(shown);
        } catch (Throwable t) {
            // as without the mod
        }
        return List.of();
    }
}
