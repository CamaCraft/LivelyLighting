package net.cama.livelylighting.client.bloom;

import com.mojang.blaze3d.systems.RenderSystem;
import cpw.mods.modlauncher.api.INameMappingService;
import net.cama.livelylighting.mixin.client.bloom.EntityRendererAccessor;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Method;

/**
 * Tells what shines by itself from what only stands in strong light: the game draws both with full light. While the bloom runs,
 * the light of the world is therefore handed on a trace below full, too little to be seen, and full light is a thing's own.
 */
public final class OwnLight {
    private static final int FULL = 240, FULL_MARKED = 242;
    private static final String BLOCK_LIGHT = ObfuscationReflectionHelper.remapName(INameMappingService.Domain.METHOD, "m_6086_");

    /** Whether a kind of renderer says itself how bright what it draws is. */
    private static final ClassValue<Boolean> OWN_RULE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> renderer) {
            for (Class<?> type = renderer; type != null && type != EntityRenderer.class; type = type.getSuperclass()) {
                try {
                    for (Method method : type.getDeclaredMethods()) {
                        Class<?>[] parameters = method.getParameterTypes();
                        if (method.getName().equals(BLOCK_LIGHT) && parameters.length == 2 && parameters[1] == BlockPos.class) return true;
                    }
                } catch (LinkageError e) {
                    // it names a class of a mod that isn't there
                }
            }
            return false;
        }
    };

    private static final int BRIGHTEST = 15, NOT_ASKED = -1;
    /** While a renderer is asked for its rule: the light the world was found to have, if the rule wanted to know. Render thread. */
    private static boolean asking;
    private static int worlds;

    private OwnLight() {}

    /** The light an entity is drawn with. */
    public static int ofEntity(Entity entity, EntityRenderer<?> renderer, float partialTick, int light) {
        if (!Bloom.isDrawing() || !isFull(light)) return light;
        return OWN_RULE.get(renderer.getClass()) && shinesItself(entity, renderer, partialTick) ? light : belowFull(light);
    }

    /** Whether a renderer's rule gives full light, and does more than to pass on the world's: an item frame's does no more. */
    private static boolean shinesItself(Entity entity, EntityRenderer<?> renderer, float partialTick) {
        asking = true;
        worlds = NOT_ASKED;
        try {
            BlockPos pos = BlockPos.containing(entity.getLightProbePosition(partialTick));
            return ((EntityRendererAccessor) renderer).livelylighting$blockLightLevel(entity, pos) >= BRIGHTEST && worlds < BRIGHTEST;
        } finally {
            asking = false;
        }
    }

    /** The game looks up the world's block light for an entity. */
    public static void worldAsked() {
        if (asking && RenderSystem.isOnRenderThread()) worlds = BRIGHTEST;
    }

    /** What it found, with the light the entity carries. */
    public static void worldAnswered(int level) {
        if (asking && RenderSystem.isOnRenderThread()) worlds = level;
    }

    /** A light that comes from the world. */
    public static int ofWorld(int light) {
        return Bloom.isDrawing() && isFull(light) ? belowFull(light) : light;
    }

    /**
     * Whether a vertex has full light: the game's block light at its highest, or a channel of Colorful Lighting's. Some mods
     * draw what glows a little above the game's.
     */
    static boolean isFull(int light) {
        if (light < 0) return (light & 0xFF) == 0xFF || (light >> 8 & 0xFF) == 0xFF || (light >> 20 & 0xFF) == 0xFF;
        int block = light & 0xFFFF;
        return block == FULL || block == FULL_MARKED;
    }

    /** Whether a flame drawn with this light is bright enough for a glow that is seen. */
    static boolean isStrong(int light) {
        if (light < 0) return Math.max(light & 0xFF, Math.max(light >> 8 & 0xFF, light >> 20 & 0xFF)) >= 85;
        return (light & 0xFFFF) >= 80;
    }

    private static int belowFull(int light) {
        if (light >= 0) return light & ~0xFFFF | FULL + 1;
        for (int shift = 0; shift <= 20; shift += shift == 8 ? 12 : 8) {
            if ((light >> shift & 0xFF) == 0xFF) light -= 1 << shift;
        }
        return light;
    }
}
