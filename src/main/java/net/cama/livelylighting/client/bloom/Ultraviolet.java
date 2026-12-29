package net.cama.livelylighting.client.bloom;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Where ultraviolet light falls, as Colorful Lighting knows it (from 2.16.0 on): what is lit up by it glows. */
final class Ultraviolet {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static MethodHandle strength, bind, unit, size, corner, lights;

    static {
        if (ModList.get().isLoaded("colorful_lighting")) {
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> type = Class.forName("net.camacraft.colorfullighting.api.CLBlacklight");
                Object light = lookup.findStatic(Class.forName("net.camacraft.colorfullighting.api.ColorfulLightingApi"), "blacklight", MethodType.methodType(type)).invoke();
                bind = lookup.findVirtual(type, "bind", MethodType.methodType(boolean.class)).bindTo(light);
                unit = lookup.findVirtual(type, "textureUnit", MethodType.methodType(int.class)).bindTo(light);
                size = lookup.findVirtual(type, "size", MethodType.methodType(int.class)).bindTo(light);
                corner = lookup.findVirtual(type, "corner", MethodType.methodType(BlockPos.class)).bindTo(light);
                lights = lookup.findVirtual(type, "lights", MethodType.methodType(int.class, float[].class, float[].class, int.class)).bindTo(light);
                strength = lookup.findVirtual(type, "strength", MethodType.methodType(float.class)).bindTo(light);
            } catch (Throwable t) {
                LOGGER.info("Bloom: this Colorful Lighting doesn't say where ultraviolet light falls ({})", t.toString());
            }
        }
    }

    private Ultraviolet() {}

    /** How strongly things glow under it, 0 when they don't. */
    static float strength() {
        try {
            return strength == null ? 0f : (float) strength.invokeExact();
        } catch (Throwable t) {
            return 0f;
        }
    }

    /** Binds the field of the light that blocks give to its unit; false when there is none. */
    static boolean bind() {
        try {
            return (boolean) bind.invokeExact();
        } catch (Throwable t) {
            return false;
        }
    }

    static int unit() throws ReflectiveOperationException {
        return asInt(unit);
    }

    /** Blocks along a side of the field. */
    static int size() throws ReflectiveOperationException {
        return asInt(size);
    }

    static BlockPos corner() throws ReflectiveOperationException {
        try {
            return (BlockPos) corner.invokeExact();
        } catch (Throwable t) {
            throw new ReflectiveOperationException(t);
        }
    }

    /** Writes out the moving lights, relative to the camera, and returns how many. */
    static int lights(float[] positions, float[] directions, int most) {
        try {
            return (int) lights.invokeExact(positions, directions, most);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int asInt(MethodHandle handle) throws ReflectiveOperationException {
        try {
            return (int) handle.invokeExact();
        } catch (Throwable t) {
            throw new ReflectiveOperationException(t);
        }
    }
}
